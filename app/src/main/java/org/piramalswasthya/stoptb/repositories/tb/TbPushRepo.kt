package org.piramalswasthya.stoptb.repositories.tb

import android.content.Context
import androidx.room.withTransaction
import org.piramalswasthya.stoptb.adapters.bencard.RecentScreeningUploads
import com.google.gson.Gson
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.piramalswasthya.stoptb.repositories.matchesPushedSnapshot
import org.piramalswasthya.stoptb.repositories.parseTbScreeningSaveReply
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.database.shared_preferences.SyncRetryStore
import org.piramalswasthya.stoptb.helpers.AmritApiCaller
import org.piramalswasthya.stoptb.helpers.SyncDailyStore
import org.piramalswasthya.stoptb.helpers.logSyncModule
import org.piramalswasthya.stoptb.helpers.syncPushOutcome
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.TBConfirmedTreatmentCache
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.GeneralOpdSaveRequest
import org.piramalswasthya.stoptb.network.TBConfirmedRequestDTO
import org.piramalswasthya.stoptb.network.TBDiagnosticsSaveRequest
import org.piramalswasthya.stoptb.network.TBScreeningSaveRequest
import org.piramalswasthya.stoptb.network.TBSuspectedRequestDTO
import okhttp3.ResponseBody
import retrofit2.Response
import timber.log.Timber

/** The "no sample yet" marker of a new order, not yet accepted by the server. */
internal fun TBDiagnosticsCache.hasNoSampleMarker(): Boolean =
    isSputumCollected == false && sputumCollectionDate == null && reasonForDenialSputum.isNullOrBlank()

/** [row] as stored after merging server data: an unsent marker keeps it queued for upload. */
internal fun mergedDiagnosticsRow(row: TBDiagnosticsCache): TBDiagnosticsCache =
    row.copy(syncState = if (row.hasNoSampleMarker()) SyncState.UNSYNCED else SyncState.SYNCED)

/**
 * [row] as stored once the server accepted it. The "no sample yet" marker goes only once: sent
 * again, it would clear a collection date entered on another tablet.
 */
internal fun acceptedDiagnosticsRow(row: TBDiagnosticsCache): TBDiagnosticsCache = row.copy(
    isSputumCollected = if (row.hasNoSampleMarker()) null else row.isSputumCollected,
    syncState = SyncState.SYNCED
)

/** The row to save once the server accepted [pushed] and the table now holds [fresh]; null: leave it. */
internal fun diagnosticsRowAfterUpload(pushed: TBDiagnosticsCache, fresh: TBDiagnosticsCache): TBDiagnosticsCache? = when {
    fresh.copy(syncState = SyncState.SYNCED) == pushed.copy(syncState = SyncState.SYNCED) -> acceptedDiagnosticsRow(fresh)
    // Changed during the upload: this order's marker is used up, the other change still has to go.
    pushed.hasNoSampleMarker() && fresh.hasNoSampleMarker() && pushed.trueNatOrderId == fresh.trueNatOrderId ->
        fresh.copy(isSputumCollected = null, syncState = SyncState.UNSYNCED)
    else -> null
}

/**
 * Pushes unsynced TB screening, General OPD, diagnostics, suspected and confirmed records,
 * moved out of TBRepo unchanged. TBRepo delegates its push entry points here.
 */
