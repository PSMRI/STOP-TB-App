package org.piramalswasthya.stoptb.repositories

import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.flowOn
import org.piramalswasthya.stoptb.utils.throttleLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.piramalswasthya.stoptb.helpers.AmritApiCaller
import org.piramalswasthya.stoptb.helpers.AmritCallResult
import org.piramalswasthya.stoptb.helpers.SyncDailyStore
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.VitalDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.VitalCache
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.GeneralExaminationGetRequest
import org.piramalswasthya.stoptb.network.GeneralExaminationRecord
import org.piramalswasthya.stoptb.network.GeneralExaminationSaveRequest
import timber.log.Timber
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton: [vitalBenIdStates] is shared in the process-wide app scope, so each extra instance
 * would leave its sharing coroutine (and this repo) alive for the life of the process.
 */
@Singleton
class VitalRepo @Inject constructor(
    private val vitalDao: VitalDao,
    private val benDao: BenDao,
    private val preferenceDao: PreferenceDao,
    private val amritApiCaller: AmritApiCaller,
    private val tmcNetworkApiService: AmritApiService,
    private val database: InAppDb,
    @org.piramalswasthya.stoptb.di.ApplicationScope private val appScope: kotlinx.coroutines.CoroutineScope
) {

    private companion object {
        /** Records per write transaction in the general-examination pull. */
        const val pullWriteChunkSize = 500
        /** Records per push request (PR 7.3), same as the TB pushes. */
        const val VITALS_CHUNK_SIZE = 20

        /**
         * PR 7.4: serializes the background push and the push right after a save, which could
         * POST the same vital twice. Kept in the companion so it stays process-wide.
         */
        private val pushMutex = kotlinx.coroutines.sync.Mutex()
    }

    suspend fun getVitals(benId: Long): VitalCache? {
        return withContext(Dispatchers.IO) {
            vitalDao.getVitals(benId)
        }
    }

    /**
     * One query for all three sets. Previously these were three Room Flows over the same table,
     * so every write to BEN_VITALS re-ran three queries and woke three collectors.
     */
    private val vitalBenIdStates: Flow<List<org.piramalswasthya.stoptb.model.BenIdSyncState>> =
        vitalDao.getVitalBenIdSyncStates()
            // One query shared by all three sets and every collector of this repo instance,
            // delivering at most 2 updates/s to the list screens during sync.
            .throttleLatest(500L)
            .shareIn(appScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), replay = 1)

    val vitalBenIds: Flow<List<Long>> = vitalBenIdStates.map { rows -> rows.map { it.benId } }.flowOn(Dispatchers.Default)

    fun hasVitals(benId: Long): Flow<Boolean> = vitalDao.hasVitals(benId).distinctUntilChanged()
    val unsyncedVitalBenIds: Flow<List<Long>> =
        vitalBenIdStates.map { rows -> rows.filter { it.syncState == SyncState.UNSYNCED }.map { it.benId } }.flowOn(Dispatchers.Default)
    val syncingVitalBenIds: Flow<List<Long>> =
        vitalBenIdStates.map { rows -> rows.filter { it.syncState == SyncState.SYNCING }.map { it.benId } }.flowOn(Dispatchers.Default)

    suspend fun saveVitals(vitalCache: VitalCache) {
        withContext(Dispatchers.IO) {
            vitalDao.saveVitals(vitalCache)
            SyncDailyStore.record("GENERAL_EXAMINATION", listOf(vitalCache.benId), "SAVE", "SUCCESS")
        }
    }

    suspend fun saveVitalsAndSync(vitalCache: VitalCache): Boolean {
        return withContext(Dispatchers.IO) {
            val localData = vitalCache.copy(syncState = SyncState.UNSYNCED)

            vitalDao.saveVitals(localData)
            SyncDailyStore.record("GENERAL_EXAMINATION", listOf(localData.benId), "SAVE", "SUCCESS")

            // Network failures leave the record UNSYNCED for the background push. If that push is
            // running, don't make the form wait for its whole queue: it (or the next cycle) sends
            // this row, which is already stored as UNSYNCED.
            if (!pushMutex.tryLock()) {
                // The running push may have read its queue before this save, so queue one more
                // pass behind it (pushUnSyncedVitals waits for the same mutex) instead of leaving
                // the row for an unrelated later trigger.
                Timber.d("Vital push for benId=%s queued behind the running background push", localData.benId)
                appScope.launch(Dispatchers.IO) {
                    try {
                        pushUnSyncedVitals()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Follow-up vitals push failed; the row stays UNSYNCED for the next sync")
                    }
                }
                return@withContext false
            }
            try {
                val synced = try {
                    pushSingleVital(localData)
                } catch (e: IOException) {
                    Timber.w(e, "Vital push deferred to background sync for benId=%s", localData.benId)
                    false
                }

                if (synced) {
                    if (vitalDao.markSyncedIfUnchanged(localData)) {
                        SyncDailyStore.record("GENERAL_EXAMINATION", listOf(localData.benId), "PUSH", "SUCCESS")
                    }
                }

                synced
            } finally {
                pushMutex.unlock()
            }
        }
    }

    /**
     * Pushes UNSYNCED vitals in chunks of [VITALS_CHUNK_SIZE] (PR 7.3; it was one request per
     * record). stoptb/nurse/generalExamination/save takes a list in one transaction with the
     * same per-beneficiary, per-day visit handling as single sends. A rejected chunk is retried
     * one record at a time, so one bad record does not hold back the rest. Records whose
     * beneficiary has no server benRegId yet are not sent and stay UNSYNCED, as before. Each
     * sent chunk is marked SYNCED in one transaction, only for rows unchanged since read.
     * A network error still stops the run (thrown, as before) so the worker retries.
     */
    suspend fun pushUnSyncedVitals(): Boolean = pushMutex.withLock {
        withContext(Dispatchers.IO) {
            val vitals = vitalDao.getVitals(SyncState.UNSYNCED)
            if (vitals.isEmpty()) {
                org.piramalswasthya.stoptb.helpers.logSyncModule("GENERAL_EXAMINATION", "PUSH",
                    "NO_PENDING_DATA", "pending" to 0)
                return@withContext true
            }
            val user = preferenceDao.getLoggedInUser() ?: return@withContext true

            var successCount = 0
            var failCount = 0
            val queue = ArrayDeque(vitals.chunked(VITALS_CHUNK_SIZE))

            while (queue.isNotEmpty()) {
                val chunk = queue.removeFirst()
                val sendable = chunk.mapNotNull { vital ->
                    val benRegId = benDao.getBen(vital.benId)?.benRegId?.takeIf { it > 0L }
                    if (benRegId == null) {
                        Timber.d("Vital push waiting for beneficiary registration: benId=%s", vital.benId)
                        null
                    } else {
                        vital to benRegId
                    }
                }
                failCount += chunk.size - sendable.size
                if (sendable.isEmpty()) continue

                if (pushVitalChunk(sendable, user)) {
                    val markedBenIds = database.withTransaction {
                        sendable.filter { (vital, _) -> vitalDao.markSyncedIfUnchanged(vital) }
                            .map { (vital, _) -> vital.benId }
                    }
                    SyncDailyStore.record("GENERAL_EXAMINATION", markedBenIds, "PUSH", "SUCCESS")
                    successCount += markedBenIds.size
                } else if (sendable.size > 1) {
                    sendable.forEach { (vital, _) -> queue.addLast(listOf(vital)) }
                } else {
                    failCount += 1
                }
            }

            Timber.d(
                "General Examination push complete: %s succeeded, %s failed out of %s",
                successCount,
                failCount,
                vitals.size
            )

            // Keep the worker successful so failed records remain UNSYNCED for the next refresh.
            org.piramalswasthya.stoptb.helpers.logSyncModule("GENERAL_EXAMINATION", "PUSH",
                org.piramalswasthya.stoptb.helpers.syncPushOutcome(vitals.size, successCount),
                "pending" to vitals.size, "locallyMarkedSynced" to successCount,
                "remaining" to vitals.size - successCount)
            true
        }
    }

    suspend fun fetchGeneralExaminationsFromApi(
        request: GeneralExaminationGetRequest
    ): List<GeneralExaminationRecord> {
        return withContext(Dispatchers.IO) {
            try {
                val response = tmcNetworkApiService.getGeneralExaminations(request)
                val responseString = response.body()?.string()

                if (response.isSuccessful && !responseString.isNullOrBlank()) {
                    val jsonObj = JSONObject(responseString)
                    if (jsonObj.optInt("statusCode") == 200) {
                        parseGeneralExaminationRecords(jsonObj)
                    } else {
                        Timber.e("General examination get failed. statusCode=%s", jsonObj.optInt("statusCode"))
                        emptyList()
                    }
                } else {
                    Timber.e(
                        "General examination get failed. code=%s message=%s",
                        response.code(),
                        response.message()
                    )
                    emptyList()
                }
            } catch (e: Exception) {
                Timber.e(e, "General examination get API failed")
                emptyList()
            }
        }
    }

    suspend fun getGeneralExaminationDetailsFromServer(): Int {
        return withContext(Dispatchers.IO) {
            val user = preferenceDao.getLoggedInUser()
                ?: throw IllegalStateException("No user logged in!!")
            val villageId = preferenceDao.getLocationRecord()?.village?.id ?: return@withContext 0

            try {
                val records = fetchGeneralExaminationsFromApi(
                    GeneralExaminationGetRequest(
                        providerServiceMapID = user.serviceMapId,
                        villageID = villageId
                    )
                )

                saveGeneralExaminationRecords(records)

                if (records.isEmpty()) 0 else 1
            } catch (e: SocketTimeoutException) {
                Timber.e("get_general_examination error : $e")
                -2
            } catch (e: IllegalStateException) {
                Timber.e("get_general_examination error : $e")
                -1
            } catch (e: Exception) {
                Timber.e(e, "General examination pull failed")
                -1
            }
        }
    }

    // Network failures (IOException) propagate so the push worker retries with
    // backoff. A token refresh is retried at most once.
    private suspend fun pushSingleVital(vitalCache: VitalCache): Boolean {
        val user = preferenceDao.getLoggedInUser() ?: return false

        // The benRegId stored with the vital is the one known when the form was
        // opened, which is 0 for a beneficiary not yet registered on the server.
        // Use the current one, and wait until registration has assigned it.
        val benRegId = benDao.getBen(vitalCache.benId)?.benRegId?.takeIf { it > 0L }
        if (benRegId == null) {
            Timber.d("Vital push waiting for beneficiary registration: benId=%s", vitalCache.benId)
            return false
        }
        return pushVitalChunk(listOf(vitalCache to benRegId), user)
    }

    /** One save request for [records] (vital to current benRegId); true when the server accepted it. */
    private suspend fun pushVitalChunk(
        records: List<Pair<VitalCache, Long>>,
        user: org.piramalswasthya.stoptb.model.User,
    ): Boolean {
        val benIds = records.map { (vital, _) -> vital.benId }
        return try {
            // Body of the last attempt, to record a body that is not a JSON object as before.
            var lastBody: String? = null
            // An expired login (401/5002) is refreshed and retried once inside AmritApiCaller.
            val result = amritApiCaller.call(
                request = {
                    tmcNetworkApiService.saveGeneralExamination(
                        records.map { (vital, benRegId) -> GeneralExaminationSaveRequest.from(vital.copy(benRegId = benRegId), user) }
                    )
                },
                readBody = { response ->
                    response.body()?.string().also { body ->
                        lastBody = body
                        SyncDailyStore.response("GENERAL_EXAMINATION", benIds, response.code(), body)
                    }
                },
                // As before, a body that is not a JSON object but names an expired login
                // (401, 5002, Invalid login key) also refreshes the token and retries once.
                isExpiredBody = { body -> jsonObjectError(body)?.let(::isExpiredLoginError) == true },
                // As before, an HTTP 401 is a plain failure, not refreshed.
                refreshOnHttp401 = false,
            )
            when (result) {
                is AmritCallResult.Success -> if (result.statusCode == 200) true else {
                    recordNonObjectBody(lastBody, benIds)
                    false
                }
                is AmritCallResult.HttpError -> {
                    SyncDailyStore.response("GENERAL_EXAMINATION", benIds, result.httpCode, null)
                    false
                }
                is AmritCallResult.AuthFailed -> {
                    recordNonObjectBody(lastBody, benIds)
                    false
                }
                is AmritCallResult.EmptyBody -> false
            }
        } catch (e: IOException) {
            SyncDailyStore.record("GENERAL_EXAMINATION", benIds, "PUSH", "FAILURE", "NETWORK_${e.javaClass.simpleName}")
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Vital sync failed for benIds=%s", benIds)
            SyncDailyStore.record("GENERAL_EXAMINATION", benIds, "PUSH", "FAILURE", "EXCEPTION_${e.javaClass.simpleName}")
            false
        }
    }

    /**
     * The error from reading [body] as a JSON object, as the save response was read before;
     * null for a blank body (a plain failure) or a JSON object.
     */
    private fun jsonObjectError(body: String?): JSONException? {
        if (body.isNullOrBlank()) return null
        return try {
            JSONObject(body)
            null
        } catch (e: JSONException) {
            e
        }
    }

    /** Same check as before: the read error names an expired login. */
    private fun isExpiredLoginError(e: JSONException): Boolean {
        val message = e.message.orEmpty()
        return message.contains("401") ||
                message.contains("5002") ||
                message.contains("Invalid login key", ignoreCase = true)
    }

    /** A body that is not a JSON object was recorded as an exception before; keep that. */
    private suspend fun recordNonObjectBody(body: String?, benIds: List<Long>) {
        val error = jsonObjectError(body) ?: return
        Timber.e(error, "Vital sync failed for benIds=%s", benIds)
        SyncDailyStore.record("GENERAL_EXAMINATION", benIds, "PUSH", "FAILURE", "EXCEPTION_${error.javaClass.simpleName}")
    }

    private fun parseIntList(value: String?): List<Int>? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val jsonArray = JSONArray(value)
            List(jsonArray.length()) { index -> jsonArray.optInt(index) }
        }.getOrNull()
    }

    private fun parseStringList(value: String?): List<String>? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val jsonArray = JSONArray(value)
            List(jsonArray.length()) { index -> jsonArray.optString(index) }
                .filter { it.isNotBlank() }
        }.getOrNull()
    }

    // Records from the changes feed, in the same JSON getAll returns.
    suspend fun applyFeedGeneralExaminations(records: JSONArray) {
        withContext(Dispatchers.IO) {
            saveGeneralExaminationRecords(parseGeneralExaminationRecords(JSONObject().put("data", records)))
        }
    }

    private suspend fun saveGeneralExaminationRecords(records: List<GeneralExaminationRecord>) {
        var savedCount = 0
        var skippedCount = 0
        // One transaction per [pullWriteChunkSize] records instead of one per record.
        // Room's InvalidationTracker fires per transaction, so a 20,000-record payload
        // used to invalidate VITALS - and every query observing it - twenty thousand
        // times, each invalidation re-running the open screen's list queries while the
        // next record waited behind them for the connection.
        records.chunked(pullWriteChunkSize).forEach { chunk ->
            val savedIds = mutableListOf<Long>()
            database.withTransaction {
                chunk.forEach perRecord@ { record ->
                    val beneficiary = record.beneficiaryID?.let { benDao.getBen(it) }
                        ?: record.beneficiaryRegID?.let { benDao.getBenByRegId(it) }
                    val benId = beneficiary?.beneficiaryId ?: record.beneficiaryID
                    val benRegId = record.beneficiaryRegID ?: beneficiary?.benRegId
                    if (benId == null || benRegId == null) {
                        skippedCount++
                        org.piramalswasthya.stoptb.helpers.logSyncSkip("GENERAL_EXAMINATION", "PULL",
                            "BENEFICIARY_ID_OR_REGISTRATION_ID_MISSING", "recordId" to record.id,
                            "benId" to benId, "benRegId" to benRegId)
                        return@perRecord
                    }

                    val existing = vitalDao.getVitals(benId)
                    val serverUpdatedDate = parseServerUpdateDate(record.updateDate ?: record.createdDate)
                    if (!shouldApplyServerRecord(
                            existing?.syncState,
                            existing?.serverUpdatedDate,
                            existing?.capturedAt,
                            serverUpdatedDate
                        )
                    ) {
                        skippedCount++
                        org.piramalswasthya.stoptb.helpers.logSyncSkip("GENERAL_EXAMINATION", "PULL",
                            if (existing?.syncState != SyncState.SYNCED) "LOCAL_PENDING_EDITS_PROTECTED"
                            else "SERVER_VERSION_NOT_NEWER", "recordId" to record.id,
                            "benId" to benId, "benRegId" to benRegId)
                        return@perRecord
                    }
                    vitalDao.saveVitals(
                        (existing ?: VitalCache(benId = benId, benRegId = benRegId)).copy(
                            benRegId = benRegId,
                            pulseRate = record.pulseRate,
                            bpSystolic = record.systolicBP,
                            bpDiastolic = record.diastolicBP,
                            rbs = record.randomBloodSugar,
                            // Keep the local value when the server sends none: a backend without
                            // these fields must not erase what the nurse entered.
                            spo2 = record.spo2 ?: existing?.spo2,
                            haemoglobin = record.haemoglobin ?: existing?.haemoglobin,
                            pallorId = record.pallorId,
                            pallor = record.pallor,
                            icterusId = record.icterusId,
                            icterus = record.icterus,
                            cyanosisId = record.cyanosisId,
                            cyanosis = record.cyanosis,
                            clubbingId = record.clubbingId,
                            clubbing = record.clubbing,
                            lymphadenopathyId = record.lymphadenopathyId,
                            lymphadenopathy = record.lymphadenopathy,
                            oedemaId = record.oedemaId,
                            oedema = record.oedema,
                            keyPopulationRiskFactorIds = parseIntList(record.keyPopulationRiskFactorIds),
                            keyPopulationRiskFactors = parseStringList(record.keyPopulationRiskFactors),
                            hivStatusId = record.hivStatusId,
                            hivStatus = record.hivStatus,
                            referralToHwcNeeded = record.referralToHWCNeeded,
                            serverUpdatedDate = serverUpdatedDate.takeIf { it > 0L },
                            syncState = SyncState.SYNCED
                        )
                    )
                    savedIds.add(benId)
                    savedCount++
                }
            }
            SyncDailyStore.record("GENERAL_EXAMINATION", savedIds, "PULL", "SUCCESS")
        }
        org.piramalswasthya.stoptb.helpers.logSyncModule("GENERAL_EXAMINATION", "PULL", "SUCCESS",
            "received" to records.size, "saved" to savedCount, "skipped" to skippedCount)
    }

    private fun parseGeneralExaminationRecords(jsonObj: JSONObject): List<GeneralExaminationRecord> {
        val records = when (val data = jsonObj.opt("data")) {
            is JSONArray -> data
            is JSONObject -> data.optJSONArray("data") ?: JSONArray()
            else -> JSONArray()
        }

        return List(records.length()) { index -> records.optJSONObject(index) }
            .mapNotNull { item ->
                item ?: return@mapNotNull null
                GeneralExaminationRecord(
                    id = item.optLongOrNull("id"),
                    beneficiaryID = item.optLongOrNull("beneficiaryID"),
                    beneficiaryRegID = item.optLongOrNull("beneficiaryRegID"),
                    createdBy = item.optStringOrNull("createdBy"),
                    providerServiceMapID = item.optIntOrNull("providerServiceMapID"),
                    pulseRate = item.optIntOrNull("pulseRate"),
                    systolicBP = item.optIntOrNull("systolicBP"),
                    diastolicBP = item.optIntOrNull("diastolicBP"),
                    randomBloodSugar = item.optDoubleOrNull("randomBloodSugar"),
                    spo2 = item.optIntOrNull("spo2"),
                    haemoglobin = item.optDoubleOrNull("haemoglobin"),
                    pallorId = item.optIntOrNull("pallorId"),
                    pallor = item.optStringOrNull("pallor"),
                    icterusId = item.optIntOrNull("icterusId"),
                    icterus = item.optStringOrNull("icterus"),
                    cyanosisId = item.optIntOrNull("cyanosisId"),
                    cyanosis = item.optStringOrNull("cyanosis"),
                    clubbingId = item.optIntOrNull("clubbingId"),
                    clubbing = item.optStringOrNull("clubbing"),
                    lymphadenopathyId = item.optIntOrNull("lymphadenopathyId"),
                    lymphadenopathy = item.optStringOrNull("lymphadenopathy"),
                    oedemaId = item.optIntOrNull("oedemaId"),
                    oedema = item.optStringOrNull("oedema"),
                    keyPopulationRiskFactorIds = item.optJsonArrayString("keyPopulationRiskFactorIds"),
                    keyPopulationRiskFactors = item.optJsonArrayString("keyPopulationRiskFactors"),
                    hivStatusId = item.optIntOrNull("hivStatusId"),
                    hivStatus = item.optStringOrNull("hivStatus"),
                    referralToHWCNeeded = item.optBooleanOrNull("referralToHWCNeeded"),
                    createdDate = item.optStringOrNull("createdDate"),
                    updateDate = item.optStringOrNull("updateDate")
                        ?: item.optStringOrNull("updatedDate")
                )
            }
    }

    private fun parseServerUpdateDate(dateString: String?): Long {
        if (dateString.isNullOrBlank() || dateString.equals("null", ignoreCase = true)) return 0L
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "MMM dd, yyyy h:mm:ss a",
            "MMM d, yyyy h:mm:ss a"
        )
        patterns.forEach { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.ENGLISH).parse(dateString)?.time
            }.getOrNull()?.let { return it }
        }
        return 0L
    }

    private fun shouldApplyServerRecord(
        existingSyncState: SyncState?,
        savedServerUpdatedDate: Long?,
        localCapturedAt: Long?,
        serverUpdatedDate: Long
    ): Boolean {
        if (existingSyncState != null && existingSyncState != SyncState.SYNCED) {
            val localTime = localCapturedAt ?: 0L
            val clockSkewToleranceMs = 5 * 60 * 1000L
            return serverUpdatedDate > 0L && serverUpdatedDate + clockSkewToleranceMs >= localTime
        }
        if (serverUpdatedDate <= 0L) return true
        return serverUpdatedDate > (savedServerUpdatedDate ?: 0L)
    }

    private fun JSONObject.optLongOrNull(name: String): Long? =
        if (!has(name) || isNull(name)) null else optLong(name)


    private fun JSONObject.optIntOrNull(name: String): Int? =
        if (!has(name) || isNull(name)) null else optInt(name)

    private fun JSONObject.optDoubleOrNull(name: String): Double? =
        if (!has(name) || isNull(name)) null else optDouble(name).takeIf { !it.isNaN() }

    private fun JSONObject.optBooleanOrNull(name: String): Boolean? =
        if (!has(name) || isNull(name)) null else optBoolean(name)

    private fun JSONObject.optJsonArrayString(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return when (val value = opt(name)) {
            is JSONArray -> value.toString()
            is String -> value.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            else -> null
        }
    }

    private fun JSONObject.optStringOrNull(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return optString(name).takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
    }
}
