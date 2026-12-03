package org.piramalswasthya.stoptb.repositories.tb

import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.model.ChestXrayResult
import org.piramalswasthya.stoptb.model.MtbResult
import org.piramalswasthya.stoptb.model.OrderResultData
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.PerTestResults
import org.piramalswasthya.stoptb.model.RifResult
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.repositories.asValidOrderId

/**
 * Merges one server order (changes feed, order/result or the order/manualResult response) into
 * the stored TB_DIAGNOSTICS row. Pure: no database, network or clock.
 *
 * Conflict policy: the server's order status and result always win over a stored or manually
 * entered value, except:
 *  - a manual result still pending sync keeps its result fields until its replay is answered
 *    (order id and status are still taken from the server);
 *  - a completed X-ray with an AI-Invalid result leaves the row untouched (the server raises the
 *    repeat order itself);
 *  - a TrueNat run error ("Error-2") is not stored as an MTB or RIF result;
 *  - an older server's flat response (no `results` list) for an order not yet COMPLETED/CLOSED
 *    keeps the stored result, and a flat response keeps the stored TB-confirmed flags;
 *  - a positive liquid culture keeps the beneficiary TB confirmed whatever the MTB result;
 *  - an error message is taken from the server only for a FAILED order;
 *  - a legacy MDR_RIF order is applied only while the current TrueNat order is MTB Positive and
 *    carries no RIF test of its own.
 * A response for an order that was replaced while it was in flight is dropped by the caller
 * (DiagnosticOrderRepo.applyOrderResult), not here.
 */
object OrderResultMerger {

    // Collapses the backend's real `order/result`
    // status vocabulary (confirmed: PENDING, IN_PROGRESS, COMPLETED, FAILED, CLOSED,
    // MANUAL_ENTRY — no other values are ever sent) onto our own storage vocabulary. IN_PROGRESS
    // has no distinct UI treatment from PENDING, so it collapses into PENDING here (the `else`
    // branch) rather than needing its own OrderStatus constant.
    internal fun reducedOrderStatus(rawStatus: String?): String {
        val status = rawStatus?.takeIf { it.isNotBlank() } ?: return OrderStatus.PENDING.name
        return when {
            status.equals(OrderStatus.COMPLETED.name, ignoreCase = true) -> OrderStatus.COMPLETED.name
            status.equals(OrderStatus.FAILED.name, ignoreCase = true) -> OrderStatus.FAILED.name
            status.equals(OrderStatus.CLOSED.name, ignoreCase = true) -> OrderStatus.CLOSED.name
            // The order table also holds these terminal states (the status-bucket endpoint already
            // reports them as closed); they must not show as still pending.
            status.equals("CANCELLED", ignoreCase = true) ||
                    status.equals("EXPIRED", ignoreCase = true) ||
                    status.equals("REFUSED", ignoreCase = true) -> OrderStatus.CLOSED.name
            status.equals(OrderStatus.MANUAL_ENTRY.name, ignoreCase = true) -> OrderStatus.MANUAL_ENTRY.name
            // An invalid MTB / RIF machine run; the machine retests the same order.
            status.equals(OrderStatus.INVALID.name, ignoreCase = true) -> OrderStatus.INVALID.name
            else -> OrderStatus.PENDING.name // PENDING, IN_PROGRESS, or anything unrecognized
        }
    }

    /**
     * The diagnostics row after applying one order (from the changes feed, order/result or the
     * order/manualResult response) to [existing] (null = no row yet). Pure: no database or network.
     *
     * The server's result always wins: when it sent the `results` list, every result field of the
     * test is rewritten and a missing entry clears the stored value (so a vendor TB Negative hides
     * RIF again). Exception: a manual result still pending sync keeps its fields until the replay.
     *
     * [triggerTrueNat] asks the caller to push the X-ray -> TrueNat referral once the row is saved.
     * Never when [hubCreatesOrders]: a camp hub creates that order itself from the X-ray result.
     */
    internal fun mergeOrderResult(
        existing: TBDiagnosticsCache?,
        benId: Long,
        orderType: String,
        responseData: OrderResultData,
        status: String,
        truenatIntegrated: Boolean,
        hubCreatesOrders: Boolean = false,
        serverRowId: Long? = null
    ): MergedOrderResult {
        val base = existing ?: TBDiagnosticsCache(benId = benId)
        val fetchedOrderId = responseData.externalOrderId.asValidOrderId()
        val perTest = responseData.perTest(fallbackType = orderType)
        return when {
            orderType.equals("XRAY_CHEST", ignoreCase = true) ->
                mergeXrayOrder(base, fetchedOrderId, responseData, perTest, status, truenatIntegrated, hubCreatesOrders, serverRowId)
            orderType.equals("MDR_RIF", ignoreCase = true) ->
                MergedOrderResult(mergeLegacyRifOrder(base, fetchedOrderId, responseData, perTest, status), false)
            else -> MergedOrderResult(mergeTrueNatOrder(base, fetchedOrderId, responseData, perTest, status, serverRowId), false)
        }
    }

