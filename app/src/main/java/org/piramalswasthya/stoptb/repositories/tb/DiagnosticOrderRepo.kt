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
import org.piramalswasthya.stoptb.configuration.tb.TbReferralRules
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.room.dao.VitalDao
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

/** createOrder(onlyIfNoLiveOrder = true) found a live order and pushed nothing. */
internal const val LIVE_ORDER_KEPT = "LIVE_ORDER_KEPT"

private fun String?.isFinalStatus() =
    equals(OrderStatus.COMPLETED.name, ignoreCase = true) || equals(OrderStatus.CLOSED.name, ignoreCase = true)

private fun TBDiagnosticsCache.hasResultFor(testType: String): Boolean =
    if (DiagnosticOrderTypes.isXray(testType)) !chestXRayResult.isNullOrBlank() else !naatResult.isNullOrBlank()

/**
 * Create New Order: the order id stored for the test when it was tapped (null if none).
 * [keepOrderOnFailure] (CXR Assessment card only): a failed push leaves the earlier order and its
 * result as they were instead of marking it FAILED, so the card offers Create New Order again.
 */
data class Reorder(val replacingOrderId: String?, val keepOrderOnFailure: Boolean = false)

@Singleton
class DiagnosticOrderRepo @Inject constructor(
    private val tbDao: TBDao,
    private val benDao: BenDao,
    private val preferenceDao: PreferenceDao,
    private val tmcNetworkApiService: AmritApiService,
    @ApplicationContext private val context: Context,
    private val tbLocalRepo: TbLocalRepo,
    private val tbPushRepo: TbPushRepo,
    private val benIdLocks: BenIdLocks,
    private val vitalDao: VitalDao
) {
    internal val orderCreatedTimestamps = java.util.concurrent.ConcurrentHashMap<String, Long>()
    internal val ORDER_STATUS_GRACE_PERIOD_MS = 90_000L
    // Orders whose feed row was skipped inside the grace period are kept in PreferenceDao
    // (getFeedSkippedOrders). The feed token moves past that row, so DiagnosticResultPollWorker
    // asks order/result for them once the grace period ends.
    internal fun feedSkippedKey(benId: Long, type: String) = "$benId|$type"

    // Serializes order creation per beneficiary (push worker and Retry), apart from the row lock.
    private val createLocks = BenIdLocks()

    /**
     * Pushes one order. [onlyIfNoLiveOrder] (Retry): skip the push when, by the time this call
     * holds the beneficiary's create lock, the row already has a live order for [testType]
     * (another push got there first).
     */
    suspend fun createOrder(
        benId: Long,
        testType: String,
        reasonForRefusal: String? = null,
        onlyIfNoLiveOrder: Boolean = false,
        reorder: Reorder? = null
    ): NetworkResponse<String> = withContext(Dispatchers.IO) {
        createLocks.withLock(benId) {
            if (onlyIfNoLiveOrder || reorder != null) {
                val stored = tbDao.getTbDiagnosticsByBenId(benId)
                // A reorder skips only when another order went live after the tap (a second tap),
                // so a completed test can still be ordered again.
                val skip = stored != null && hasLiveOrder(stored, testType) &&
                    (reorder == null || stored.orderIdFor(testType) != reorder.replacingOrderId)
                if (skip) return@withLock NetworkResponse.Success(LIVE_ORDER_KEPT)
            }
            pushOrder(benId, testType, reasonForRefusal, keepOrderOnFailure = reorder?.keepOrderOnFailure == true)
        }
    }

    /** A failed push: marked FAILED (Retry Referral), unless [keepOrder] (see [Reorder.keepOrderOnFailure]). */
    private suspend fun saveFailedPush(
        keepOrder: Boolean,
        benId: Long,
        testType: String,
        errorMessage: String?,
        reasonForRefusal: String?
    ) {
        if (keepOrder) {
            Timber.w("CXR re-order failed for benId=$benId testType=$testType; earlier order kept: $errorMessage")
            return
        }
        saveFailedOrderStatus(benId, testType, errorMessage, reasonForRefusal)
    }

    private fun hasLiveOrder(stored: TBDiagnosticsCache, testType: String): Boolean {
        val status = stored.orderStatusFor(testType)
        return status.equals(OrderStatus.COMPLETED.name, ignoreCase = true) ||
            (stored.orderIdFor(testType).isRealOrderId() && (
                status.equals(OrderStatus.PENDING.name, ignoreCase = true) ||
                    status.equals(OrderStatus.MANUAL_ENTRY.name, ignoreCase = true) ||
                    status.equals(OrderStatus.INVALID.name, ignoreCase = true)))
    }

    private suspend fun pushOrder(
        benId: Long,
        testType: String,
        reasonForRefusal: String?,
        keepOrderOnFailure: Boolean = false
    ): NetworkResponse<String> {
            // RIF is a test on the MTB order; the server has no MDR_RIF order to create.
            if (testType.equals("MDR_RIF", ignoreCase = true)) {
                Timber.e("createOrder called for MDR_RIF benId=$benId; RIF is part of the MTB order, nothing pushed")
                return NetworkResponse.Error(context.getString(R.string.error_rif_part_of_mtb_order))
            }
            val user = preferenceDao.getLoggedInUser()
                ?: return NetworkResponse.Error(context.getString(R.string.error_no_user_logged_in))
            val ben = benDao.getBen(benId)
                ?: return NetworkResponse.Error(context.getString(R.string.error_beneficiary_not_found))
            val targetBenId = ben.beneficiaryId
            if (targetBenId <= 0) {
                return NetworkResponse.Error(context.getString(R.string.error_beneficiary_id_invalid))
            }
            // Pregnant -> TrueNat only. A push queued before pregnancy was recorded must not order X-ray.
            if (DiagnosticOrderTypes.isXray(testType) && reasonForRefusal.isNullOrBlank() &&
                TbReferralRules.isPregnant(ben, vitalDao.getVitals(benId)?.keyPopulationRiskFactors,
                    tbDao.getTbScreening(benId)?.keyPopulationRiskFactors)
            ) {
                dropUnorderedXray(benId)
                return NetworkResponse.Error(context.getString(R.string.error_xray_not_for_pregnant))
            }
            if (preferenceDao.isCampModeEnabled() && !preferenceDao.isCampHubConnected()) {
                saveFailedPush(keepOrderOnFailure, benId, testType, context.getString(R.string.error_camp_hub_not_connected), reasonForRefusal)
                return NetworkResponse.Error(context.getString(R.string.error_camp_hub_not_connected))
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
                // The changes feed can store the new order before the push reply arrives.
                val beforePush = if (DiagnosticOrderTypes.isXray(testType)) null else tbDao.getTbDiagnosticsByBenId(benId)
                val response = tmcNetworkApiService.pushDiagnosticOrder(request)
                val statusCode = response.code()
                val responseBody = response.bodyIfHttpOk()
                if (responseBody != null) {
                    if (responseBody.statusCode == 200) {
                        val data = responseBody.data
                        // externalOrderId is the id the feed, order/result and manualResult use.
                        val orderId = data.externalOrderId.asValidOrderId()
                            ?: data.providerOrderId.asValidOrderId()
                        val refused = !reasonForRefusal.isNullOrBlank()
                        // A declined referral is closed by the server: stored CLOSED and not done.
                        // Otherwise the server's status is kept: it returns an order it already
                        // holds for this visit as it is, COMPLETED included.
                        val storedStatus = when {
                            data.status.equals(OrderStatus.FAILED.name, ignoreCase = true) -> OrderStatus.FAILED.name
                            refused -> OrderStatus.CLOSED.name
                            else -> OrderResultMerger.reducedOrderStatus(data.status)
                        }

                        if (refused && storedStatus == OrderStatus.FAILED.name) {
                            // The decline didn't take: kept as a decline, with its reason, so Retry resends it.
                            saveFailedOrderStatus(
                                benId, testType,
                                data.errorMessage ?: context.getString(R.string.error_push_order_failed), reasonForRefusal
                            )
                            return NetworkResponse.Success(orderId ?: "")
                        }
                        var fetchResultAfter = false
                        var clearServerSample = false
                        val cache = benIdLocks.withLock(benId) {
                            val existing = tbDao.getTbDiagnosticsByBenId(benId)
                            val base = existing ?: TBDiagnosticsCache(benId = benId)
                            // The server gave back the order this row already holds (a retry after a
                            // push whose answer was lost): keep its results. A different order starts
                            // clean; if it is already finished its own result is fetched below.
                            val storedId = existing?.orderIdFor(testType)
                            val sameOrder = storedId != null &&
                                (storedId == orderId || storedId == data.providerOrderId.asValidOrderId())
                            val keepResults = !refused && sameOrder
                            // A stale reply must not take a finished order back to PENDING.
                            val storedForOrder = existing?.orderStatusFor(testType)
                            val statusToKeep = if (sameOrder && storedForOrder.isFinalStatus() && !storedStatus.isFinalStatus())
                                storedForOrder!! else storedStatus
                            val finishedElsewhere = storedStatus != OrderStatus.PENDING.name && storedStatus != OrderStatus.FAILED.name
                            // The same order, completed on the server, but its result isn't here yet.
                            val resultMissing = sameOrder && statusToKeep == OrderStatus.COMPLETED.name &&
                                !(existing?.hasResultFor(testType) ?: false)
                            fetchResultAfter = !refused && finishedElsewhere && (!sameOrder || resultMissing)
                            val updated = when {
                                keepResults -> keptOrderRow(base, testType, orderId, statusToKeep, data.id, data.errorMessage).let { row ->
                                    val oldId = beforePush?.orderIdFor(testType)
                                    val replacedByFeed = oldId.isRealOrderId() && oldId != orderId &&
                                        oldId != data.providerOrderId.asValidOrderId()
                                    // Sample details entered during the push belong to the new order.
                                    if (!replacedByFeed || beforePush?.sampleDetails() != base.sampleDetails()) return@let row
                                    clearServerSample = !statusToKeep.isFinalStatus()
                                    row.withoutSample(open = clearServerSample)
                                }
                                DiagnosticOrderTypes.isXray(testType) -> base.copy(
                                    xrayOrderId = orderId,
                                    xrayOrderStatus = storedStatus,
                                    xrayOrderServerId = data.id,
                                    isChestXRayDone = !refused,
                                    isReferredForDigitalChestXray = !refused,
                                    chestXRayResult = null,
                                    reasonNotConductedChestXray = null,
                                    reasonNotConductedChestXrayOther = null,
                                    // A pending result of the old order must not be replayed onto this one.
                                    xrayManualResultPendingSync = false,
                                    syncState = SyncState.UNSYNCED,
                                    errorMsgXray = data.errorMessage
                                )
                                // A fresh MTB order invalidates any RIF order/result tied to the
                                // previous MTB result (RIF only exists off an MTB-positive result).
                                else -> base.copy(
                                    trueNatOrderId = orderId,
                                    trueNatOrderStatus = storedStatus,
                                    trueNatOrderServerId = data.id,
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
                                    isTBConfirmed = isLiquidCulturePositive(base.liquidCultureResult),
                                    isConfirmed = isLiquidCulturePositive(base.liquidCultureResult),
                                    sputumSubmittedAt = base.sputumSubmittedAt ?: "TB Screening Camp",
                                    syncState = SyncState.UNSYNCED,
                                    errorMsgTrueNat = data.errorMessage
                                ).let { row ->
                                    // Another order replacing a stored one needs its own sample.
                                    if (refused || sameOrder || !storedId.isRealOrderId()) return@let row
                                    clearServerSample = !storedStatus.isFinalStatus()
                                    row.withoutSample(open = clearServerSample)
                                }
                            }
                            tbDao.saveTbDiagnostics(updated)
                            orderCreatedTimestamps["${benId}_${testType}"] = System.currentTimeMillis()
                            if (!keepResults) {
                                // A new order starts clean: a hand-entered result of the old one is
                                // no reference for "Updated by device".
                                preferenceDao.setManualEnteredResult(benId, testType, null)
                                if (!DiagnosticOrderTypes.isXray(testType)) {
                                    preferenceDao.setManualEnteredResult(benId, "MDR_RIF", null)
                                }
                            }
                            updated
                        }
                        val fetched = fetchResultAfter &&
                            // The order was already finished: bring its result in now (this also updates TB_SUSPECTED).
                            fetchOrderResult(benId, testType, pushSuspectedAfter = false) is NetworkResponse.Success
                        // Otherwise TB_SUSPECTED follows the row as stored, e.g. a cleared old result.
                        if (!fetched) syncTBSuspectedFromDiagnostics(benId, cache)
                        try {
                            tbPushRepo.pushUnSyncedRecordsTBSuspected()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.e(e, "Failed to call pushUnSyncedRecordsTBSuspected after createOrder")
                        }
                        if (clearServerSample) {
                            try {
                                // The result fetch above or the feed may have marked the row SYNCED unsent.
                                benIdLocks.withLock(benId) {
                                    tbDao.getTbDiagnosticsByBenId(benId)
                                        ?.takeIf {
                                            it.syncState == SyncState.SYNCED &&
                                                it.isSputumCollected == false && it.sputumCollectionDate == null
                                        }
                                        ?.let { tbDao.saveTbDiagnostics(it.copy(syncState = SyncState.UNSYNCED)) }
                                }
                                tbPushRepo.pushUnSyncedRecordsTBDiagnostics()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.e(e, "Failed to call pushUnSyncedRecordsTBDiagnostics after createOrder")
                            }
                        }
                        return NetworkResponse.Success(orderId ?: "")
                    } else {
                        val errorMsg = responseBody.errorMessage ?: context.getString(R.string.error_push_order_failed)
                        saveFailedPush(keepOrderOnFailure, benId, testType, errorMsg, reasonForRefusal)
                        return NetworkResponse.Error(errorMsg)
                    }
                }
                saveFailedPush(keepOrderOnFailure, benId, testType, context.getString(R.string.error_http_code, statusCode), reasonForRefusal)
                return NetworkResponse.Error(context.getString(R.string.error_http_code, statusCode))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "createOrder failed")
                saveFailedPush(keepOrderOnFailure, benId, testType, errorMessage = null, reasonForRefusal = reasonForRefusal)
                return NetworkResponse.Error(e.message ?: "Unknown error")
            }
    }

    private fun TBDiagnosticsCache.sampleDetails() = listOf(
        sputumCollectionDate, isSputumCollected, reasonForDenialSputum, reasonForDenialSputumOther, sputumSubmittedAt
    )

    /** The row without the replaced order's sample details; [open]: the new order still waits for its sample. */
    private fun TBDiagnosticsCache.withoutSample(open: Boolean) = copy(
        // false = no sample yet; it makes the server drop the old date.
        isSputumCollected = if (open) false else null,
        sputumCollectionDate = null,
        reasonForDenialSputum = null,
        reasonForDenialSputumOther = null,
        sputumSubmittedAt = "TB Screening Camp"
    )

    /** Clears an X-ray referral that never became an order (no real order id). */
    private suspend fun dropUnorderedXray(benId: Long) {
        val cache = benIdLocks.withLock(benId) {
            val stored = tbDao.getTbDiagnosticsByBenId(benId) ?: return@withLock null
            if (stored.xrayOrderId.isRealOrderId()) return@withLock null
            stored.copy(
                isReferredForDigitalChestXray = false,
                xrayOrderStatus = null,
                errorMsgXray = null,
                syncState = SyncState.UNSYNCED
            ).also { row -> tbDao.saveTbDiagnostics(row) }
        }
        cache?.let { row -> syncTBSuspectedFromDiagnostics(benId, row) }
    }

    /** [base] with the server's order id/status set for [testType] and its results left as they are. */
    private fun keptOrderRow(
        base: TBDiagnosticsCache,
        testType: String,
        orderId: String?,
        status: String,
        serverRowId: Long?,
        errorMessage: String?
    ): TBDiagnosticsCache = if (DiagnosticOrderTypes.isXray(testType)) {
        base.copy(
            xrayOrderId = orderId ?: base.xrayOrderId,
            xrayOrderStatus = status,
            xrayOrderServerId = serverRowId ?: base.xrayOrderServerId,
            isReferredForDigitalChestXray = true,
            errorMsgXray = errorMessage,
            syncState = SyncState.UNSYNCED
        )
    } else {
        base.copy(
            trueNatOrderId = orderId ?: base.trueNatOrderId,
            trueNatOrderStatus = status,
            trueNatOrderServerId = serverRowId ?: base.trueNatOrderServerId,
            isReferredForSputum = true,
            errorMsgTrueNat = errorMessage,
            syncState = SyncState.UNSYNCED
        )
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
                // Read again under the lock: a result saved since the caller's snapshot must win.
                val current = tbDao.getTbDiagnosticsByBenId(benId) ?: diag
                val updated = suspectedFromDiagnostics(tbDao.getTbSuspected(benId), benId, current, reasonForRefusalMDRRIF)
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
    // A decline whose push failed is kept as declined, with its reason, so Retry sends the decline
    // again instead of ordering the test for a patient who refused.
    private suspend fun saveFailedOrderStatus(
        benId: Long,
        testType: String,
        errorMessage: String? = null,
        reasonForRefusal: String? = null
    ) {
        try {
            val refusal = OrderResultMerger.splitOtherReason(reasonForRefusal)
            val cache = benIdLocks.withLock(benId) {
                val existing = tbDao.getTbDiagnosticsByBenId(benId)
                val base = existing ?: TBDiagnosticsCache(benId = benId)
                val cache = when {
                    DiagnosticOrderTypes.isXray(testType) -> base.copy(
                        xrayOrderStatus = OrderStatus.FAILED.name,
                        errorMsgXray = errorMessage ?: base.errorMsgXray,
                        syncState = SyncState.UNSYNCED
                    ).let { row ->
                        if (refusal == null) row else row.copy(
                            isReferredForDigitalChestXray = false,
                            isChestXRayDone = false,
                            reasonForDenialChestXray = refusal.first,
                            reasonForDenialChestXrayOther = refusal.second
                        )
                    }
                    DiagnosticOrderTypes.isRif(testType) -> base.copy(
                        rifOrderStatus = OrderStatus.FAILED.name,
                        errorMsgRif = errorMessage ?: base.errorMsgRif,
                        syncState = SyncState.UNSYNCED
                    )
                    else -> base.copy(
                        trueNatOrderStatus = OrderStatus.FAILED.name,
                        errorMsgTrueNat = errorMessage ?: base.errorMsgTrueNat,
                        syncState = SyncState.UNSYNCED
                    ).let { row ->
                        if (refusal == null) row else row.copy(
                            isReferredForSputum = false,
                            isNaatConducted = false,
                            reasonForDenialSputum = refusal.first,
                            reasonForDenialSputumOther = refusal.second
                        )
                    }
                }
                tbDao.saveTbDiagnostics(cache)
                cache
            }
            syncTBSuspectedFromDiagnostics(benId, cache)
        } catch (e: CancellationException) {
            throw e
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
        val merged = OrderResultMerger.mergeOrderResult(existing, benId, orderType, responseData, status)
        val synced = merged.copy(syncState = SyncState.SYNCED)
        // Skip the write when nothing changed: every TB_DIAGNOSTICS write re-runs every live
        // query on the table (list badges, dashboard).
        if (synced != existing) tbDao.saveTbDiagnostics(synced)
        synced
        }

        syncTBSuspectedFromDiagnostics(benId, syncedCache)
        if (pushSuspectedAfter) {
            try {
                tbPushRepo.pushUnSyncedRecordsTBSuspected()
            } catch (e: CancellationException) {
                throw e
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
