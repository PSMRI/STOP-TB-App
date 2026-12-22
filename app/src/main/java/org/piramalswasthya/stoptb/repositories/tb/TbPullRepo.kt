package org.piramalswasthya.stoptb.repositories.tb

import android.content.Context
import androidx.room.withTransaction
import com.google.gson.Gson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.piramalswasthya.stoptb.configuration.EptbSymptoms
import org.piramalswasthya.stoptb.configuration.TbHistory
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.AmritApiCaller
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.helpers.SyncDailyStore
import org.piramalswasthya.stoptb.helpers.logSyncModule
import org.piramalswasthya.stoptb.helpers.logSyncSkip
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.DiagnosticResultEntry
import org.piramalswasthya.stoptb.model.OrderResultData
import org.piramalswasthya.stoptb.model.TBConfirmedTreatmentCache
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.GeneralOpdDrugResponse
import org.piramalswasthya.stoptb.network.GetDataPaginatedRequest
import org.piramalswasthya.stoptb.network.StopTbVillageRequest
import org.piramalswasthya.stoptb.network.TBConfirmedRequestDTO
import org.piramalswasthya.stoptb.network.TBSuspectedRequestDTO
import org.piramalswasthya.stoptb.repositories.*
import org.piramalswasthya.stoptb.repositories.TBRepo.Companion.canRecoverChiefComplaints
import org.piramalswasthya.stoptb.repositories.TBRepo.Companion.canRecoverGeneralOpdDrugs
import org.piramalswasthya.stoptb.repositories.TBRepo.Companion.optChiefComplaintsOrNull
import org.piramalswasthya.stoptb.work.WorkerUtils
import timber.log.Timber

/**
 * TB data pull: the legacy getAll endpoints and the changes-feed apply functions (screening,
 * General OPD, diagnostics, suspected, confirmed, diagnostic orders). Moved out of TBRepo
 * unchanged.
 */
