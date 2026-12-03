package org.piramalswasthya.stoptb.repositories.tb

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.SimpleDateFormat
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.OrderResultData
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.DiagnosticOrderPushRequest
import org.piramalswasthya.stoptb.network.PatientRequest
import org.piramalswasthya.stoptb.repositories.asValidOrderId
import org.piramalswasthya.stoptb.work.WorkerUtils
import timber.log.Timber

/**
 * Diagnostic orders (X-ray, TrueNat, RIF): the I/O around them - creating orders, recording a
 * failed push, fetching and applying results, and keeping TB_SUSPECTED in step. The merge rules
 * are pure, in [OrderResultMerger] and [suspectedFromDiagnostics].
 */
@Singleton
class DiagnosticOrderRepo @Inject constructor(
    private val tbDao: TBDao,
    private val benDao: BenDao,
    private val preferenceDao: PreferenceDao,
    private val tmcNetworkApiService: AmritApiService,
    @ApplicationContext private val context: Context,
    private val tbLocalRepo: TbLocalRepo,
    private val tbPushRepo: TbPushRepo,
    private val deviceIntegrationRepo: DeviceIntegrationRepo,
    private val benIdLocks: BenIdLocks
) {
    internal val orderCreatedTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val ORDER_STATUS_GRACE_PERIOD_MS = 90_000L
    // Orders whose feed row was skipped inside the grace period are kept in PreferenceDao
    // (getFeedSkippedOrders). The feed token moves past that row, so DiagnosticResultPollWorker
    // asks order/result for them once the grace period ends.
    internal fun feedSkippedKey(benId: Long, type: String) = "$benId|$type"

    suspend fun createOrder(
        benId: Long,
        testType: String,
        reasonForRefusal: String? = null
    ): NetworkResponse<String> {
        return withContext(Dispatchers.IO) {
            // RIF is a test on the MTB order; the server has no MDR_RIF order to create.
            if (testType.equals("MDR_RIF", ignoreCase = true)) {
                Timber.e("createOrder called for MDR_RIF benId=$benId; RIF is part of the MTB order, nothing pushed")
                return@withContext NetworkResponse.Error(context.getString(R.string.error_rif_part_of_mtb_order))
            }
            val user = preferenceDao.getLoggedInUser()
                ?: return@withContext NetworkResponse.Error(context.getString(R.string.error_no_user_logged_in))
            val ben = benDao.getBen(benId)
                ?: return@withContext NetworkResponse.Error(context.getString(R.string.error_beneficiary_not_found))
            val targetBenId = ben.beneficiaryId
            if (targetBenId <= 0) {
                return@withContext NetworkResponse.Error(context.getString(R.string.error_beneficiary_id_invalid))
            }
            if (preferenceDao.isCampModeEnabled() && !preferenceDao.isCampHubConnected()) {
                saveFailedOrderStatus(benId, testType, context.getString(R.string.error_camp_hub_not_connected))
                return@withContext NetworkResponse.Error(context.getString(R.string.error_camp_hub_not_connected))
            }
            try {
                val dobString = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(java.util.Date(ben.dob))
                val sexMapped = when {
                    ben.gender?.name.equals("MALE", ignoreCase = true) -> "Male"
                    ben.gender?.name.equals("FEMALE", ignoreCase = true) -> "Female"
                    else -> "Other"
                }
                val patientReq = PatientRequest(
                    firstName = ben.firstName ?: "",
                    lastName = ben.lastName ?: "",
                    dateOfBirth = dobString,
                    sex = sexMapped
                )
                val apiOrderType = DiagnosticOrderTypes.apiOrderType(testType)
                val request = DiagnosticOrderPushRequest(
                    benRegID = ben.beneficiaryId,
                    providerServiceMapID = user.serviceMapId,
                    orderType = apiOrderType,
                    orderEvent = "STOP_TB_REFERRAL",
                    reasonToCloseXray = reasonForRefusal?.takeIf { apiOrderType == "XRAY_CHEST" },
                    reasonToCloseMTB = reasonForRefusal?.takeIf { apiOrderType == DiagnosticOrderTypes.API_MTB },
                    patient = patientReq
                )
                val response = tmcNetworkApiService.pushDiagnosticOrder(request)
                val statusCode = response.code()
                val responseBody = response.bodyIfHttpOk()
                if (responseBody != null) {
                    val responseData = responseBody.data
                    if (responseBody.statusCode == 200) {
                        val orderId = responseData.providerOrderId.asValidOrderId()
                            ?: responseData.externalOrderId.asValidOrderId()
                        val status = responseData.status
                        // A declined referral is pushed with its reason and the server closes
                        // the order: it is stored CLOSED and not done, not as a pending test
                        // (the form save takes these fields from this row).
                        val refused = !reasonForRefusal.isNullOrBlank()
                        val storedStatus = when {
                            status.equals(OrderStatus.FAILED.name, ignoreCase = true) -> OrderStatus.FAILED.name
                            refused || status.equals(OrderStatus.CLOSED.name, ignoreCase = true) -> OrderStatus.CLOSED.name
                            else -> OrderStatus.PENDING.name
                        }

                        val cache = benIdLocks.withLock(benId) {
                        val existing = tbDao.getTbDiagnosticsByBenId(benId)
                        val cache = (existing ?: TBDiagnosticsCache(benId = benId)).let {
                            if (testType.equals("XRAY_CHEST", ignoreCase = true)) {
                                it.copy(
                                    xrayOrderId = orderId,
                                    xrayOrderStatus = storedStatus,
                                    isChestXRayDone = !refused,
                                    isReferredForDigitalChestXray = !refused,
                                    chestXRayResult = null,
                                    reasonNotConductedChestXray = null,
                                    reasonNotConductedChestXrayOther = null,
                                    // A pending result of the old order must not be replayed onto this one.
                                    xrayManualResultPendingSync = false,
                                    syncState = SyncState.UNSYNCED,
                                    errorMsgXray = responseBody.data.errorMessage
                                )
                            } else {
                                // A fresh MTB order invalidates any RIF order/result tied to
                                // the previous MTB result (RIF only ever exists off the back
                                // of an MTB-positive result) — reset it here too.
                                it.copy(
                                    trueNatOrderId = orderId,
                                    trueNatOrderStatus = storedStatus,
                                    naatResult = null,
                                    trueNatRifResult = null,
                                    isReferredForSputum = !refused,
                                    isNaatConducted = !refused,
                                    reasonNotConductedNaat = null,
                                    reasonNotConductedNaatOther = null,
                                    rifOrderId = null,
                                    rifOrderStatus = null,
                                    // The previous order's "RIF not conducted" would otherwise
                                    // show on the new order and keep its RIF entry shut.
                                    reasonNotConductedRif = null,
                                    reasonNotConductedRifOther = null,
                                    // A pending result of the old order must not be replayed onto this one.
                                    trueNatManualResultPendingSync = false,
                                    rifManualResultPendingSync = false,
                                    isDrTbConfirmed = null,
                                    // A new order is a new test: not TB confirmed until its
                                    // MTB result arrives, unless liquid culture is positive.
                                    isTBConfirmed = isLiquidCulturePositive(it.liquidCultureResult),
                                    isConfirmed = isLiquidCulturePositive(it.liquidCultureResult),
                                    sputumSubmittedAt = it.sputumSubmittedAt ?: "TB Screening Camp",
                                    syncState = SyncState.UNSYNCED,
                                    errorMsgTrueNat = responseBody.data.errorMessage
                                )
                            }
                        }
                        tbDao.saveTbDiagnostics(cache)
                        orderCreatedTimestamps["${benId}_${testType}"] = System.currentTimeMillis()
                        // A new order starts clean: a hand-entered result of the old one is
                        // no reference for "Updated by device".
                        preferenceDao.setManualEnteredResult(benId, testType, null)
                        if (!testType.equals("XRAY_CHEST", ignoreCase = true)) {
                            preferenceDao.setManualEnteredResult(benId, "MDR_RIF", null)
                        }
                        cache
                        }
                        syncTBSuspectedFromDiagnostics(benId, cache)
                        try {
                            tbPushRepo.pushUnSyncedRecordsTBSuspected()
                        } catch (e: Exception) {
                            Timber.e(e, "Failed to call pushUnSyncedRecordsTBSuspected after createOrder")
                        }
                        return@withContext NetworkResponse.Success(orderId ?: "")
                    } else {
                        val errorMsg = responseBody.errorMessage ?: context.getString(R.string.error_push_order_failed)
                        saveFailedOrderStatus(benId, testType, errorMsg)
                        return@withContext NetworkResponse.Error(errorMsg)
                    }
                }
                saveFailedOrderStatus(benId, testType, context.getString(R.string.error_http_code, statusCode))
                NetworkResponse.Error(context.getString(R.string.error_http_code, statusCode))
            } catch (e: Exception) {
                Timber.e(e, "createOrder failed")
                saveFailedOrderStatus(benId, testType)
                NetworkResponse.Error(e.message ?: "Unknown error")
            }
        }
    }

    // Ensures a TB_SUSPECTED row exists/stays current for this beneficiary whenever a diagnostic
    // order is created, manually completed, or retried — mirroring only the fields that already
    // exist on TBSuspectedCache (no schema change). Fields with no equivalent here (order
    // ids/statuses, RIF result, denial reasons) simply aren't written; the row still gets
    // created/touched so the beneficiary shows up in the backend's tb_suspected table.
    suspend fun syncTBSuspectedFromDiagnostics(
        benId: Long,
        diag: TBDiagnosticsCache,
        reasonForRefusalMDRRIF: String? = null // no local field carries this; caller passes it explicitly
    ) {
        try {
            val confirmed = benIdLocks.withLock(benId) {
                val updated = suspectedFromDiagnostics(tbDao.getTbSuspected(benId), benId, diag, reasonForRefusalMDRRIF)
                updated != null && tbLocalRepo.saveTBSuspectedLocked(updated)
            }
            // As saveTBSuspected does: a confirmed case marks its household's members as
            // contacts of a known TB patient, once the beneficiary's lock is released.
            if (confirmed) tbLocalRepo.applyKnownTbContactRiskFactorsForBen(benId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "syncTBSuspectedFromDiagnostics failed for benId=$benId")
        }
    }

    // Pass errorMessage only for confirmed server/HTTP failures; keep it null for ambiguous failures.
    private suspend fun saveFailedOrderStatus(benId: Long, testType: String, errorMessage: String? = null) {
        try {
            val cache = benIdLocks.withLock(benId) {
            val existing = tbDao.getTbDiagnosticsByBenId(benId)
            val cache = (existing ?: TBDiagnosticsCache(benId = benId)).let {
                when {
                    testType.equals("XRAY_CHEST", ignoreCase = true) -> it.copy(
                        xrayOrderStatus = "FAILED",
                        errorMsgXray = errorMessage ?: it.errorMsgXray,
                        syncState = SyncState.UNSYNCED
                    )
                    testType.equals("MDR_RIF", ignoreCase = true) -> it.copy(
                        rifOrderStatus = "FAILED",
                        errorMsgRif = errorMessage ?: it.errorMsgRif,
                        syncState = SyncState.UNSYNCED
                    )
                    else -> it.copy(
                        trueNatOrderStatus = "FAILED",
                        errorMsgTrueNat = errorMessage ?: it.errorMsgTrueNat,
                        syncState = SyncState.UNSYNCED
                    )
                }
            }
            tbDao.saveTbDiagnostics(cache)
            cache
            }
            syncTBSuspectedFromDiagnostics(benId, cache)
        } catch (e: Exception) {
            Timber.e(e, "saveFailedOrderStatus failed")
        }
    }

    /**
     * Applies one order's result to TB_DIAGNOSTICS (through [OrderResultMerger.mergeOrderResult]), syncs TB Suspected
     * from it and returns the server status. Used by [fetchOrderResult].
     */
    internal suspend fun applyOrderResult(
        ben: BenRegCache,
        orderType: String,
        responseData: OrderResultData,
        orderIdAtStart: String?,
        pushSuspectedAfter: Boolean
    ): String {
        val benId = ben.beneficiaryId
        val rawStatus = responseData.status
        val status = if (rawStatus.isNullOrBlank()) "IN_PROGRESS" else rawStatus

        // Re-reads the row inside the per-benId lock right before writing, so a concurrent write
        // for another test type on the same beneficiary is not overwritten by a stale snapshot.
        val syncedCache = benIdLocks.withLock(benId) {
        val existing = tbDao.getTbDiagnosticsByBenId(benId)
        val currentOrderId = existing?.orderIdFor(orderType)
        if (orderIdAtStart != null && currentOrderId != orderIdAtStart) {
            // A newer order for this test type (e.g. an auto-reorder on
            // Invalid/Error) was created while this call's network round trip
            // was in flight. This response — including its fresh-looking
            // status/order id — describes the now-superseded order; committing
            // it here (and force-marking SYNCED below) would clobber whatever
            // that newer order's own write already committed. Skip; the next
            // poll cycle will fetch against the current order instead.
            return@withLock existing ?: TBDiagnosticsCache(benId = benId)
        }
        val merged = OrderResultMerger.mergeOrderResult(existing, benId, orderType, responseData, status, deviceIntegrationRepo.isTruenatIntegrated(), deviceIntegrationRepo.hubCreatesOrders())
        // Enqueued before the row is saved: WorkManager keeps the work across a restart, so the
        // referral survives the process dying right after the completed X-ray is stored.
        if (merged.triggerTrueNat) {
            WorkerUtils.triggerDiagnosticOrderPushWorkers(context, benId, listOf("SPUTUM_TRUENAT"))
        }
        val synced = merged.cache.copy(syncState = SyncState.SYNCED)
        // Skip the write when nothing changed: every TB_DIAGNOSTICS write re-runs every live
        // query on the table (list badges, dashboard).
        if (synced != existing) tbDao.saveTbDiagnostics(synced)
        synced
        }

        try {
            syncTBSuspectedFromDiagnostics(benId, syncedCache)
        } catch (e: Exception) {
            Timber.e(e, "Failed to sync diagnostic results into tb_suspected table")
        }
        if (pushSuspectedAfter) {
            try {
                tbPushRepo.pushUnSyncedRecordsTBSuspected()
            } catch (e: Exception) {
                Timber.e(e, "Failed to call pushUnSyncedRecordsTBSuspected after fetchOrderResult")
            }
        }
        return status
    }

    /**
     * @param pushSuspectedAfter when true (the default, and what every single-beneficiary caller
     *   wants) this pushes the unsynced TB Suspected rows once the result has been stored.
     *   Batch callers pass false and push once after the whole batch instead: that push reads
     *   every UNSYNCED row and POSTs them, so doing it per beneficiary turned one sweep into
     *   hundreds of identical `tb/suspected/saveAll` calls - 125 of them against 552 result
     *   fetches in one measured capture - each writing back to TB_SUSPECTED and so invalidating
     *   every list the open screen is collecting.
     */
    suspend fun fetchOrderResult(
        benId: Long,
        orderType: String,
        pushSuspectedAfter: Boolean = true
    ): NetworkResponse<String> {
        return withContext(Dispatchers.IO) {
            val ben = benDao.getBen(benId)
                ?: return@withContext NetworkResponse.Error(context.getString(R.string.error_beneficiary_not_found))
            val targetBenId = ben.beneficiaryId
            if (targetBenId <= 0) {
                return@withContext NetworkResponse.Error(context.getString(R.string.error_beneficiary_id_invalid))
            }
            // Captured before the network round trip below — this call is triggered by an
            // independent poll worker, decoupled from any concurrent reorder (e.g. createOrder()
            // on Invalid/Error). If a newer order gets created for this test type while this
            // call's own GET is in flight, the fresh order id/status this response carries would
            // still look plausible on their own, but this response is for a now-superseded order —
            // see the check before the final commit below.
            val orderIdAtStart = tbDao.getTbDiagnosticsByBenId(benId)?.orderIdFor(orderType)
            try {
                val apiOrderType = DiagnosticOrderTypes.apiOrderType(orderType)
                val response = tmcNetworkApiService.fetchOrderResult(benId = ben.beneficiaryId, orderType = apiOrderType)
                val statusCode = response.code()
                val responseBody = response.bodyIfHttpOk()
                if (responseBody != null) {
                    if (responseBody.statusCode == 200) {
                        val status = applyOrderResult(ben, orderType, responseBody.data, orderIdAtStart, pushSuspectedAfter)
                        return@withContext NetworkResponse.Success(status)
                    } else {
                        val errorMsg = responseBody.errorMessage ?: context.getString(R.string.error_fetch_result_failed)
                        return@withContext NetworkResponse.Error(errorMsg)
                    }
                }
                NetworkResponse.Error(context.getString(R.string.error_http_code, statusCode))
            } catch (e: CancellationException) {
                // Leaving the X-ray/TrueNat list cancels every poll this sweep still has queued.
                // Catching that as a plain failure logged one full stack trace per cancelled call
                // - 2,664 of them in one measured back-press - and swallowed the cancellation
                // instead of letting it propagate, which is what structured concurrency needs.
                throw e
            } catch (e: Exception) {
                Timber.e(e, "fetchOrderResult failed")
                NetworkResponse.Error(e.message ?: "Unknown error")
            }
        }
    }
}