    private fun mergeXrayOrder(
        base: TBDiagnosticsCache,
        fetchedOrderId: String?,
        data: OrderResultData,
        perTest: PerTestResults,
        status: String,
        truenatIntegrated: Boolean,
        hubCreatesOrders: Boolean,
        serverRowId: Long?
    ): MergedOrderResult {
        val mappedStatus = reducedOrderStatus(status)
        val isCompleted = mappedStatus == OrderStatus.COMPLETED.name
        val summary = perTest.xray?.resultSummary?.takeIf { it.isNotBlank() }
        val standardized = ChestXrayResult.fromResultText(summary)
        // Automated AI-Invalid: the server raises the repeat order itself; keep the row as it is
        // until that order arrives.
        if (isCompleted && standardized == ChestXrayResult.AI_INVALID) return MergedOrderResult(base, false)

        val closeReason = splitOtherReason(data.reasonToCloseXray)
        // A different order (e.g. a retest the server raised) carries none of the old one's reason.
        val newOrder = fetchedOrderId != null && fetchedOrderId != base.xrayOrderId
        var merged = base.copy(
            xrayOrderId = fetchedOrderId ?: base.xrayOrderId,
            xrayOrderServerId = serverRowIdAfter(serverRowId, fetchedOrderId, newOrder, base.xrayOrderServerId),
            reasonNotConductedChestXray = if (newOrder) null else base.reasonNotConductedChestXray,
            reasonNotConductedChestXrayOther = if (newOrder) null else base.reasonNotConductedChestXrayOther,
            xrayOrderStatus = mappedStatus,
            isReferredForDigitalChestXray = true,
            errorMsgXray = if (mappedStatus == OrderStatus.FAILED.name) data.errorMessage ?: base.errorMsgXray else base.errorMsgXray,
            syncState = SyncState.UNSYNCED
        )
        if (base.xrayManualResultPendingSync != true) {
            merged = when {
                summary != null -> merged.copy(
                    isChestXRayDone = true,
                    chestXRayResult = standardized?.displayValue ?: summary,
                    reasonNotConductedChestXray = null,
                    reasonNotConductedChestXrayOther = null
                )
                closeReason != null -> merged.copy(
                    isChestXRayDone = false,
                    chestXRayResult = null,
                    reasonNotConductedChestXray = closeReason.first,
                    reasonNotConductedChestXrayOther = closeReason.second
                )
                // The server holds no X-ray result: one that was stored before is gone.
                perTest.hasResultsList || newOrder -> merged.copy(chestXRayResult = null, isChestXRayDone = if (isCompleted && !newOrder) base.isChestXRayDone else null)
                else -> merged
            }
        }
        val hasTrueNat = !base.trueNatOrderId.isNullOrBlank() ||
                base.trueNatOrderStatus.equals(OrderStatus.COMPLETED.name, ignoreCase = true) ||
                base.trueNatOrderStatus.equals(OrderStatus.PENDING.name, ignoreCase = true) ||
                base.trueNatOrderStatus.equals(OrderStatus.MANUAL_ENTRY.name, ignoreCase = true) ||
                base.trueNatOrderStatus.equals(OrderStatus.CLOSED.name, ignoreCase = true)
        val triggerTrueNat = isCompleted && standardized?.triggersTrueNatReferral == true &&
                !hasTrueNat && truenatIntegrated && !hubCreatesOrders
        return MergedOrderResult(merged, triggerTrueNat)
    }