@Singleton
class TbPullRepo @Inject constructor(
    private val tbDao: TBDao,
    private val benDao: BenDao,
    private val preferenceDao: PreferenceDao,
    private val amritApiCaller: AmritApiCaller,
    private val tmcNetworkApiService: AmritApiService,
    private val database: InAppDb,
    @ApplicationContext private val context: Context,
    private val tbLocalRepo: TbLocalRepo,
    private val generalOpdRepo: GeneralOpdRepo,
    private val diagnosticOrderRepo: DiagnosticOrderRepo,
    private val tbPushRepo: TbPushRepo,
    private val benIdLocks: BenIdLocks
) {
    private fun becamePending(before: TBDiagnosticsCache?, after: TBDiagnosticsCache): Boolean {
        fun pending(status: String?) = status.equals(OrderStatus.PENDING.name, ignoreCase = true)
        return (pending(after.xrayOrderStatus) && !pending(before?.xrayOrderStatus)) ||
            (pending(after.trueNatOrderStatus) && !pending(before?.trueNatOrderStatus)) ||
            (pending(after.rifOrderStatus) && !pending(before?.rifOrderStatus))
    }

    private companion object {
        /**
         * Records per write transaction in the pull loops below.
         *
         * Each of those loops used to commit once per record. Room's InvalidationTracker fires
         * per transaction, so a 20,000-record payload invalidated BENEFICIARY/TB_* twenty
         * thousand times, and every invalidation re-ran every query the open screen observes -
         * including a full PagingSource refresh of BEN_BASIC_CACHE, which the view's scalar
         * subqueries tie to TB_SCREENING and TB_SUSPECTED. Measured on device, that feedback
         * loop (write -> invalidate -> multi-second refresh -> next write queues behind it)
         * cost 3.34s per record: 64 of 5,505 TB Suspected rows in 214 seconds.
         *
         * Chunking rather than one transaction for the whole payload keeps the write lock hold
         * bounded and lets the list fill in progressively, while still cutting invalidations by
         * three orders of magnitude.
         */
        const val pullWriteChunkSize = 500
    }

    /**
     * One TB getAll pull, shared by screening, General OPD, diagnostics, suspected and confirmed.
     * Returns 1 when [save] saved the reply (or [save]'s own result), 0 for "No record found",
     * [saveFailedResult] when [save] throws, -2 when the login had expired and the token was
     * refreshed (the pull runs again next sync), and -1 for anything else. An HTTP 401 that
     * reaches this function fails the pull: AmritApiCaller does not refresh on it, as before.
     * (OkHttp's TokenAuthenticator may still refresh and resend a 401 before it gets here; that
     * is unchanged.) Network and reply-parsing errors are thrown, except a timeout, which
     * returns -2.
     *
     * The reply is parsed once, and its statusCode and errorMessage read with [readStatus] and
     * [readErrorMessage], before it is checked for an expired login, so a reply they cannot
     * read fails the same way as before. The statusCode read here is what AmritApiCaller checks.
     */
    private suspend fun pullTbModule(
        module: String,
        logTag: String,
        request: suspend () -> retrofit2.Response<okhttp3.ResponseBody>,
        readStatus: (JSONObject) -> Int,
        readErrorMessage: (JSONObject) -> String,
        save: suspend (JSONObject) -> Int,
        saveFailedResult: Int = 0,
        expiredStatusCodes: Set<Int> = AmritApiCaller.AUTH_EXPIRED_STATUS_CODES,
        logNoRecordsCodes: Boolean = true,
    ): Int {
        var jsonObj: JSONObject? = null
        var errorMessage = ""
        var status = 0
        try {
            val result = amritApiCaller.call(
                request = request,
                readBody = { response ->
                    if (response.code() != 200) {
                        response.body()?.close()
                        null
                    } else {
                        response.body()?.string()?.also { body ->
                            val parsed = JSONObject(body)
                            errorMessage = readErrorMessage(parsed)
                            status = readStatus(parsed)
                            jsonObj = parsed
                        }
                    }
                },
                refreshOnHttp401 = false,
                expiredStatusCodes = expiredStatusCodes,
                retryAfterRefresh = false,
                // Already read in readBody: the body is not parsed again.
                statusCodeOf = { status },
            )
            return when (tbPullReply(result)) {
                is TbPullReply.Data -> {
                    Timber.d("Pull from amrit $module : $status")
                    when (tbPullStatus(status, errorMessage)) {
                        TbPullStatus.SAVE -> try {
                            save(jsonObj!!)
                        } catch (e: CancellationException) {
                            throw e // a cancelled pull must stop, not report 0 / -1 records
                        } catch (e: Exception) {
                            Timber.e(e, "$module entries not synced")
                            logSyncModule(module, "PULL", "FAILURE", "reason" to e.javaClass.simpleName)
                            saveFailedResult
                        }

                        TbPullStatus.NO_RECORDS -> {
                            if (logNoRecordsCodes) {
                                logSyncModule(module, "PULL", "NO_RECORDS_RETURNED",
                                    "received" to 0, "saved" to 0, "httpCode" to 200, "backendStatus" to 5000)
                            } else {
                                logSyncModule(module, "PULL", "NO_RECORDS_RETURNED", "received" to 0, "saved" to 0)
                            }
                            0
                        }

                        TbPullStatus.FAILED -> {
                            Timber.e("$logTag error : $status received, don't know what todo!?")
                            -1
                        }
                    }
                }

                TbPullReply.TokenRefreshed -> {
                    Timber.e("$logTag error : token refreshed, pull runs again next sync")
                    -2
                }

                TbPullReply.Failed -> -1
            }
        } catch (e: CancellationException) {
            throw e // a cancelled pull must stop, not report 0 / -1 records
        } catch (e: SocketTimeoutException) {
            Timber.e("$logTag error : $e")
            return -2
        } catch (e: IllegalStateException) {
            Timber.e("$logTag error : $e")
            return -1
        }
    }

    suspend fun getTBScreeningDetailsFromServer(): Int {
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            val villageId = preferenceDao.getLocationRecord()?.village?.id ?: return@withContext 0
            pullTbModule(
                module = "TB_SCREENING", logTag = "get_tb",
                request = {
                    tmcNetworkApiService.getTBScreeningData(
                        StopTbVillageRequest(providerServiceMapID = user.serviceMapId, villageID = villageId)
                    )
                },
                readStatus = { it.optInt("statusCode") },
                readErrorMessage = { it.optString("errorMessage") },
                save = { jsonObj ->
                    val saved = saveTBScreeningCacheFromNewResponse(jsonObj)
                    logSyncModule("TB_SCREENING", "PULL", "SUCCESS",
                        "received" to getStopTbDataArray(jsonObj).length(), "saved" to saved.size,
                        "skipped" to getStopTbDataArray(jsonObj).length() - saved.size)
                    1
                },
            )
        }
    }

    suspend fun getGeneralOpdDetailsFromServer(): Int {
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            val villageId = preferenceDao.getLocationRecord()?.village?.id ?: return@withContext 0
            pullTbModule(
                module = "GENERAL_OPD", logTag = "get_general_opd",
                request = {
                    tmcNetworkApiService.getGeneralOpdData(
                        StopTbVillageRequest(providerServiceMapID = user.serviceMapId, villageID = villageId)
                    )
                },
                readStatus = { it.getInt("statusCode") },
                readErrorMessage = { it.optString("errorMessage") },
                save = { jsonObj -> if (saveGeneralOpdCacheFromNewResponse(jsonObj)) 1 else -1 },
                // General OPD returned -1, not 0, when saving failed.
                saveFailedResult = -1,
            )
        }
    }

    suspend fun applyFeedTbScreenings(records: JSONArray) = withContext(Dispatchers.IO) {
        saveTBScreeningCacheFromNewResponse(feedResponse(records)).also {
            logSyncModule("TB_SCREENING", "PULL", "SUCCESS", "received" to records.length(), "saved" to it.size)
        }
    }

    suspend fun applyFeedGeneralOpd(records: JSONArray) = withContext(Dispatchers.IO) {
        saveGeneralOpdCacheFromNewResponse(feedResponse(records))
    }

    suspend fun applyFeedDiagnostics(records: JSONArray) = withContext(Dispatchers.IO) {
        saveTBDiagnosticsCacheFromNewResponse(feedResponse(records)).also {
            logSyncModule("TB_DIAGNOSTICS", "PULL", "SUCCESS", "received" to records.length(), "saved" to it.size)
        }
    }

    suspend fun applyFeedTbSuspected(records: JSONArray) = withContext(Dispatchers.IO) {
        saveTBSuspectedCacheFromResponse(JSONObject().put("userId", 0).put("tbSuspectedList", records).toString()).also {
            logSyncModule("TB_SUSPECTED", "PULL", "SUCCESS", "received" to records.length(), "saved" to it.size)
        }
    }

    suspend fun applyFeedTbConfirmed(records: JSONArray) = withContext(Dispatchers.IO) {
        saveTBConfirmedCacheFromResponse(
            JSONObject().put("userId", 0).put("tbConfirmedCases", records).toString(), rethrow = true
        ).also {
            logSyncModule("TB_CONFIRMED", "PULL", "SUCCESS", "received" to records.length(), "saved" to it.size)
        }
    }
    suspend fun applyFeedDiagnosticOrders(records: JSONArray) = withContext(Dispatchers.IO) {
        val latest = HashMap<Pair<Long, String>, Pair<Long, OrderResultData>>()
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            val benKey = item.optLong("beneficiaryId", 0L).takeIf { it > 0 } ?: continue
            val localType = when (item.optString("orderType").uppercase()) {
                "XRAY_CHEST" -> "XRAY_CHEST"
                "MTB", "MTB_PLUS", "SPUTUM_TRUENAT" -> "SPUTUM_TRUENAT"
                "MDR_RIF" -> "MDR_RIF"
                else -> continue
            }
            val orderId = item.optLong("id", 0L)
            val key = benKey to localType
            if ((latest[key]?.first ?: Long.MIN_VALUE) >= orderId) continue
            latest[key] = orderId to parseFeedOrder(item)
        }
        val typeOrder = listOf("SPUTUM_TRUENAT", "MDR_RIF", "XRAY_CHEST")
        val now = System.currentTimeMillis()
        val skippedBefore = preferenceDao.getFeedSkippedOrders()
        // Skipped-order entries for orders this page applies; removed only once they are applied,
        // so a page that fails part-way leaves them for DiagnosticResultPollWorker.
        val appliedSkipKeys = mutableListOf<String>()

        // Sorted TrueNat -> RIF -> X-ray and resolved to the local beneficiary; an older row than
        // an order this tablet just created is dropped.
        data class FeedOrder(val ben: BenRegCache, val localType: String, val serverRowId: Long, val data: OrderResultData)
        val bulk = ArrayList<FeedOrder>()
        // The feed's beneficiaryId is the beneficiary's beneficiaryId (the id order/push sends),
        // so it is looked up by primary key only; reading it as a benRegId could pick another patient.
        for ((key, value) in latest.entries.sortedBy { typeOrder.indexOf(it.key.second) }) {
            val (benKey, localType) = key
            val ben = benDao.getBen(benKey) ?: continue
            // Nothing to fetch later: the tablet's newer order reaches the feed on its own.
            if (isOlderThanLocalOrder(ben.beneficiaryId, localType, value.first, value.second, now)) continue
            bulk += FeedOrder(ben, localType, value.first, value.second)
        }

        // One set of locks and one write transaction for the page. Applying each order on its own
        // (lock, read, write TB_DIAGNOSTICS, read and write TB_SUSPECTED) committed four or so
        // transactions per order, and every commit re-ran the queries of whatever list screen was
        // open; with a thousand pending orders on first login that took about two seconds an
        // order. Rows that come out unchanged are not written at all, so a page that only
        // repeats what the tablet already holds costs no writes.
        var applied = 0
        var newPendingOrder = false
        if (bulk.isNotEmpty()) {
            var bulkApplied = 0
            // Households of beneficiaries this page confirms. saveTBSuspected() selects "Contact of
            // Known TB" on their members' screenings; this path writes TB_SUSPECTED directly, so
            // that runs below, once the locks and the transaction are released.
            val confirmedHouseholds = HashSet<Long>()
            benIdLocks.withLocks(bulk.map { it.ben.beneficiaryId }) {
                database.withTransaction {
                    for (order in bulk) {
                        val benId = order.ben.beneficiaryId
                        val skipKey = diagnosticOrderRepo.feedSkippedKey(benId, order.localType)
                        // Checked again under the lock: diagnosticOrderRepo.createOrder() saves a new order and records
                        // its time under this same lock, so one placed after the page was sorted
                        // above shows here, and the older feed row must not overwrite it.
                        if (isOlderThanLocalOrder(benId, order.localType, order.serverRowId, order.data, System.currentTimeMillis())) continue
                        val rawStatus = order.data.status
                        val status = if (rawStatus.isNullOrBlank()) "IN_PROGRESS" else rawStatus
                        val existing = tbDao.getTbDiagnosticsByBenId(benId)
                        // A late change to an order the row has already moved past.
                        if (OrderResultMerger.isOlderThanStoredOrder(existing, order.localType, order.serverRowId.takeIf { it > 0 })) {
                            if (skipKey in skippedBefore) appliedSkipKeys += skipKey
                            continue
                        }
                        val merged = OrderResultMerger.mergeOrderResult(
                            existing, benId, order.localType, order.data, status,
                            serverRowId = order.serverRowId.takeIf { it > 0 }
                        )
                        val synced = merged.copy(syncState = SyncState.SYNCED)
                        if (synced != existing) tbDao.saveTbDiagnostics(synced)
                        if (becamePending(existing, synced)) newPendingOrder = true
                        val existingSuspected = tbDao.getTbSuspected(benId)
                        val suspected = suspectedFromDiagnostics(existingSuspected, benId, synced)
                        if (suspected != null) {
                            order.ben.gpsLatitude?.let { suspected.latitude = it }
                            order.ben.gpsLongitude?.let { suspected.longitude = it }
                            if (suspected != existingSuspected) {
                                tbDao.saveTbSuspected(suspected)
                                if (suspected.isTBConfirmed == true || suspected.isConfirmed) {
                                    order.ben.householdId?.takeIf { it > 0L }?.let { confirmedHouseholds += it }
                                }
                            }
                        }
                        if (skipKey in skippedBefore) appliedSkipKeys += skipKey
                        bulkApplied++
                    }
                }
            }
            applied += bulkApplied
            Timber.d("Feed diagnostic orders: applied $bulkApplied of ${bulk.size} in one transaction")
            confirmedHouseholds.forEach { householdId ->
                try {
                    tbLocalRepo.applyKnownTbContactRiskFactors(householdId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Failed to apply known-TB contact risk factors after feed diagnostic orders")
                }
            }
        }
        preferenceDao.removeFeedSkippedOrders(appliedSkipKeys)

        // The poll worker stops when nothing is pending; a new device order (made by the hub from an
        // uploaded screening) restarts it, so results still arrive if the feed later stops.
        if (newPendingOrder) WorkerUtils.triggerDiagnosticResultPollWorker(context)

        if (applied > 0) {
            // Pushes whatever TB_SUSPECTED rows are waiting, including ones an earlier failed
            // upload left behind; it returns at once when there are none.
            try {
                tbPushRepo.pushUnSyncedRecordsTBSuspected()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to push TB Suspected after applying feed diagnostic orders")
            }
        }
        applied
    }

    private val nikshayBackfillDone = java.util.concurrent.atomic.AtomicBoolean(false)

    // Once per process: fill beneficiaries whose Nikshay ID only sits on TB records pulled earlier.
    suspend fun backfillNikshayIdsOnce() = withContext(Dispatchers.IO) {
        if (!nikshayBackfillDone.compareAndSet(false, true)) return@withContext
        try {
            val updated = benDao.backfillNikshayIdFromTbRecords()
            Timber.d("Nikshay ID backfill updated $updated beneficiaries")
        } catch (e: CancellationException) {
            nikshayBackfillDone.set(false)
            throw e
        } catch (e: Exception) {
            nikshayBackfillDone.set(false)
            Timber.e(e, "Nikshay ID backfill failed")
        }
    }

    private suspend fun logTbSkip(module: String, item: JSONObject?, index: Int?, reason: String,
                                  state: SyncState? = null, localUpdatedAt: Long? = null,
                                  serverUpdatedAt: Long? = null) {
        logSyncSkip(module, "PULL", reason, "recordIndex" to index,
            "recordId" to item?.optLong("id", 0L)?.takeIf { it > 0L },
            "benRegId" to (item?.optLong("beneficiaryRegID", 0L)?.takeIf { it > 0L }
                ?: item?.optLong("benRegID", 0L)?.takeIf { it > 0L }),
            "localSyncState" to state?.name, "localUpdatedAt" to localUpdatedAt,
            "serverUpdatedAt" to serverUpdatedAt)
    }

    /** One `diagnosticOrder` feed record, in the `results` list shape or the older flat one. */
    private fun parseFeedOrder(item: JSONObject): OrderResultData {
        val resultsArray = item.optJSONArray("results")
        val results = resultsArray?.let { array ->
            (0 until array.length()).mapNotNull { index ->
                val entry = array.optJSONObject(index) ?: return@mapNotNull null
                DiagnosticResultEntry(
                    resultType = entry.optStringOrNull("resultType"),
                    providerStatus = entry.optStringOrNull("providerStatus"),
                    resultSummary = entry.optStringOrNull("resultSummary"),
                    tbPresence = entry.optNullableBoolean("tbPresence"),
                    tbConfidence = if (entry.has("tbConfidence") && !entry.isNull("tbConfidence")) entry.optDouble("tbConfidence") else null,
                    drugResistancePresence = entry.optNullableBoolean("drugResistancePresence")
                )
            }
        }
        return OrderResultData(
            externalOrderId = item.optStringOrNull("externalOrderId"),
            orderType = item.optStringOrNull("orderType"),
            status = item.optStringOrNull("status"),
            providerStatus = item.optStringOrNull("providerStatus"),
            resultSummary = item.optStringOrNull("resultSummary"),
            tbPresence = item.optNullableBoolean("tbPresence"),
            drugResistancePresence = item.optNullableBoolean("drugResistancePresence"),
            errorMessage = item.optStringOrNull("errorMessage"),
            results = results,
            reasonToCloseXray = item.optStringOrNull("reasonToCloseXray"),
            reasonToCloseMTB = item.optStringOrNull("reasonToCloseMTB"),
            reasonToCloseMDRRIF = item.optStringOrNull("reasonToCloseMDRRIF")
        )
    }

    private suspend fun isOlderThanLocalOrder(
        benId: Long, localType: String, serverRowId: Long, data: OrderResultData, now: Long
    ): Boolean {
        val createdAt = diagnosticOrderRepo.orderCreatedTimestamps["${benId}_$localType"] ?: return false
        if (now - createdAt >= diagnosticOrderRepo.ORDER_STATUS_GRACE_PERIOD_MS) return false
        val stored = tbDao.getTbDiagnosticsByBenId(benId)
        // A newer order than the one just created (e.g. a server reorder) is never dropped: the feed
        // won't send its row again.
        if (OrderResultMerger.isNewerThanStoredOrder(stored, localType, serverRowId.takeIf { it > 0 })) return false
        val feedOrderId = data.externalOrderId.asValidOrderId() ?: return true
        val localOrderId = stored?.orderIdFor(localType).asValidOrderId() ?: return true
        return feedOrderId != localOrderId
    }

    private fun feedResponse(records: JSONArray): JSONObject =
        JSONObject().put("statusCode", 200).put("data", JSONObject().put("data", records))

    private suspend fun saveTBScreeningCacheFromNewResponse(jsonObj: JSONObject): MutableList<TBScreeningCache> {
        val tbScreeningList = mutableListOf<TBScreeningCache>()
        val records = when (val data = jsonObj.opt("data")) {
            is org.json.JSONArray -> data
            is JSONObject -> data.optJSONArray("data") ?: org.json.JSONArray()
            else -> org.json.JSONArray()
        }
        // One transaction per [pullWriteChunkSize] records instead of one per record - see that
        // constant for why. The inner `for` is local to the lambda, so `continue` still skips a
        // single record rather than ending the chunk.
        //
        // Both lookups are resolved for the whole chunk up front. Done per record, they cost
        // three statements each: benRegId carries no index (the primary key is beneficiaryId),
        // so `getBenByRegId` scanned the entire beneficiary table - 9,987 wide rows on a camp
        // device - to read one id, once per record. At ~10,000 records that is ~10,000 full
        // scans for this domain alone, which is what holds the database for the length of a
        // pull and leaves the beneficiary list waiting seconds for a query that costs 54 ms.
        for (chunkStart in 0 until records.length() step pullWriteChunkSize) {
            val chunkEnd = minOf(chunkStart + pullWriteChunkSize, records.length())
            database.withTransaction {
                val chunkItems = (chunkStart until chunkEnd).mapNotNull { index ->
                    val item = records.optJSONObject(index)
                    if (item == null) {
                        logTbSkip("TB_SCREENING", null, index, "INVALID_RECORD_OBJECT")
                        return@mapNotNull null
                    }
                    val benRegId = item.optLong("beneficiaryRegID", 0L).takeIf { regId -> regId > 0 }
                    if (benRegId == null) {
                        logTbSkip("TB_SCREENING", item, index, "BENEFICIARY_REGISTRATION_ID_MISSING")
                        return@mapNotNull null
                    }
                    item to benRegId
                }
                // associateBy keeps the last duplicate; the per-record query it replaces used
                // LIMIT 1 with no ORDER BY, which SQLite answers with the first row in scan
                // order, so resolve ties by the lowest id to match the old behaviour.
                val benIdByRegId = benDao.getBenIdsByRegIds(chunkItems.map { (_, regId) -> regId })
                    .groupBy { mapping -> mapping.benRegId }
                    .mapValues { (_, mappings) -> mappings.minOf { mapping -> mapping.beneficiaryId } }
                // Mutable, because the per-record version wrote each row immediately and so a
                // second record for the same beneficiary in the same chunk compared against the
                // row the first one had just written. Keeping that matters: a brand-new row
                // carries id = 0, and inserting it twice would create two rows for one
                // beneficiary rather than updating one.
                val existingByBenId = tbDao.getTbScreeningByBenIds(benIdByRegId.values.toList())
                    .groupBy { screening -> screening.benId }
                    .mapValues { (_, screenings) -> screenings.minByOrNull { screening -> screening.id }!! }
                    .toMutableMap()
                val pendingWrites = linkedMapOf<Long, TBScreeningCache>()

                for ((item, benRegId) in chunkItems) {
                    val benId = benIdByRegId[benRegId]
                    if (benId == null) {
                        logTbSkip("TB_SCREENING", item, null, "BENEFICIARY_NOT_FOUND_LOCALLY")
                        continue
                    }
                    val visitDate = getLongFromDateMultipleSupport(item.optString("visitDate"))
                    val existing = existingByBenId[benId]
                    val serverUpdatedDate = getServerUpdatedDate(item)
                    if (!shouldApplyServerRecord(existing?.syncState, existing?.serverUpdatedDate, serverUpdatedDate)) {
                        // Still learn the visitCode, so the next re-send updates this hub row.
                        val serverVisitCode = item.optPositiveLongOrNull("visitCode")
                        if (existing != null && existing.visitCode == null && serverVisitCode != null) {
                            val learned = existing.copy(visitCode = serverVisitCode)
                            existingByBenId[benId] = learned
                            // A row written earlier in this chunk is saved below, so carry the code there.
                            if (benId in pendingWrites) pendingWrites[benId] = learned
                            else tbDao.setTbScreeningVisitCode(existing.id, serverVisitCode)
                        }
                        logTbSkip("TB_SCREENING", item, null,
                            if (existing?.syncState != SyncState.SYNCED) "LOCAL_PENDING_EDITS_PROTECTED"
                            else "SERVER_VERSION_NOT_NEWER", existing?.syncState,
                            existing?.serverUpdatedDate, serverUpdatedDate)
                        continue
                    }
                    val cache = (existing ?: TBScreeningCache(benId = benId)).copy(
                        visitDate = visitDate,
                        coughMoreThan2Weeks = item.optNullableBoolean("coughMoreThan2Weeks"),
                        bloodInSputum = item.optNullableBoolean("bloodInSputum"),
                        feverMoreThan2Weeks = item.optNullableBoolean("feverMoreThan2Weeks"),
                        lossOfWeight = item.optNullableBoolean("lossOfWeight"),
                        nightSweats = item.optNullableBoolean("nightSweats"),
                        historyOfTb = item.optNullableBoolean("historyOfTb"),
                        takingAntiTBDrugs = item.optNullableBoolean("takingAntiTBDrugs"),
                        familySufferingFromTB = item.optNullableBoolean("familySufferingFromTB"),
                        riseOfFever = item.optNullableBoolean("riseOfFever"),
                        lossOfAppetite = item.optNullableBoolean("lossOfAppetite"),

                        chestPain = item.optNullableBoolean("chestPain") ?: existing?.chestPain,
                        shortnessOfBreath = item.optNullableBoolean("shortnessOfBreath") ?: existing?.shortnessOfBreath,
                        fatigue = item.optNullableBoolean("fatigue") ?: existing?.fatigue,
                        failureToGainWeightInChildren = item.optNullableBoolean("failureToGainWeightInChildren") ?: existing?.failureToGainWeightInChildren,
                        decreasedActivityOrPlayfulnessInChildren = item.optNullableBoolean("decreasedActivityOrPlayfulnessInChildren") ?: existing?.decreasedActivityOrPlayfulnessInChildren,
                        otherSymptoms = item.optNullableBoolean("otherSymptoms") ?: existing?.otherSymptoms,
                        otherSymptomsDetails = if (item.has("otherSymptomsDetails")) {
                            item.optStringOrNull("otherSymptomsDetails")
                        } else if (item.optNullableBoolean("otherSymptoms") == false) {
                            null
                        } else {
                            existing?.otherSymptomsDetails
                        },
                        eptbSymptoms = EptbSymptoms.fromServer(
                            hasField = item.has("eptbSymptoms"),
                            serverValue = item.optStringListOrNull("eptbSymptoms"),
                            serverOtherSymptoms = item.optNullableBoolean("otherSymptoms"),
                            existing = existing?.eptbSymptoms
                        ),
                        tbTreatmentCompletionDuration = TbHistory.fromServer(
                            hasField = item.has("tbTreatmentCompletionDuration"),
                            serverValue = item.optIntOrNull("tbTreatmentCompletionDuration"),
                            serverHistoryOfTb = item.optNullableBoolean("historyOfTb"),
                            existing = existing?.tbTreatmentCompletionDuration
                        ),
                        tbTreatmentCompletionDurationUnit = TbHistory.fromServer(
                            hasField = item.has("tbTreatmentCompletionDurationUnit"),
                            serverValue = TbHistory.UNITS.getOrNull(
                                TbHistory.unitIndex(item.optStringOrNull("tbTreatmentCompletionDurationUnit"))
                            ),
                            serverHistoryOfTb = item.optNullableBoolean("historyOfTb"),
                            existing = existing?.tbTreatmentCompletionDurationUnit
                        ),
                        referredForDigitalChestXray = item.optNullableBoolean("referredForDigitalChestXray"),
                        referredForSputumCollection = item.optNullableBoolean("referredForSputumCollection"),
                        sputumSampleSubmittedAt = item.optStringOrNull("sputumSampleSubmittedAt"),
                        recommendedForTruenatTest = item.optNullableBoolean("recommendedForTruenat"),
                        recommendedForLiquidCultureTest = item.optNullableBoolean("recommendedForLiquidCulture"),
                        reasonForDenialForGettingTested = item.optStringListOrNull("testDenialReasons"),
                        keyPopulationRiskFactorIds = item.optIntListOrNull("keyPopulationRiskFactorIds"),
                        keyPopulationRiskFactors = item.optStringListOrNull("keyPopulationRiskFactors"),
                        hivStatusId = item.optIntOrNull("hivStatusId"),
                        hivStatus = item.optStringOrNull("hivStatus"),
                        serverUpdatedDate = serverUpdatedDate.takeIf { it > 0L },
                        syncState = SyncState.SYNCED,
                        visitCode = item.optPositiveLongOrNull("visitCode") ?: existing?.visitCode
                    )
                    existingByBenId[benId] = cache
                    pendingWrites[benId] = cache
                    tbScreeningList.add(cache)
                }
                // One batched insert per chunk rather than one statement per record.
                if (pendingWrites.isNotEmpty()) tbDao.saveTbScreening(pendingWrites.values.toList())
            }
        }
        return tbScreeningList
    }

    private suspend fun saveGeneralOpdCacheFromNewResponse(jsonObj: JSONObject): Boolean {
        val records = getStopTbDataArray(jsonObj)
        var savedCount = 0
        var skippedCount = 0
        var invalidCount = 0
        // One transaction per [pullWriteChunkSize] records instead of one per record - see that
        // constant for why. Room's withTransaction is reentrant, so the per-record one inside
        // `save` below joins this chunk's transaction rather than committing on its own; the
        // prescription rows a record rewrites therefore still land atomically with it.
        var complete = true
        var recordsBeforeChunk = 0
        (0 until records.length()).map { index -> records.optJSONObject(index) }
            .chunked(pullWriteChunkSize)
            .forEach { chunk ->
                val chunkOffset = recordsBeforeChunk
                // benRegId has no index: one lookup for the chunk instead of a scan per record.
                val chunkRegIds = chunk.mapNotNull { item -> item?.optLong("beneficiaryRegID", 0L)?.takeIf { it > 0 } }.distinct()
                val benIdByRegId = if (chunkRegIds.isEmpty()) emptyMap() else
                    benDao.getBenIdsByRegIds(chunkRegIds).associate { mapping -> mapping.benRegId to mapping.beneficiaryId }
                val savedIds = mutableListOf<Int>()
                database.withTransaction {
                    val chunkComplete = processGeneralOpdPullBatch(
                        records = chunk,
                        parse = { record ->
                            val item = requireNotNull(record) { "Invalid General OPD record" }
                            val hasDrugs = item.has("drugs") && !item.isNull("drugs")
                            if (hasDrugs) {
                                val drugs = requireNotNull(item.optJSONArray("drugs")) { "Invalid General OPD drugs array" }
                                GeneralOpdDrugResponse.parsePrescriptions(drugs.toString(), 0)
                            } else emptyList()
                        },
                        save = saveRecord@ { record, incomingRows ->
                            val item = requireNotNull(record)
                            val benRegId = item.optLong("beneficiaryRegID", 0L).takeIf { it > 0 }
                            if (benRegId == null) {
                                skippedCount++
                                logTbSkip("GENERAL_OPD", item, null, "BENEFICIARY_REGISTRATION_ID_MISSING")
                                return@saveRecord
                            }
                            val ben = benIdByRegId[benRegId]?.let { benId -> benDao.getBen(benId) }
                            if (ben == null) {
                                skippedCount++
                                logTbSkip("GENERAL_OPD", item, null, "BENEFICIARY_NOT_FOUND_LOCALLY")
                                return@saveRecord
                            }
                            val serverUpdatedDate = getServerUpdatedDate(item)
                            val incomingComplaints = item.optChiefComplaintsOrNull()
                            val hasDrugs = item.has("drugs") && !item.isNull("drugs")
                            database.withTransaction perRecord@ {
                                val existing = tbDao.getGeneralOpd(ben.beneficiaryId)
                                val applyRecord = shouldApplyServerRecord(existing?.syncState,
                                    existing?.serverUpdatedDate, serverUpdatedDate)
                                val recoverDrugs = canRecoverGeneralOpdDrugs(existing, incomingRows, serverUpdatedDate)
                                if (!applyRecord && !recoverDrugs) {
                                    if (canRecoverChiefComplaints(existing, incomingComplaints, serverUpdatedDate)) {
                                        val recovered = existing!!.copy(chiefComplaints = incomingComplaints,
                                            chiefComplaintIds = null)
                                        savedIds.add(tbDao.saveGeneralOpd(recovered).toInt())
                                        savedCount++
                                        return@perRecord
                                    }
                                    skippedCount++
                                    logTbSkip("GENERAL_OPD", item, null,
                                        if (existing?.syncState != SyncState.SYNCED) "LOCAL_PENDING_EDITS_PROTECTED"
                                        else "SERVER_VERSION_NOT_NEWER", existing?.syncState,
                                        existing?.serverUpdatedDate, serverUpdatedDate)
                                    return@perRecord
                                }
                                val complaints = incomingComplaints ?: existing?.chiefComplaints
                                val cache = (existing ?: GeneralOpdCache(benId = ben.beneficiaryId)).copy(
                                    chiefComplaints = complaints,
                                    chiefComplaintIds = existing?.chiefComplaintIds?.takeIf { complaints == existing?.chiefComplaints },
                                    medications = if (incomingRows.isNotEmpty()) incomingRows.map { it.medicine }
                                        else item.optStringOrNull("medication")?.split(",")?.map { it.trim() }
                                            ?.filter { it.isNotBlank() } ?: existing?.medications,
                                    dosage = item.optStringOrNull("dosage") ?: existing?.dosage,
                                    frequency = if (incomingRows.isNotEmpty()) incomingRows.joinToString(", ") { it.frequency }
                                        else item.optStringOrNull("frequency") ?: existing?.frequency,
                                    duration = if (incomingRows.isNotEmpty()) incomingRows.joinToString(", ") {
                                        "${it.durationCount} ${it.durationUnit}"
                                    } else item.optStringOrNull("duration") ?: existing?.duration,
                                    notes = item.optStringOrNull("notes") ?: existing?.notes,
                                    drugStatus = item.optStringOrNull("drugStatus") ?: existing?.drugStatus,
                                    serverUpdatedDate = serverUpdatedDate.takeIf { it > 0L },
                                    syncState = SyncState.SYNCED
                                )
                                val opdId = tbDao.saveGeneralOpd(cache).toInt()
                                savedIds.add(opdId)
                                savedCount++
                                // Parent and per-drug rows must become visible together, never from different revisions.
                                if (hasDrugs || cache.medications != existing?.medications ||
                                    cache.frequency != existing?.frequency || cache.duration != existing?.duration) {
                                    tbDao.deleteGeneralOpdPrescriptions(opdId)
                                    if (incomingRows.isNotEmpty()) tbDao.insertGeneralOpdPrescriptions(
                                        incomingRows.map { it.copy(opdId = opdId) })
                                }
                            }
                        },
                        onInvalid = { index, error ->
                            invalidCount++
                            skippedCount++
                            logTbSkip("GENERAL_OPD", chunk[index], chunkOffset + index, generalOpdSkipReason(error))
                            Timber.e("General OPD pull skipped invalid record at index ${chunkOffset + index} (${error.javaClass.simpleName})")
                        }
                    )
                    if (!chunkComplete) complete = false
                }
                SyncDailyStore.record("GENERAL_OPD", savedIds, "PULL", "SUCCESS")
                recordsBeforeChunk += chunk.size
            }
        logSyncModule("GENERAL_OPD", "PULL", if (complete) "SUCCESS" else "PARTIAL_FAILURE",
            "received" to records.length(), "saved" to savedCount, "skipped" to skippedCount,
            "failed" to invalidCount)
        return complete
    }

    suspend fun getTbDiagnosticsDetailsFromServer(): Int {
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            val villageId = preferenceDao.getLocationRecord()?.village?.id ?: return@withContext 0
            pullTbModule(
                module = "TB_DIAGNOSTICS", logTag = "get_tb_diagnostics",
                request = {
                    tmcNetworkApiService.getTBDiagnosticsData(
                        StopTbVillageRequest(providerServiceMapID = user.serviceMapId, villageID = villageId)
                    )
                },
                readStatus = { it.getInt("statusCode") },
                readErrorMessage = { it.optString("errorMessage") },
                save = { jsonObj ->
                    val saved = saveTBDiagnosticsCacheFromNewResponse(jsonObj)
                    logSyncModule("TB_DIAGNOSTICS", "PULL", "SUCCESS",
                        "received" to getStopTbDataArray(jsonObj).length(), "saved" to saved.size,
                        "skipped" to getStopTbDataArray(jsonObj).length() - saved.size)
                    1
                },
            )
        }
    }

    private suspend fun saveTBDiagnosticsCacheFromNewResponse(jsonObj: JSONObject): MutableList<TBDiagnosticsCache> {
        val tbDiagnosticsList = mutableListOf<TBDiagnosticsCache>()
        val records = getStopTbDataArray(jsonObj)
        // One transaction per [pullWriteChunkSize] records instead of one per record - see that
        // constant for why.
        //
        // Unlike every other TB_DIAGNOSTICS write path in this file, this pull used to read
        // `existing` once and write much later (after the full network round-trip for every
        // beneficiary in the response) with no lock at all — a wide TOCTOU window where a
        // concurrent diagnosticOrderRepo.createOrder()/submitManualResult() write (e.g. re-ordering a Closed order,
        // which correctly clears naatResult/trueNatRifResult/reasonNotConducted*) could land in
        // between and then get silently overwritten by this pull's stale snapshot. The read still
        // happens immediately before the decision and the write, and now additionally inside the
        // transaction that commits it, so that window stays closed.
        //
        // The chunk's locks are all taken before the transaction opens. Taking them the other way
        // round would let this loop hold the write lock while waiting on a beneficiary lock held
        // by DiagnosticResultPollWorker, which would itself be waiting for that write lock.
        for (chunkStart in 0 until records.length() step pullWriteChunkSize) {
            val chunkEnd = minOf(chunkStart + pullWriteChunkSize, records.length())
            // benRegId has no index, so resolve the chunk's ids in one query (was two full-table
            // scans per record). Only ids resolved here get a lock; a beneficiary registered after
            // this lookup is left for the next pull, as before - re-applying is idempotent.
            val chunkRegIds = (chunkStart until chunkEnd).mapNotNull { index ->
                records.optJSONObject(index)?.optLong("benRegID", 0L)?.takeIf { it > 0 }
            }.distinct()
            val benIdByRegId = if (chunkRegIds.isEmpty()) emptyMap() else
                benDao.getBenIdsByRegIds(chunkRegIds).associate { mapping -> mapping.benRegId to mapping.beneficiaryId }
            // Skip reasons for records this chunk can't apply, logged outside the locks below.
            for (index in chunkStart until chunkEnd) {
                val item = records.optJSONObject(index)
                if (item == null) {
                    logTbSkip("TB_DIAGNOSTICS", null, index, "INVALID_RECORD_OBJECT")
                    continue
                }
                val benRegId = item.optLong("benRegID", 0L).takeIf { it > 0 }
                if (benRegId == null) {
                    logTbSkip("TB_DIAGNOSTICS", item, index, "BENEFICIARY_REGISTRATION_ID_MISSING")
                } else if (benRegId !in benIdByRegId) {
                    logTbSkip("TB_DIAGNOSTICS", item, index, "BENEFICIARY_NOT_FOUND_LOCALLY")
                }
            }
            val chunkBenIds = benIdByRegId.values.toSet()
            if (chunkBenIds.isEmpty()) continue
            benIdLocks.withLocks(chunkBenIds) {
                database.withTransaction {
                    for (index in chunkStart until chunkEnd) {
                        val item = records.optJSONObject(index) ?: continue
                        val benRegId = item.optLong("benRegID", 0L).takeIf { it > 0 } ?: continue
                        val benId = benIdByRegId[benRegId] ?: continue
                        val visitDate = getLongFromDateMultipleSupport(item.optString("visitDate"))
                        val serverUpdatedDate = getServerUpdatedDate(item)
                        val existing = tbDao.getTbDiagnostics(benId)
                        if (!shouldApplyServerRecord(existing?.syncState, existing?.serverUpdatedDate, serverUpdatedDate)) {
                            logTbSkip("TB_DIAGNOSTICS", item, index,
                                if (existing?.syncState != SyncState.SYNCED) "LOCAL_PENDING_EDITS_PROTECTED"
                                else "SERVER_VERSION_NOT_NEWER", existing?.syncState,
                                existing?.serverUpdatedDate, serverUpdatedDate)
                            continue
                        }
                        val pulledXrayOrderId = item.optStringOrNull("xrayOrderId") ?: existing?.xrayOrderId
                        val pulledTrueNatOrderId = item.optStringOrNull("trueNatOrderId") ?: existing?.trueNatOrderId
                        val cache = (existing ?: TBDiagnosticsCache(benId = benId)).copy(
                            visitDate = visitDate,
                            nikshayId = item.optStringOrNull("nikshayId") ?: existing?.nikshayId,
                            isChestXRayDone = item.optNullableBoolean("isDigitalChestXrayConducted") ?: existing?.isChestXRayDone,
                            chestXRayResult = item.optStringOrNull("digitalChestXrayResult") ?: existing?.chestXRayResult,
                            isNaatConducted = item.optNullableBoolean("isTruenatConducted") ?: existing?.isNaatConducted,
                            naatResult = item.optStringOrNull("truenatResult") ?: existing?.naatResult,
                            recommendedForLiquidCultureTest = item.optNullableBoolean("recommendedForLiquidCulture") ?: existing?.recommendedForLiquidCultureTest,
                            liquidCultureResult = item.optStringOrNull("liquidCultureResult") ?: existing?.liquidCultureResult,
                            xrayOrderId = pulledXrayOrderId,
                            // The row id belongs to the old order once the order id changes.
                            xrayOrderServerId = existing?.xrayOrderServerId?.takeIf { pulledXrayOrderId == existing.xrayOrderId },
                            xrayOrderStatus = item.optStringOrNull("xrayOrderStatus") ?: existing?.xrayOrderStatus,
                            trueNatOrderId = pulledTrueNatOrderId,
                            trueNatOrderServerId = existing?.trueNatOrderServerId?.takeIf { pulledTrueNatOrderId == existing.trueNatOrderId },
                            trueNatOrderStatus = item.optStringOrNull("trueNatOrderStatus") ?: existing?.trueNatOrderStatus,
                            trueNatRifResult = item.optStringOrNull("trueNatRifResult") ?: existing?.trueNatRifResult,
                            rifOrderId = item.optStringOrNull("rifOrderId") ?: existing?.rifOrderId,
                            rifOrderStatus = item.optStringOrNull("rifOrderStatus") ?: existing?.rifOrderStatus,
                            sputumCollectionDate = item.optLong("sputumCollectionDate")
                                .takeIf { it > 0L }
                                ?: item.optStringOrNull("sputumCollectionDate")?.toLongOrNull()?.takeIf { it > 0L }
                                ?: item.optStringOrNull("sputumCollectionDate")
                                    ?.let { getLongFromDateMultipleSupport(it).takeIf { parsed -> parsed > 0L } }
                                ?: existing?.sputumCollectionDate,
                            serverUpdatedDate = serverUpdatedDate.takeIf { it > 0L },
                            syncState = SyncState.SYNCED
                        )
                        // An unchanged row is not rewritten: every write re-runs all live queries
                        // on TB_DIAGNOSTICS (records without a parseable updateDate always pass
                        // shouldApplyServerRecord). It is still returned to the caller as before.
                        if (cache != existing) tbDao.saveTbDiagnostics(cache)
                        benDao.linkNikshayId(benId, cache.nikshayId)
                        tbDiagnosticsList.add(cache)
                    }
                }
            }
        }
        return tbDiagnosticsList
    }

    suspend fun getTbSuspectedDetailsFromServer(): Int {
        return withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")
            val villageId = preferenceDao.getLocationRecord()?.village?.id
            pullTbModule(
                module = "TB_SUSPECTED", logTag = "get_tb",
                request = {
                    tmcNetworkApiService.getTBSuspectedData(
                        GetDataPaginatedRequest(
                            ashaId = user.userId,
                            pageNo = 0,
                            fromDate = BenRepo.getCurrentDate(Konstants.defaultTimeStamp),
                            toDate = getCurrentDate(),
                            providerServiceMapID = user.serviceMapId,
                            villageID = villageId
                        )
                    )
                },
                readStatus = { it.getInt("statusCode") },
                // getString, as before: a reply without errorMessage fails the pull.
                readErrorMessage = { it.getString("errorMessage") },
                save = { jsonObj ->
                    val saved = saveTBSuspectedCacheFromResponse(jsonObj.getString("data"))
                    logSyncModule("TB_SUSPECTED", "PULL", "SUCCESS", "saved" to saved.size,
                        "received" to null)
                    1
                },
            )
        }
    }

    private suspend fun saveTBSuspectedCacheFromResponse(dataObj: String): MutableList<TBSuspectedCache> {
        val tbSuspectedList = mutableListOf<TBSuspectedCache>()
        val requestDTO = Gson().fromJson(dataObj, TBSuspectedRequestDTO::class.java)
        // One transaction per [pullWriteChunkSize] records instead of one per record. Nothing
        // inside the loop touches the network, so the write lock is only held for local work.
        requestDTO?.tbSuspectedList.orEmpty().chunked(pullWriteChunkSize).forEach { chunk ->
            // Locks first, then the transaction, as the diagnostics pull does: markTbSuspectedConfirmed
            // and the diagnostics -> suspected sync read and rewrite a row under its beneficiary's
            // lock, and a pulled change committed between their read and write would be lost.
            benIdLocks.withLocks(chunk.map { it.benId }.toSet()) {
            database.withTransaction {
                chunk.forEach { tbSuspectedDTO ->
                    tbSuspectedDTO.visitDate?.let {
                        val matchedByVisitDate: TBSuspectedCache? =
                            tbDao.getTbSuspected(
                                tbSuspectedDTO.benId,
                                getLongFromDate(tbSuspectedDTO.visitDate),
                                getLongFromDate(tbSuspectedDTO.visitDate) - 19_800_000
                            )
                        val tbSuspectedCache = matchedByVisitDate ?: tbDao.getTbSuspected(tbSuspectedDTO.benId)
                        val cache = tbSuspectedDTO.toCache().let { incoming ->
                            tbSuspectedCache?.copy(
                                visitDate = incoming.visitDate,
                                visitLabel = incoming.visitLabel,
                                typeOfTBCase = incoming.typeOfTBCase,
                                reasonForSuspicion = incoming.reasonForSuspicion,
                                // The server keeps no column for these, so a pulled record
                                // carries null; keep what the tablet derived.
                                hasSymptoms = tbSuspectedDTO.hasSymptoms ?: tbSuspectedCache.hasSymptoms,
                                isSputumCollected = incoming.isSputumCollected,
                                sputumSubmittedAt = incoming.sputumSubmittedAt,
                                nikshayId = incoming.nikshayId,
                                sputumTestResult = incoming.sputumTestResult,
                                isChestXRayDone = incoming.isChestXRayDone,
                                chestXRayResult = incoming.chestXRayResult,
                                isAICoughAssessmentDone = incoming.isAICoughAssessmentDone,
                                aiCoughAssessmentResult = incoming.aiCoughAssessmentResult,
                                isNaatConducted = incoming.isNaatConducted ?: tbSuspectedCache.isNaatConducted,
                                naatResult = incoming.naatResult ?: tbSuspectedCache.naatResult,
                                // No tb_suspected column either; keep the tablet's copy.
                                recommendedForLiquidCultureTest = incoming.recommendedForLiquidCultureTest ?: tbSuspectedCache.recommendedForLiquidCultureTest,
                                isLiquidCultureConducted = incoming.isLiquidCultureConducted ?: tbSuspectedCache.isLiquidCultureConducted,
                                liquidCultureResult = incoming.liquidCultureResult ?: tbSuspectedCache.liquidCultureResult,
                                referralFacility = incoming.referralFacility,
                                isTBConfirmed = incoming.isTBConfirmed,
                                isDRTBConfirmed = incoming.isDRTBConfirmed,
                                otherReasonForSuspicion = incoming.otherReasonForSuspicion,
                                isConfirmed = incoming.isConfirmed,
                                latitude = incoming.latitude ?: tbSuspectedCache.latitude,
                                longitude = incoming.longitude ?: tbSuspectedCache.longitude,
                                address = incoming.address ?: tbSuspectedCache.address,
                                referred = incoming.referred,
                                followUps = incoming.followUps,
                                serverUpdatedDate = incoming.serverUpdatedDate,
                                syncState = SyncState.SYNCED
                            ) ?: incoming
                        }
                        val shouldApply = shouldApplyServerRecord(
                            tbSuspectedCache?.syncState,
                            tbSuspectedCache?.serverUpdatedDate,
                            cache.serverUpdatedDate ?: 0L
                        )
                        Timber.d("SYNC_DIAG TB Suspected pull: benId=${tbSuspectedDTO.benId} serverId=${tbSuspectedDTO.id} matchedLocalId=${tbSuspectedCache?.id} localSyncState=${tbSuspectedCache?.syncState} localServerUpdatedDate=${tbSuspectedCache?.serverUpdatedDate} incomingServerUpdatedDate=${cache.serverUpdatedDate} shouldApply=$shouldApply")
                        if (shouldApply) {
                            val beneficiary = benDao.getBen(tbSuspectedDTO.benId)
                            if (beneficiary != null) {
                                tbDao.saveTbSuspected(cache)
                                benDao.linkNikshayId(beneficiary.beneficiaryId, cache.nikshayId)
                                tbSuspectedList.add(cache)
                            } else {
                                logSyncSkip("TB_SUSPECTED", "PULL", "BENEFICIARY_NOT_FOUND_LOCALLY",
                                    "benId" to tbSuspectedDTO.benId, "recordId" to tbSuspectedDTO.id)
                            }
                        } else if (tbSuspectedCache != null && tbSuspectedCache.syncState != SyncState.SYNCED) {
                            logSyncSkip("TB_SUSPECTED", "PULL", "LOCAL_PENDING_EDITS_PROTECTED",
                                "benId" to tbSuspectedDTO.benId, "recordId" to tbSuspectedDTO.id)
                            Timber.w("SYNC_DIAG TB Suspected pull: benId=${tbSuspectedDTO.benId} server already has this record (serverId=${tbSuspectedDTO.id}) but local id=${tbSuspectedCache.id} is stuck at syncState=${tbSuspectedCache.syncState} — reconciliation SKIPPED, will remain unsynced until a push of this local row succeeds")
                        }
                    }
                }
            }
            }
        }
        return tbSuspectedList
    }

    suspend fun getTbConfirmedDetailsFromServer(): Int {
        return withContext(Dispatchers.IO) {

            // Unlike the other pulls, any error (no user, network, bad reply) returns -1 here.
            try {
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

                pullTbModule(
                    module = "TB_CONFIRMED", logTag = "get_tb_confirmed",
                    request = { tmcNetworkApiService.getTBConfirmedData() },
                    readStatus = { it.getInt("statusCode") },
                    readErrorMessage = { it.getString("errorMessage") },
                    // Only 5002 refreshed the token here; a body statusCode 401 failed the pull.
                    expiredStatusCodes = setOf(5002),
                    // This pull logged no HTTP / backend code for "No record found".
                    logNoRecordsCodes = false,
                    save = { jsonObj ->
                        val saved = saveTBConfirmedCacheFromResponse(jsonObj.getString("data"))
                        logSyncModule("TB_CONFIRMED", "PULL", "SUCCESS", "saved" to saved.size,
                            "received" to null)
                        1
                    },
                )
            } catch (e: CancellationException) {
                throw e // a cancelled pull must stop, not report 0 / -1 records
            } catch (e: Exception) {
                -1
            }
        }
    }

    // rethrow: the changes feed must not save its token past records that were not saved, so it
    // gets every failure; the full pull keeps logging and carrying on as before.
    private suspend fun saveTBConfirmedCacheFromResponse(
        dataObj: String,
        rethrow: Boolean = false
    ): MutableList<TBConfirmedTreatmentCache> {

        val tbConfirmedList = mutableListOf<TBConfirmedTreatmentCache>()

        try {
            val requestDTO = Gson().fromJson(dataObj, TBConfirmedRequestDTO::class.java)

            // One transaction per [pullWriteChunkSize] records instead of one per record - see
            // that constant for why.
            requestDTO?.tbConfirmedList.orEmpty().chunked(pullWriteChunkSize).forEach { chunk ->
                database.withTransaction {
                    chunk.forEach { tbConfirmedDTO ->

                        try {
                            val cache = tbConfirmedDTO.toCache()
                            // Get all existing follow-ups for this ben
                            val allExisting = tbDao.getAllFollowUpsForBeneficiary(cache.benId)
                            // Find exact match by followUpDate
                            val existing = allExisting.find {
                                it.followUpDate != null &&
                                        cache.followUpDate != null &&
                                        it.followUpDate == cache.followUpDate
                            }
                            if (shouldApplyServerRecord(
                                    existing?.syncState,
                                    existing?.serverUpdatedDate,
                                    cache.serverUpdatedDate ?: 0L
                                )
                            ) {
                                val cacheToSave = if (existing != null) cache.copy(id = existing.id) else cache
                                tbDao.saveTbConfirmed(cacheToSave)
                                tbConfirmedList.add(cacheToSave)
                            } else if (existing?.syncState != SyncState.SYNCED) {
                                logSyncSkip("TB_CONFIRMED", "PULL", "LOCAL_PENDING_EDITS_PROTECTED",
                                    "benId" to cache.benId, "recordId" to cache.id)
                            }

                        } catch (e: CancellationException) {
                            // Must propagate: without this, a cancelled worker keeps looping
                            // because every later suspend call in the chunk throws and is
                            // swallowed here, so the transaction only notices at the end.
                            throw e
                        } catch (e: Exception) {
                            // The changes feed must not move its token past a record that wasn't saved.
                            if (rethrow) throw e
                            Timber.e(e, "TBConfirmed: skipping one record in this chunk")
                            logSyncSkip("TB_CONFIRMED", "PULL", "LOCAL_SAVE_FAILED",
                                "benId" to tbConfirmedDTO.benId, "errorType" to e.javaClass.simpleName)
                        }
                    }
                }
            }

        } catch (e: CancellationException) {
            throw e // a cancelled pull must stop, not report 0 / -1 records
        } catch (e: Exception) {
            if (rethrow) throw e
            Timber.e(e, "TBConfirmed: Error parsing or saving JSON")
            logSyncModule("TB_CONFIRMED", "PULL", "FAILURE", "reason" to e.javaClass.simpleName)
        }

        return tbConfirmedList
    }
}