@Singleton
class TbPushRepo @Inject constructor(
    private val tbDao: TBDao,
    private val benDao: BenDao,
    private val preferenceDao: PreferenceDao,
    private val amritApiCaller: AmritApiCaller,
    private val tmcNetworkApiService: AmritApiService,
    private val database: InAppDb,
    private val syncRetryStore: SyncRetryStore,
    private val generalOpdRepo: GeneralOpdRepo,
    private val benIdLocks: BenIdLocks
) {
    private companion object {
        // Returned by the TB push sub-functions when a network error stopped the run.
        const val PUSH_NETWORK_ERROR = -1
        // Same size as the diagnostics / suspected / confirmed pushes.
        const val TB_SCREENING_CHUNK_SIZE = 20
    }

    // Serializes pushUnSyncedRecordsTBSuspected() against itself — it reads all UNSYNCED rows,
    // posts them, then marks that snapshot synced with no claim/lease step, so overlapping calls
    // (createOrder/retryPushOrder/fetchOrderResult plus the generic push sweep) can double-POST
    // the same row. Never called from inside a withBenIdLock block, so safe to hold separately.
    private val tbSuspectedPushMutex = Mutex()

    // Same issue, same fix, for pushUnSyncedRecordsTBScreening(): TBScreeningFormViewModel also
    // calls it directly after a save, in addition to the generic push sweep.
    private val tbScreeningPushMutex = Mutex()
    private val generalOpdPushMutex = Mutex()
    // PR 7.4: the diagnostics and confirmed pushes had no lock, so two overlapping sync runs could
    // POST the same rows twice. Same pattern as the screening / suspected / OPD pushes.
    private val tbDiagnosticsPushMutex = Mutex()
    private val tbConfirmedPushMutex = Mutex()

    suspend fun pushUnSyncedRecords(): Boolean {
        // Stops at the first module that hits a network error: with the hub unreachable, every
        // later module with pending rows would only wait out its own timeout before failing too.
        val modules: List<suspend () -> Int> = listOf(
            { pushUnSyncedRecordsTBScreening() },
            { pushUnSyncedRecordsGeneralOpd() },
            { pushUnSyncedRecordsTBDiagnostics() },
            { pushUnSyncedRecordsTBSuspected() },
            { pushUnSyncedRecordsTBConfirmed() },
        )
        val results = mutableListOf<Int>()
        for (pushModule in modules) {
            val result = pushModule()
            results += result
            if (result == PUSH_NETWORK_ERROR) break
        }
        Timber.d("TB push results (screening, generalOpd, diagnostics, suspected, confirmed): $results")
        if (PUSH_NETWORK_ERROR in results) {
            // Lets PushTBToAmritWorker retry with backoff instead of reporting success.
            throw IOException("TB push interrupted by a network error")
        }
        // Records the server rejected stay UNSYNCED for the next cycle.
        return true
    }

    /**
     * Marks rows the hub has already accepted, and clears their retry records. A local failure
     * in either step must not reach the chunk's
     * generic catch, which treats the chunk as rejected and re-sends each record on its own in
     * the same run. The rows stay UNSYNCED and go out again on the next cycle instead.
     */
    private suspend fun markSyncedAfterAck(markSynced: suspend () -> Int): Int = try {
        markSynced()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.e(e, "Could not mark acknowledged TB records synced; they stay UNSYNCED for the next cycle")
        0
    }

    suspend fun pushUnSyncedTBScreeningRecords(): Int {
        return pushUnSyncedRecordsTBScreening()
    }

    // PR 7: TB Screening is pushed in chunks of TB_SCREENING_CHUNK_SIZE, like diagnostics,
    // suspected and confirmed. It had gone to one record per request (0875cbe9, nurse-flow
    // endpoint), which at 2,000 pending records meant ~1,200 requests and as many sync-state
    // writes, each re-running every observed list query (1M device test: 11 records/min).
    // stoptb/nurse/tbScreening/save takes a list and saves it in one transaction with the same
    // per-beneficiary, per-day visit handling as single sends. A rejected chunk is re-queued one
    // record at a time (rejectTbChunk), so one bad record no longer holds back the rest, and a
    // record the server keeps rejecting backs off and shows on the sync dashboard
    // (SyncRetryStore). Only records actually sent are marked SYNCED, in one transaction per
    // chunk, and only if unchanged since they were read (updateSyncStatusScreening).
    internal suspend fun pushUnSyncedRecordsTBScreening(): Int = tbScreeningPushMutex.withLock {

        withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val tbsnList: List<TBScreeningCache> = tbDao.getTBScreening(SyncState.UNSYNCED)

            if (tbsnList.isEmpty()) {
                logSyncModule("TB_SCREENING", "PUSH", "NO_PENDING_DATA", "pending" to 0)
                return@withContext 1
            }

            // Worker succeeds — failed records stay UNSYNCED for next cycle
            pushTbChunks(
                module = "TB_SCREENING", logName = "TB Screening", entity = SyncRetryStore.ENTITY_TB_SCREENING,
                records = tbsnList, chunkSize = TB_SCREENING_CHUNK_SIZE, id = { it.id },
                prepare = { chunk ->
                    // Only what is sent may be marked SYNCED: a row whose beneficiary has no
                    // server benRegId yet stays UNSYNCED for the next cycle.
                    val sentRecords = mutableListOf<TBScreeningCache>()
                    val request = chunk.mapNotNull { screening ->
                        val beneficiaryRegID = benDao.getBen(screening.benId)?.benRegId?.takeIf { it > 0L }
                        if (beneficiaryRegID == null) {
                            SyncDailyStore.record("TB_SCREENING", listOf(screening.id), "PUSH", "PENDING", "SERVER_REGISTRATION_ID_NOT_AVAILABLE")
                            null
                        } else {
                            sentRecords += screening
                            TBScreeningSaveRequest.from(
                                cache = screening,
                                beneficiaryRegID = beneficiaryRegID,
                                providerServiceMapID = user.serviceMapId,
                                createdBy = user.userName
                            )
                        }
                    }
                    TbChunkRequest(sentRecords, request)
                },
                send = { tmcNetworkApiService.saveTBScreeningData(it) },
                markSynced = { sent, replyBody -> updateSyncStatusScreening(sent, replyBody) },
                // Screening recorded no extra response for a rejected or expired-login reply,
                // and counted a run as having accepted records by the rows it marked SYNCED.
                recordRejectedReply = false,
                acceptedByMarkedRows = true,
            )
        }
    }

    private suspend fun pushUnSyncedRecordsGeneralOpd(): Int {
        return generalOpdPushMutex.withLock { withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val opdList: List<GeneralOpdCache> = tbDao.getGeneralOpd(SyncState.UNSYNCED)
            if (opdList.isEmpty()) {
                logSyncModule("GENERAL_OPD", "PUSH", "NO_PENDING_DATA", "pending" to 0)
                return@withContext 1
            }

            // Keep the list-shaped endpoint, but acknowledge each OPD independently.
            val chunks = opdList.chunked(1)
            var successCount = 0
            var failCount = 0
            var sentCount = 0
            var acknowledgedCount = 0
            var markedSyncedCount = 0
            var networkFailed = false

            for (chunk in chunks) {
                val diagnosticSentIds = mutableSetOf<Int>()
                try {
                    val prepared = chunk.mapNotNull { opd ->
                        val benRegId = benDao.getBen(opd.benId)?.benRegId?.takeIf { it > 0L }
                        if (benRegId == null) {
                            SyncDailyStore.record("GENERAL_OPD", listOf(opd.id), "PUSH", "PENDING", "SERVER_REGISTRATION_ID_NOT_AVAILABLE")
                            return@mapNotNull null
                        }
                        try {
                            generalOpdRepo.prepareGeneralOpdRequest(opd.id, benRegId, user.serviceMapId, user.userName)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: IllegalArgumentException) {
                            Timber.w("General OPD id=%s remains pending: unresolved or incomplete prescription data", opd.id)
                            SyncDailyStore.record("GENERAL_OPD", listOf(opd.id), "PUSH", "PENDING", "PRESCRIPTION_INCOMPLETE_OR_UNRESOLVED")
                            null
                        }
                    }
                    failCount += chunk.size - prepared.size
                    if (prepared.isEmpty()) {
                        continue
                    }
                    diagnosticSentIds.addAll(prepared.map { it.first.id })
                    sentCount += prepared.size
                    val sentIds = prepared.map { it.first.id }
                    var responseString: String? = null
                    val result = amritApiCaller.call(
                        request = { tmcNetworkApiService.saveGeneralOpdData(prepared.map { it.second }) },
                        readBody = { response -> readTbPushBody("GENERAL_OPD", sentIds, response).also { responseString = it } },
                        refreshOnHttp401 = false,
                        retryAfterRefresh = false,
                    )
                    when (val reply = tbChunkReply(result) { JSONObject(it).getInt("statusCode") }) {
                        TbChunkReply.Accepted -> {
                            acknowledgedCount += prepared.size
                            markedSyncedCount += markSyncedAfterAck { updateSyncStatusGeneralOpd(prepared) }
                            successCount += prepared.size
                        }

                        is TbChunkReply.LoginExpired -> {
                            if (reply.refreshed) Timber.d("Token refreshed, General OPD chunk will retry next cycle")
                            SyncDailyStore.response("GENERAL_OPD", sentIds, 200, responseString)
                            failCount += prepared.size
                        }

                        is TbChunkReply.StatusRejected -> {
                            Timber.e("General OPD chunk failed with statusCode: ${reply.statusCode}")
                            SyncDailyStore.response("GENERAL_OPD", sentIds, 200, responseString)
                            failCount += prepared.size
                        }

                        is TbChunkReply.HttpRejected -> {
                            Timber.e("General OPD chunk HTTP error: ${reply.httpCode}")
                            SyncDailyStore.response("GENERAL_OPD", sentIds, reply.httpCode, null)
                            failCount += prepared.size
                        }

                        TbChunkReply.NoBody -> Unit
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: IOException) {
                    // Hub unreachable: stop this run and let the push worker retry with backoff.
                    Timber.e("General OPD push stopped by network error: $e")
                    SyncDailyStore.record("GENERAL_OPD", diagnosticSentIds, "PUSH", "FAILURE", "NETWORK_${e.javaClass.simpleName}")
                    networkFailed = true
                    break
                } catch (e: Exception) {
                    Timber.e(e, "General OPD chunk push failed: ${chunk.size} records")
                    SyncDailyStore.record("GENERAL_OPD", diagnosticSentIds, "PUSH", "FAILURE", "EXCEPTION_${e.javaClass.simpleName}")
                    failCount += chunk.size
                }
            }

            Timber.d("General OPD push complete: $successCount acknowledged, $markedSyncedCount locally synced, $failCount failed, ${opdList.size - markedSyncedCount} remaining out of ${opdList.size}")
            logSyncModule("GENERAL_OPD", "PUSH", syncPushOutcome(opdList.size, minOf(markedSyncedCount, acknowledgedCount)),
                "pending" to opdList.size, "sent" to sentCount,
                "acknowledgedBatchItems" to acknowledgedCount, "locallyMarkedSynced" to markedSyncedCount,
                "remaining" to opdList.size - markedSyncedCount)
            return@withContext if (networkFailed) PUSH_NETWORK_ERROR else 1
        } }
    }

    internal suspend fun pushUnSyncedRecordsTBDiagnostics(): Int = tbDiagnosticsPushMutex.withLock {
        withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val diagnosticsList: List<TBDiagnosticsCache> =
                tbDao.getTbDiagnostics(SyncState.UNSYNCED)
            if (diagnosticsList.isEmpty()) {
                logSyncModule("TB_DIAGNOSTICS", "PUSH", "NO_PENDING_DATA", "pending" to 0)
                return@withContext 1
            }

            pushTbChunks(
                module = "TB_DIAGNOSTICS", logName = "TB Diagnostics", entity = SyncRetryStore.ENTITY_TB_DIAGNOSTICS,
                records = diagnosticsList, chunkSize = 20, id = { it.id },
                prepare = { chunk ->
                    // See the TB Suspected push below: only what is actually sent may be
                    // marked SYNCED. A row whose beneficiary has no server benRegId yet is
                    // dropped here, and updateSyncStatusDiagnostics would otherwise find it
                    // unchanged against its snapshot and flip it to SYNCED regardless.
                    val sentRecords = mutableListOf<TBDiagnosticsCache>()
                    val request = chunk.mapNotNull { diagnostics ->
                        val benRegId = benDao.getBen(diagnostics.benId)?.benRegId?.takeIf { it > 0L }
                        if (benRegId == null) {
                            null
                        } else {
                            sentRecords += diagnostics
                            TBDiagnosticsSaveRequest.from(
                                cache = diagnostics,
                                benRegID = benRegId,
                                providerServiceMapID = user.serviceMapId,
                                createdBy = user.userName
                            )
                        }
                    }
                    TbChunkRequest(sentRecords, request)
                },
                send = { tmcNetworkApiService.saveTBDiagnosticsData(it) },
                markSynced = { sent, _ -> updateSyncStatusDiagnostics(sent) },
            )
        }
    }

    // RECORD-LEVEL ISOLATION: Same chunking pattern as TB Screening.
    // Records sent in chunks of 20 with per-chunk error isolation.
    suspend fun pushUnSyncedRecordsTBSuspected(): Int = tbSuspectedPushMutex.withLock {
        withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val tbspList: List<TBSuspectedCache> = tbDao.getTbSuspected(SyncState.UNSYNCED)

            if (tbspList.isEmpty()) {
                logSyncModule("TB_SUSPECTED", "PUSH", "NO_PENDING_DATA", "pending" to 0)
                return@withContext 1
            }

            val callTag = java.util.UUID.randomUUID().toString().take(6)
            Timber.d("SYNC_DIAG[$callTag] TB Suspected push: ${tbspList.size} unsynced records, benIds=${tbspList.map { it.benId }}")

            pushTbChunks(
                module = "TB_SUSPECTED", logName = "SYNC_DIAG[$callTag] TB Suspected", entity = SyncRetryStore.ENTITY_TB_SUSPECTED,
                records = tbspList, chunkSize = 20, id = { it.id },
                prepare = { chunk ->
                    // Only the records that actually make it into the payload may be marked
                    // SYNCED afterwards. Passing the whole `chunk` to updateSyncStatusSuspected
                    // marked the excluded ones SYNCED too, so a TB Suspected row whose
                    // BENEFICIARY had not been pulled yet - routine in camp mode - was silently
                    // dropped from the payload and then became invisible to every future push.
                    val sentRecords = mutableListOf<TBSuspectedCache>()
                    val chunkDtos = chunk.mapNotNull { suspected ->
                        val ben = benDao.getBen(suspected.benId)
                        if (ben == null) {
                            Timber.w("SYNC_DIAG[$callTag] TB Suspected push: benId=${suspected.benId} (local id=${suspected.id}, visitDate=${suspected.visitDate}) has NO matching BENEFICIARY row locally — excluded from push payload, left UNSYNCED to retry")
                            null
                        } else {
                            sentRecords += suspected
                            suspected.toDTO()
                        }
                    }
                    Timber.d("SYNC_DIAG[$callTag] TB Suspected push: chunk benIds=${chunk.map { it.benId }} -> ${chunkDtos.size}/${chunk.size} resolved for sending")
                    if (chunkDtos.isEmpty()) {
                        Timber.w("SYNC_DIAG[$callTag] TB Suspected push: entire chunk skipped (no resolvable records), benIds=${chunk.map { it.benId }}")
                    }
                    TbChunkRequest(sentRecords, TBSuspectedRequestDTO(userId = user.userId, tbSuspectedList = chunkDtos))
                },
                send = { tmcNetworkApiService.saveTBSuspectedData(it) },
                markSynced = { sent, _ -> updateSyncStatusSuspected(sent) },
                // Logs only: as before, Suspected failure logs name the chunk's beneficiaries.
                describeChunk = { chunk -> ", benIds=${chunk.map { it.benId }}" },
            )
        }
    }

    // RECORD-LEVEL ISOLATION: Same chunking pattern as TB Screening.
    // Records sent in chunks of 20 with per-chunk error isolation.
    private suspend fun pushUnSyncedRecordsTBConfirmed(): Int = tbConfirmedPushMutex.withLock {
        withContext(Dispatchers.IO) {
            val user =
                preferenceDao.getLoggedInUser()
                    ?: throw IllegalStateException("No user logged in!!")

            val tbspList: List<TBConfirmedTreatmentCache> = tbDao.getTbConfirmed(SyncState.UNSYNCED)

            if (tbspList.isEmpty()) {
                logSyncModule("TB_CONFIRMED", "PUSH", "NO_PENDING_DATA", "pending" to 0)
                return@withContext 1
            }

            pushTbChunks(
                module = "TB_CONFIRMED", logName = "TB Confirmed", entity = SyncRetryStore.ENTITY_TB_CONFIRMED,
                records = tbspList, chunkSize = 20, id = { it.id },
                prepare = { chunk ->
                    // See the TB Suspected push above: only what is actually sent may be
                    // marked SYNCED, or a record whose BENEFICIARY has not been pulled yet is
                    // dropped from the payload and then never retried.
                    val sentRecords = mutableListOf<TBConfirmedTreatmentCache>()
                    val chunkDtos = chunk.mapNotNull { confirmed ->
                        val ben = benDao.getBen(confirmed.benId)
                        if (ben == null) {
                            null
                        } else {
                            sentRecords += confirmed
                            confirmed.toDTO()
                        }
                    }
                    TbChunkRequest(sentRecords, TBConfirmedRequestDTO(userId = user.userId, tbConfirmedList = chunkDtos))
                },
                send = { tmcNetworkApiService.saveTBConfirmedData(it) },
                markSynced = { sent, _ -> updateSyncStatusConfirmed(sent) },
            )
        }
    }


    // Each of these runs after a push chunk comes back 200 and flips that chunk to SYNCED. They
    // wrote one row per commit, so a 20-row chunk produced 20 separate transactions and therefore
    // 20 Room invalidations. TB_SUSPECTED and TB_SCREENING are both referenced by the
    // BEN_BASIC_CACHE view, so each of those invalidations threw away the list screens'
    // PagingSource mid-load and re-ran every observer flow over the table. Measured on the device
    // while a push was running: 83 PagingSource generations and 93 diagnosisBenIds emissions
    // (929k boxed Longs) in 171s, with each list REFRESH taking 1.8-3.6s for a query that costs
    // 54ms - the list never settled. One transaction per chunk makes that one invalidation.
    // Each row is re-read inside that transaction and marked SYNCED only if it is unchanged since it
    // was pushed, so an edit saved while the push was in flight stays UNSYNCED and goes next push.
    // The reply's visitCode is stored on each sent row, also on one edited meanwhile, so its next
    // send updates the same hub row. visitCode alone (e.g. set by a pull) doesn't count as an edit.
    private suspend fun updateSyncStatusScreening(tbsnList: List<TBScreeningCache>, replyBody: String?): Int {
        if (tbsnList.isEmpty()) return 0
        val markedIds = mutableListOf<Int>()
        val visitCodeByBenId = screeningVisitCodesByBenId(replyBody)
        database.withTransaction {
            tbsnList.forEach { pushed ->
                val fresh = tbDao.getTbScreeningById(pushed.id) ?: return@forEach
                val visitCode = visitCodeByBenId[fresh.benId]
                if (fresh.copy(syncState = SyncState.SYNCED, visitCode = null) ==
                    pushed.copy(syncState = SyncState.SYNCED, visitCode = null)
                ) {
                    tbDao.saveTbScreening(fresh.copy(syncState = SyncState.SYNCED, visitCode = visitCode ?: fresh.visitCode))
                    markedIds.add(fresh.id)
                } else if (visitCode != null) {
                    tbDao.setTbScreeningVisitCode(fresh.id, visitCode)
                }
            }
            // Before the commit, so no card sees the screening synced without its upload time. A
            // rollback leaves the row unsynced, and the card waits for an unsent screening anyway.
            RecentScreeningUploads.record(
                tbsnList.filter { pushed -> pushed.id in markedIds }.map { pushed -> pushed.benId },
                preferenceDao,
            )
        }
        SyncDailyStore.record("TB_SCREENING", markedIds, "PUSH", "SUCCESS")
        return markedIds.size
    }

    /** visitCode per local beneficiary from a tbScreening/save reply; ambiguous entries are dropped. */
    private suspend fun screeningVisitCodesByBenId(replyBody: String?): Map<Long, Long> {
        val visitCodeByRegId = parseTbScreeningSaveReply(replyBody)
            .filter { ack -> ack.beneficiaryRegID != null && ack.visitCode != null }
            .groupBy { ack -> ack.beneficiaryRegID!! }
            .mapNotNull { (regId, acks) -> acks.map { ack -> ack.visitCode!! }.distinct().singleOrNull()?.let { visitCode -> regId to visitCode } }
            .toMap()
        if (visitCodeByRegId.isEmpty()) return emptyMap()
        return benDao.getBenIdsByRegIds(visitCodeByRegId.keys.toList())
            .groupBy { mapping -> mapping.benRegId }
            .mapNotNull { (regId, mappings) ->
                mappings.singleOrNull()?.let { mapping -> mapping.beneficiaryId to visitCodeByRegId.getValue(regId) }
            }
            .toMap()
    }

    private suspend fun updateSyncStatusGeneralOpd(opdList: List<Pair<GeneralOpdCache, GeneralOpdSaveRequest>>): Int {
        var marked = 0
        val markedIds = mutableListOf<Int>()
        database.withTransaction {
            opdList.forEach { (pushed, request) ->
                val current = tbDao.getGeneralOpdById(pushed.id)
                if (current != null && current.matchesPushedSnapshot(pushed)) {
                    val currentPayload = runCatching {
                        GeneralOpdSaveRequest.from(current, tbDao.getGeneralOpdPrescriptions(current.id),
                            request.beneficiaryRegID, request.providerServiceMapID, request.createdBy)
                    }.getOrNull()
                    if (currentPayload == request) {
                        tbDao.updateGeneralOpd(current.copy(syncState = SyncState.SYNCED))
                        marked++
                        markedIds.add(current.id)
                    } else {
                        Timber.w("General OPD id=%s acknowledged but not marked synced: current prescription payload differs or is invalid", pushed.id)
                    }
                } else {
                    Timber.w("General OPD id=%s acknowledged but not marked synced: local record changed or is missing", pushed.id)
                }
            }
        }
        SyncDailyStore.record("GENERAL_OPD", markedIds, "PUSH", "SUCCESS")
        return marked
    }

    // pushUnSyncedRecordsTBDiagnostics() snapshots UNSYNCED rows once, then pushes them over the
    // network — during that round trip something else (most notably createOrder()'s reorder-
    // clearing write) can land on the same row. Blindly writing the stale snapshot back here (as
    // this used to do) would silently discard that newer write while marking the row SYNCED,
    // hiding it from future push cycles. Re-read fresh under the row's lock and only flip
    // syncState if nothing else changed since the snapshot was pushed; otherwise leave it
    // UNSYNCED so the next sync cycle picks up and pushes the newer state instead.
    private suspend fun updateSyncStatusDiagnostics(diagnosticsList: List<TBDiagnosticsCache>): Int {
        if (diagnosticsList.isEmpty()) return 0
        val markedIds = mutableListOf<Int>()
        // Locks first, then the transaction - the one global ordering withBenIdLocks documents.
        benIdLocks.withLocks(diagnosticsList.map { it.benId }) {
            database.withTransaction {
                diagnosticsList.forEach perRecord@ { pushed ->
                    val fresh = tbDao.getTbDiagnosticsByBenId(pushed.benId) ?: return@perRecord
                    val row = diagnosticsRowAfterUpload(pushed, fresh) ?: return@perRecord
                    tbDao.saveTbDiagnostics(row)
                    if (row.syncState == SyncState.SYNCED) markedIds.add(row.id)
                }
            }
        }
        SyncDailyStore.record("TB_DIAGNOSTICS", markedIds, "PUSH", "SUCCESS")
        return markedIds.size
    }

    // Same stale-snapshot race as updateSyncStatusDiagnostics() above, for TB_SUSPECTED.
    private suspend fun updateSyncStatusSuspected(tbspList: List<TBSuspectedCache>): Int {
        if (tbspList.isEmpty()) return 0
        val markedIds = mutableListOf<Int>()
        benIdLocks.withLocks(tbspList.map { it.benId }) {
            database.withTransaction {
                tbspList.forEach perRecord@ { pushed ->
                    // By primary key: a beneficiary can have several suspected rows, and the
                    // newest one may not be the row that was pushed.
                    val fresh = tbDao.getTbSuspectedById(pushed.id) ?: return@perRecord
                    val unchanged = fresh.copy(syncState = SyncState.SYNCED) == pushed.copy(syncState = SyncState.SYNCED)
                    if (unchanged) {
                        tbDao.saveTbSuspected(fresh.copy(syncState = SyncState.SYNCED))
                        markedIds.add(fresh.id)
                    }
                }
            }
        }
        SyncDailyStore.record("TB_SUSPECTED", markedIds, "PUSH", "SUCCESS")
        return markedIds.size
    }

    // Same as updateSyncStatusScreening: one transaction per chunk, and only rows unchanged since
    // they were pushed become SYNCED.
    private suspend fun updateSyncStatusConfirmed(tbcList: List<TBConfirmedTreatmentCache>): Int {
        if (tbcList.isEmpty()) return 0
        val markedIds = mutableListOf<Int>()
        database.withTransaction {
            tbcList.forEach { pushed ->
                val fresh = tbDao.getTbConfirmedById(pushed.id) ?: return@forEach
                if (fresh.copy(syncState = SyncState.SYNCED) == pushed.copy(syncState = SyncState.SYNCED)) {
                    tbDao.saveTbConfirmed(fresh.copy(syncState = SyncState.SYNCED))
                    markedIds.add(fresh.id)
                }
            }
        }
        SyncDailyStore.record("TB_CONFIRMED", markedIds, "PUSH", "SUCCESS")
        return markedIds.size
    }

    /** One chunk ready to send: the records in the request ([sent]) and the request. */
    private class TbChunkRequest<T, P>(val sent: List<T>, val payload: P)

    /**
     * The chunked push shared by TB screening, diagnostics, suspected and confirmed. Records go
     * in chunks of [chunkSize] (see [tbUploadQueue]); [prepare] builds a chunk's request from the
     * records that can be sent (a record without a server beneficiary stays UNSYNCED). Per chunk:
     *  - body statusCode 200: the sent records are marked SYNCED ([markSynced]);
     *  - expired login (body statusCode 401/5002): the token is refreshed and the chunk goes
     *    next cycle, not retried now and not counted as rejected;
     *  - any other statusCode, an HTTP error or a local error: the chunk is rejected
     *    ([rejectTbChunk]);
     *  - a network error stops the run, and [PUSH_NETWORK_ERROR] is returned.
     * [recordRejectedReply] records the body of a rejected or expired-login reply in the sync
     * diagnostics. [acceptedByMarkedRows] counts the run as having accepted records by the rows
     * marked SYNCED rather than the rows the server acknowledged (for the retry backoff).
     * [describeChunk] adds chunk details (e.g. beneficiary IDs) to the failure logs only.
     */
    private suspend fun <T, P> pushTbChunks(
        module: String,
        logName: String,
        entity: String,
        records: List<T>,
        chunkSize: Int,
        id: (T) -> Int,
        prepare: suspend (chunk: List<T>) -> TbChunkRequest<T, P>,
        send: suspend (P) -> Response<ResponseBody>,
        markSynced: suspend (sent: List<T>, replyBody: String?) -> Int,
        recordRejectedReply: Boolean = true,
        acceptedByMarkedRows: Boolean = false,
        describeChunk: (List<T>) -> String = { "" },
    ): Int {
        val queue = tbUploadQueue(records, chunkSize, entity) { id(it).toLong() }
        val rejectedSingles = mutableListOf<T>()
        var lastError = ""
        var failCount = 0
        var sentCount = 0
        var acknowledgedCount = 0
        var markedSyncedCount = 0
        var networkFailed = false

        while (queue.isNotEmpty()) {
            val chunk = queue.removeFirst()
            val diagnosticSentIds = mutableSetOf<Int>()
            try {
                val prepared = prepare(chunk)
                if (prepared.sent.isEmpty()) {
                    failCount += chunk.size
                    continue
                }
                val sentIds = prepared.sent.map(id)
                diagnosticSentIds.addAll(sentIds)
                sentCount += prepared.sent.size
                var responseString: String? = null
                val result = amritApiCaller.call(
                    request = { send(prepared.payload) },
                    readBody = { response -> readTbPushBody(module, sentIds, response).also { responseString = it } },
                    refreshOnHttp401 = false,
                    retryAfterRefresh = false,
                )
                when (val reply = tbChunkReply(result) { JSONObject(it).getInt("statusCode") }) {
                    TbChunkReply.Accepted -> {
                        val notSent = chunk.size - prepared.sent.size
                        if (notSent > 0) {
                            failCount += notSent
                            Timber.w("$logName push: $notSent record(s) not sent (no server beneficiary yet), stay UNSYNCED")
                        }
                        acknowledgedCount += prepared.sent.size
                        markedSyncedCount += markSyncedAfterAck {
                            markSynced(prepared.sent, responseString).also { syncRetryStore.clear(entity, prepared.sent.map { id(it).toLong() }) }
                        }
                    }

                    is TbChunkReply.LoginExpired -> {
                        if (reply.refreshed) Timber.d("Token refreshed, $logName chunk will retry next cycle${describeChunk(chunk)}")
                        if (recordRejectedReply) SyncDailyStore.response(module, sentIds, 200, responseString)
                        failCount += chunk.size
                    }

                    is TbChunkReply.StatusRejected -> {
                        Timber.e("$logName chunk failed with statusCode: ${reply.statusCode}${describeChunk(chunk)}")
                        if (recordRejectedReply) SyncDailyStore.response(module, sentIds, 200, responseString)
                        lastError = "statusCode=${reply.statusCode}"
                        failCount += rejectTbChunk(chunk, queue, rejectedSingles)
                    }

                    is TbChunkReply.HttpRejected -> {
                        Timber.e("$logName chunk HTTP error: ${reply.httpCode}${describeChunk(chunk)}")
                        SyncDailyStore.response(module, sentIds, reply.httpCode, null)
                        lastError = "HTTP ${reply.httpCode}"
                        failCount += rejectTbChunk(chunk, queue, rejectedSingles)
                    }

                    TbChunkReply.NoBody -> Unit
                }
            } catch (e: CancellationException) {
                // A cancelled chain is not a server rejection: let WorkManager stop the run.
                throw e
            } catch (e: IOException) {
                // Hub unreachable: stop this run and let the push worker retry with backoff.
                Timber.e("$logName push stopped by network error: $e")
                SyncDailyStore.record(module, diagnosticSentIds, "PUSH", "FAILURE", "NETWORK_${e.javaClass.simpleName}")
                networkFailed = true
                break
            } catch (e: Exception) {
                Timber.e(e, "$logName chunk push failed: ${chunk.size} records${describeChunk(chunk)}")
                SyncDailyStore.record(module, diagnosticSentIds, "PUSH", "FAILURE", "EXCEPTION_${e.javaClass.simpleName}")
                lastError = e.message ?: e.javaClass.simpleName
                failCount += rejectTbChunk(chunk, queue, rejectedSingles)
            }
        }

        val anyAccepted = if (acceptedByMarkedRows) markedSyncedCount > 0 else acknowledgedCount > 0
        recordTbRejections(entity, rejectedSingles, anyAccepted, lastError) { id(it).toLong() }
        Timber.d("$logName push complete: $acknowledgedCount acknowledged, $markedSyncedCount locally synced, $failCount failed out of ${records.size}")
        logSyncModule(module, "PUSH", syncPushOutcome(records.size, minOf(markedSyncedCount, acknowledgedCount)),
            "pending" to records.size, "sent" to sentCount,
            "acknowledgedBatchItems" to acknowledgedCount, "locallyMarkedSynced" to markedSyncedCount,
            "remaining" to records.size - markedSyncedCount)
        return if (networkFailed) PUSH_NETWORK_ERROR else 1
    }

    /**
     * Reads and records only an HTTP 200 body, as the TB pushes did. Any other code is left
     * unread, so the push treats it as an HTTP error.
     */
    private suspend fun readTbPushBody(module: String, ids: Iterable<Any>, response: Response<ResponseBody>): String? =
        if (response.code() != 200) {
            response.body()?.close()
            null
        } else {
            SyncDailyStore.observedBody(module, ids, response)
        }

    // Upload order for a chunked TB push: records the server rejected before are
    // sent alone once their retry delay has passed (records still waiting sit
    // this cycle out); everything else goes in chunks of [size].
    private fun <T> tbUploadQueue(records: List<T>, size: Int, entity: String, id: (T) -> Long): ArrayDeque<List<T>> {
        val (retrying, fresh) = records.partition { syncRetryStore.contains(entity, id(it)) }
        val due = retrying.filterNot { syncRetryStore.isWaiting(entity, id(it)) }
        return ArrayDeque(fresh.chunked(size) + due.map { listOf(it) })
    }

    // A rejected chunk of several records is re-queued one record at a time so
    // the others aren't held back. Returns how many records failed for good in
    // this run (only a rejected single record counts).
    private fun <T> rejectTbChunk(chunk: List<T>, queue: ArrayDeque<List<T>>, rejectedSingles: MutableList<T>): Int {
        if (chunk.size > 1) {
            chunk.forEach { queue.addLast(listOf(it)) }
            return 0
        }
        rejectedSingles += chunk
        return chunk.size
    }

    // Rejected records stay UNSYNCED and are retried individually. If nothing at
    // all was accepted, it's treated as a server-side problem and they are not delayed.
    private fun <T> recordTbRejections(entity: String, rejected: List<T>, anyAccepted: Boolean, error: String, id: (T) -> Long) {
        if (anyAccepted) syncRetryStore.resetBackoff()
        rejected.forEach {
            syncRetryStore.recordFailure(entity, id(it), error.ifBlank { "Rejected by server" }, backoff = anyAccepted)
        }
    }
}