    /**
     * The TrueNat order: MTB result plus, on the same order, the RIF result. The RIF fields
     * (rifOrderId / rifOrderStatus / trueNatRifResult) are derived from this one order:
     *  - a MDR_RIF result entry -> its result, status COMPLETED
     *  - closed with reasonToCloseMDRRIF -> CLOSED with the reason
     *  - MTB Positive and no RIF result yet -> the order's own status (waiting for RIF)
     *  - otherwise no RIF at all.
     */
    private fun mergeTrueNatOrder(
        base: TBDiagnosticsCache,
        fetchedOrderId: String?,
        data: OrderResultData,
        perTest: PerTestResults,
        status: String,
        serverRowId: Long?
    ): TBDiagnosticsCache {
        val mappedStatus = reducedOrderStatus(status)
        val orderId = fetchedOrderId ?: base.trueNatOrderId
        // A different order (e.g. a retest the server raised) carries none of the old one's reasons.
        val newOrder = fetchedOrderId != null && fetchedOrderId != base.trueNatOrderId
        var merged = base.copy(
            trueNatOrderId = orderId,
            trueNatOrderServerId = serverRowIdAfter(serverRowId, fetchedOrderId, newOrder, base.trueNatOrderServerId),
            trueNatOrderStatus = mappedStatus,
            isReferredForSputum = true,
            reasonNotConductedNaat = if (newOrder) null else base.reasonNotConductedNaat,
            reasonNotConductedNaatOther = if (newOrder) null else base.reasonNotConductedNaatOther,
            reasonNotConductedRif = if (newOrder) null else base.reasonNotConductedRif,
            reasonNotConductedRifOther = if (newOrder) null else base.reasonNotConductedRifOther,
            errorMsgTrueNat = if (mappedStatus == OrderStatus.FAILED.name) data.errorMessage ?: base.errorMsgTrueNat else base.errorMsgTrueNat,
            syncState = SyncState.UNSYNCED
        )
        // A manual MTB or RIF result still on its way to the server keeps every result field as
        // the user entered it; the replay's response brings the server's answer.
        if (base.trueNatManualResultPendingSync == true || base.rifManualResultPendingSync == true) return merged

        val legacyFlat = !perTest.hasResultsList
        // An invalid run ("Error-2") is not a result: the machine retests the same order (INVALID).
        // Kept out of naatResult / trueNatRifResult so the card offers Enter Result instead.
        val mtbSummary = perTest.mtb?.resultSummary?.takeIf { it.isNotBlank() && !isMachineRunError(it) }
        val mtbResult = MtbResult.fromResultText(mtbSummary)
        // Older server, order not finished yet: the flat summary is not a result; keep what is stored.
        if (legacyFlat && mappedStatus != OrderStatus.COMPLETED.name && mappedStatus != OrderStatus.CLOSED.name) return merged

        val mtbClose = splitOtherReason(data.reasonToCloseMTB)
        val rifClose = splitOtherReason(data.reasonToCloseMDRRIF)
        val naatResult = mtbResult?.displayValue ?: mtbSummary
        merged = merged.copy(
            naatResult = naatResult,
            isNaatConducted = when {
                naatResult != null -> true
                mtbClose != null -> false
                else -> base.isNaatConducted
            },
            reasonNotConductedNaat = mtbClose?.first ?: if (naatResult != null) null else merged.reasonNotConductedNaat,
            reasonNotConductedNaatOther = mtbClose?.second ?: if (naatResult != null) null else merged.reasonNotConductedNaatOther,
            // The results list is the server's whole answer: with no MTB result in it, an earlier MTB
            // Positive no longer confirms TB (only a positive liquid culture does). A flat response keeps it.
            isTBConfirmed = when {
                mtbResult != null -> mtbResult == MtbResult.TB_POSITIVE || isLiquidCulturePositive(base.liquidCultureResult)
                perTest.hasResultsList -> isLiquidCulturePositive(base.liquidCultureResult)
                else -> base.isTBConfirmed
            },
            isConfirmed = when {
                mtbResult != null -> mtbResult == MtbResult.TB_POSITIVE || isLiquidCulturePositive(base.liquidCultureResult)
                perTest.hasResultsList -> isLiquidCulturePositive(base.liquidCultureResult)
                else -> base.isConfirmed
            }
        )

        // On an older server the RIF result arrives on its own MDR_RIF order (mergeLegacyRifOrder).
        if (legacyFlat) return merged

        val rifSummary = perTest.rif?.resultSummary?.takeIf { it.isNotBlank() && !isMachineRunError(it) }
        val rifResult = RifResult.fromResultText(rifSummary)
        val mtbPositive = mtbResult == MtbResult.TB_POSITIVE
        // The RIF row's own status: a hand-entered RIF "Invalid/Error" is CLOSED (and closes the
        // order) on the server, not COMPLETED. Absent or unknown -> COMPLETED, as a result is in.
        val rifRowStatus = perTest.rif?.providerStatus?.let { reducedOrderStatus(it) }
            ?.takeIf { it == OrderStatus.CLOSED.name || it == OrderStatus.FAILED.name }
            ?: OrderStatus.COMPLETED.name
        return when {
            rifSummary != null -> merged.copy(
                rifOrderId = orderId,
                rifOrderStatus = rifRowStatus,
                trueNatRifResult = rifResult?.displayValue ?: rifSummary,
                isDrTbConfirmed = rifResult == RifResult.DR_TB,
                reasonNotConductedRif = null,
                reasonNotConductedRifOther = null
            )
            rifClose != null -> merged.copy(
                rifOrderId = orderId,
                rifOrderStatus = OrderStatus.CLOSED.name,
                trueNatRifResult = null,
                isDrTbConfirmed = false,
                reasonNotConductedRif = rifClose.first,
                reasonNotConductedRifOther = rifClose.second
            )
            mtbPositive -> merged.copy(
                rifOrderId = orderId,
                rifOrderStatus = mappedStatus,
                trueNatRifResult = null,
                isDrTbConfirmed = false,
                reasonNotConductedRif = null,
                reasonNotConductedRifOther = null
            )
            else -> merged.copy(
                rifOrderId = null,
                rifOrderStatus = null,
                trueNatRifResult = null,
                isDrTbConfirmed = false,
                reasonNotConductedRif = null,
                reasonNotConductedRifOther = null,
                errorMsgRif = null
            )
        }
    }

    /**
     * An MDR_RIF order from an older server (RIF as a separate order). Applied onto the RIF fields
     * only while the current TrueNat order is MTB Positive with no RIF result of its own, so an old
     * order never overrides a newer MTB order's RIF.
     */
    private fun mergeLegacyRifOrder(
        base: TBDiagnosticsCache,
        fetchedOrderId: String?,
        data: OrderResultData,
        perTest: PerTestResults,
        status: String
    ): TBDiagnosticsCache {
        if (base.rifManualResultPendingSync == true) return base
        val mtbPositive = MtbResult.fromResultText(base.naatResult) == MtbResult.TB_POSITIVE
        // rifOrderId == trueNatOrderId: the current MTB order carries its own RIF test (set by
        // mergeTrueNatOrder), whether or not that RIF result is in yet. An old MDR_RIF order in
        // the same feed batch must not fill the new order's waiting RIF with its old result.
        val currentOrderCarriesRif = base.rifOrderId != null && base.rifOrderId == base.trueNatOrderId
        if (!mtbPositive || currentOrderCarriesRif) return base
        val mappedStatus = reducedOrderStatus(status)
        val summary = perTest.rif?.resultSummary?.takeIf { it.isNotBlank() }
        val rifResult = RifResult.fromResultText(summary)
        return base.copy(
            rifOrderId = fetchedOrderId ?: base.rifOrderId,
            rifOrderStatus = mappedStatus,
            trueNatRifResult = if (mappedStatus == OrderStatus.COMPLETED.name) rifResult?.displayValue ?: summary else base.trueNatRifResult,
            isDrTbConfirmed = if (rifResult != null) rifResult == RifResult.DR_TB else base.isDrTbConfirmed,
            errorMsgRif = if (mappedStatus == OrderStatus.FAILED.name) data.errorMessage ?: base.errorMsgRif else base.errorMsgRif,
            syncState = SyncState.UNSYNCED
        )
    }

    /**
     * Whether a feed row with server row id [serverRowId] is for an order older than the one
     * stored for [orderType]. The feed is ordered by change, not by order, so a late change to an
     * old order can arrive after its replacement. False when either id is unknown.
     */
    internal fun isOlderThanStoredOrder(existing: TBDiagnosticsCache?, orderType: String, serverRowId: Long?): Boolean {
        if (existing == null || serverRowId == null || DiagnosticOrderTypes.isRif(orderType)) return false
        val storedRowId = if (DiagnosticOrderTypes.isXray(orderType)) existing.xrayOrderServerId else existing.trueNatOrderServerId
        return storedRowId != null && serverRowId < storedRowId
    }

    /** Whether the feed row is for a newer order than the one stored. False when either id is unknown. */
    internal fun isNewerThanStoredOrder(existing: TBDiagnosticsCache?, orderType: String, serverRowId: Long?): Boolean {
        if (existing == null || serverRowId == null || DiagnosticOrderTypes.isRif(orderType)) return false
        val storedRowId = if (DiagnosticOrderTypes.isXray(orderType)) existing.xrayOrderServerId else existing.trueNatOrderServerId
        return storedRowId != null && serverRowId > storedRowId
    }

    // A response without a row id (order/result, manualResult) keeps the stored one for the same
    // order and forgets it for a different order. A row id without an order id isn't stored.
    private fun serverRowIdAfter(serverRowId: Long?, fetchedOrderId: String?, newOrder: Boolean, stored: Long?): Long? =
        serverRowId?.takeIf { fetchedOrderId != null } ?: if (newOrder) null else stored

    /** The vendor's code for an invalid TrueNat run (MTB or RIF); the machine retests the order. */
    internal fun isMachineRunError(summary: String): Boolean = summary.trim().equals("Error-2", ignoreCase = true)

    /** "Other: text" (how the form sends a free-text reason) -> ("Other", "text"); else (reason, null). */
    internal fun splitOtherReason(reason: String?): Pair<String, String?>? {
        val value = reason?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (value.startsWith("Other:", ignoreCase = true)) {
            "Other" to value.substringAfter(':').trim().ifEmpty { null }
        } else value to null
    }

    internal data class MergedOrderResult(val cache: TBDiagnosticsCache, val triggerTrueNat: Boolean)
}
