package org.piramalswasthya.stoptb.adapters.bencard

import androidx.annotation.StringRes
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.helpers.DiagnosticResultLabels
import org.piramalswasthya.stoptb.model.CxrRetest
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.MtbResult
import org.piramalswasthya.stoptb.model.OrderAction
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields
import org.piramalswasthya.stoptb.repositories.tb.isRealOrderId

internal fun String?.isMissingOrderId(): Boolean = !isRealOrderId()

// How long the camp hub may still be creating a screening's referral orders: it creates them as
// soon as the screening reaches it and re-checks every 2 minutes.
internal const val HUB_ORDER_CREATION_WINDOW_MS = 5 * 60_000L

/**
 * The camp hub creates the referral orders, so a PENDING with no order id is a local placeholder
 * (written by older app versions, or after a push whose failure was never recorded), not an order
 * the hub holds: the card treats it as "no order yet". A Retry from there cannot duplicate an
 * order, the hub returns any order it already has.
 */
internal fun String?.withoutHubPlaceholder(orderId: String?): String? =
    if (equals("PENDING", ignoreCase = true) && orderId.isMissingOrderId()) null else this

/**
 * Milliseconds left in which the camp hub is still expected to create a referral order for the
 * latest screening, or 0 when the tablet should offer Retry Referral instead. The window starts at
 * the screening, or at the hub's reconnect when the screening was saved during the outage, is
 * still not uploaded, or was uploaded after the reconnect: the hub can only create the order once
 * the screening reaches it. Never
 * longer than [HUB_ORDER_CREATION_WINDOW_MS], so Retry Referral always comes back. Outside camp mode
 * no hub creates the order, so there is nothing to wait for.
 */
internal fun hubOrderWindowRemaining(
    tbDiag: TbDiagnosticsCardFields?,
    prefs: OrderCardPrefs,
    nowMs: Long = System.currentTimeMillis(),
    screeningUploadedAt: Long? = null,
): Long {
    if (!prefs.campModeEnabled) return 0L
    val screenedAt = tbDiag?.latestScreeningAt ?: return 0L
    val reconnectedAt = prefs.hubReconnectedAt
    val savedDuringOutage = prefs.hubDisconnectedAt in 1L..screenedAt
    val uploadedAfterReconnect = screeningUploadedAt != null && screeningUploadedAt >= reconnectedAt
    val waitedForHub = (savedDuringOutage || tbDiag.screeningNotUploaded == true || uploadedAfterReconnect) &&
        reconnectedAt > screenedAt
    val windowStart = if (waitedForHub) reconnectedAt else screenedAt
    // A time ahead of this tablet's clock (another tablet's clock, or a corrected one) would hold
    // the wait until the clock catches up: offer Retry instead.
    if (windowStart > nowMs) return 0L
    return (windowStart + HUB_ORDER_CREATION_WINDOW_MS - nowMs).coerceIn(0L, HUB_ORDER_CREATION_WINDOW_MS)
}

/** Inputs of the order block of one card. */
data class OrderCardInput(
    val source: Int,
    val diagnostics: TbDiagnosticsCardFields?,
    /** False until the row decorations have arrived; a null [diagnostics] then means "not loaded yet". */
    val diagnosticsLoaded: Boolean,
    val prefs: OrderCardPrefs,
    val canActOnReferral: Boolean,
    val retryInFlight: Boolean,
    val showOrderIds: Boolean,
    /** CXR Assessment card ([CxrRetest.CXR_LIST_SOURCE]) only: the order its request asks for. */
    val cxrOrderType: DiagnosticOrderType? = null,
    /** When this tablet uploaded the screening, if it did so recently (see [RecentScreeningUploads]). */
    val screeningUploadedAt: Long? = null,
    val nowMs: Long = System.currentTimeMillis(),
)

/** Computes what the diagnostic order block of a card shows. No Android views or Context. */
object OrderButtonResolver {

    const val SOURCE_XRAY = 6
    const val SOURCE_TRUENAT = 7
    const val SOURCE_LIQUID_CULTURE = 8

    private const val DIMMED = 0.5f

    /** The fields of one order type (X-ray or TrueNat/MTB) the order block reads. */
    private class OrderSlot(
        val type: DiagnosticOrderType,
        val rawStatus: String?,
        val orderId: String?,
        val referred: Boolean?,
        val errorMsg: String?,
        val manualResultPendingSync: Boolean,
        val declineReason: String,
        val notConductedReason: String,
        @StringRes val reorderLabel: Int,
        /** Shown once the order is completed. */
        val completedButton: OrderButtonSpec,
        /** TrueNat: once MTB has a result the MTB part collapses to the result strip. */
        val hasCollapsedResult: Boolean,
        /** TrueNat: a FAILED order with MTB Detected failed in its RIF test; the RIF block handles it. */
        val failureBelongsToRif: Boolean,
        /** TrueNat: closed after a result, so it did not expire. */
        val closedAfterResult: Boolean,
        /** X-ray sets the Not Conducted icon at the end; TrueNat leaves the button's gravity as is. */
        val notConductedIconEnd: Boolean,
        val orderIdLabel: String,
    )

    fun resolve(input: OrderCardInput): OrderCardState {
        val slot = slotFor(input.source, input.diagnostics) ?: return resolveOther(input)
        val prefs = input.prefs
        val tbDiag = input.diagnostics
        val status = slot.rawStatus.withoutHubPlaceholder(slot.orderId)
        val hubOrderWait = hubOrderWindowRemaining(tbDiag, prefs, input.nowMs, input.screeningUploadedAt)
        val isMissingId = status.isNullOrBlank() && slot.orderId.isMissingOrderId()

        var errorMessage: String? = null
        var refreshDelay: Long? = null
        var secondary: OrderButtonSpec? = null

        // Primary button, before role/in-flight adjustments.
        val base: OrderButtonSpec = when {
            // The decoration map starts empty, so on every return to this list a null row means
            // "not loaded yet", not "no order". Falling through to Retry Referral would flicker,
            // and offer a second order for a referral that succeeded.
            tbDiag == null && !input.diagnosticsLoaded ->
                button(R.string.order_status_checking, android.R.color.darker_gray, OrderAction.NONE, slot.type)
            // The decline itself failed to reach the server: Retry sends the decline again.
            slot.referred == false && status.isStatus(OrderStatus.FAILED) && !slot.failureBelongsToRif -> {
                errorMessage = slot.errorMsg
                button(R.string.order_status_retry_referral, android.R.color.holo_red_dark, OrderAction.RETRY_PUSH, slot.type)
            }
            slot.referred == false ->
                button(R.string.order_card_test_refused, android.R.color.darker_gray, OrderAction.NONE, slot.type)
            status.isStatus(OrderStatus.FAILED) && !slot.failureBelongsToRif -> {
                errorMessage = slot.errorMsg
                button(R.string.order_status_retry_referral, android.R.color.holo_red_dark, OrderAction.RETRY_PUSH, slot.type)
            }
            status.isStatus(OrderStatus.COMPLETED) ||
                    (slot.hasCollapsedResult && !status.isStatus(OrderStatus.CLOSED)) -> slot.completedButton
            status.isStatus(OrderStatus.CLOSED) ->
                button(slot.reorderLabel, android.R.color.holo_blue_dark, OrderAction.REORDER, slot.type)
            // A backend-reported status means the order exists, so only a missing status and id
            // count as "no order". The camp hub creates it from the screening; give it time.
            isMissingId && hubOrderWait > 0 -> {
                refreshDelay = hubOrderWait
                button(R.string.order_status_being_created, android.R.color.darker_gray, OrderAction.NONE, slot.type)
            }
            isMissingId -> {
                errorMessage = slot.errorMsg
                button(R.string.order_status_retry_referral, android.R.color.holo_red_dark, OrderAction.RETRY_PUSH, slot.type)
            }
            // PENDING / MANUAL_ENTRY / INVALID (or a status with no local id yet).
            else -> {
                secondary = OrderButtonSpec(
                    labelRes = R.string.order_status_not_conducted,
                    tintRes = android.R.color.holo_orange_dark,
                    action = OrderAction.NOT_CONDUCTED,
                    orderType = slot.type,
                    enabled = input.canActOnReferral,
                    alpha = if (input.canActOnReferral) 1.0f else DIMMED,
                    iconRes = R.drawable.ic_block,
                    iconGravityEnd = slot.notConductedIconEnd,
                )
                button(R.string.order_status_enter_result, android.R.color.holo_red_dark, OrderAction.COMPLETE, slot.type)
            }
        }

        return OrderCardState(
            primary = finishPrimary(base, input),
            managesSecondary = true,
            secondary = secondary,
            statusText = statusText(slot),
            errorMessage = errorMessage,
            orderIdText = orderIdText(input, slot),
            hubRefreshDelayMs = refreshDelay,
            mainPill = mainPill(slot, status, tbDiag, prefs),
            mtbStrip = mtbStrip(slot, tbDiag, prefs),
            rif = rifBlock(slot, tbDiag, input),
            // Retry Referral for a missing or failed order while the screening is still on the tablet.
            showScreeningNotUploaded = base.action == OrderAction.RETRY_PUSH && slot.referred != false &&
                    tbDiag?.screeningNotUploaded == true,
        )
    }

    /** Liquid culture (and any other list showing the result button). */
    private fun resolveOther(input: OrderCardInput): OrderCardState {
        if (input.source == CxrRetest.CXR_LIST_SOURCE) return resolveCxrNewOrder(input)
        val base = if (input.source == SOURCE_LIQUID_CULTURE) {
            // View-only once submitted: results take 40-45 days and are not re-edited from here.
            if (input.diagnostics == null && !input.diagnosticsLoaded) {
                // Not loaded yet: offering Enter Result could reopen a submitted result.
                button(R.string.order_status_checking, android.R.color.darker_gray, OrderAction.NONE, DiagnosticOrderType.LIQUID_CULTURE)
            } else if (!input.diagnostics?.liquidCultureResult.isNullOrBlank()) {
                button(R.string.order_card_view_result, android.R.color.holo_green_dark, OrderAction.VIEW_LC, DiagnosticOrderType.LIQUID_CULTURE)
            } else {
                button(R.string.order_card_enter_result, android.R.color.holo_red_dark, OrderAction.ENTER_LC, DiagnosticOrderType.LIQUID_CULTURE)
            }
        } else {
            button(R.string.order_card_result, android.R.color.holo_green_dark, OrderAction.VIEW, null)
        }
        return OrderCardState(primary = finishPrimary(base, input), managesSecondary = false)
    }

    /**
     * CXR Assessment card before its new order is under way (STOP-891): the same Create New Order
     * as the X-ray / TrueNat lists, for the card's order type. Once the order is under way the
     * caller resolves the card as the X-ray (6) / TrueNat (7) list ([CxrRetest.orderCardSource]).
     */
    private fun resolveCxrNewOrder(input: OrderCardInput): OrderCardState {
        val type = input.cxrOrderType
        val base = if (type == null) {
            // A request the app can't order (unknown order type): no button.
            button(null, android.R.color.darker_gray, OrderAction.NONE, null).copy(visible = false)
        } else if (input.diagnostics == null && !input.diagnosticsLoaded) {
            // Not loaded yet: an order may already be under way, so Create New Order would mislead.
            button(R.string.order_status_checking, android.R.color.darker_gray, OrderAction.NONE, type)
        } else {
            button(R.string.order_status_create_new_order, android.R.color.holo_blue_dark, OrderAction.REORDER, type)
        }
        // managesSecondary with no secondary: a recycled X-ray / TrueNat card's Not Conducted is hidden.
        return OrderCardState(primary = finishPrimary(base, input), managesSecondary = true)
    }

    private fun slotFor(source: Int, tbDiag: TbDiagnosticsCardFields?): OrderSlot? = when (source) {
        SOURCE_XRAY -> OrderSlot(
            type = DiagnosticOrderType.XRAY_CHEST,
            rawStatus = tbDiag?.xrayOrderStatus,
            orderId = tbDiag?.xrayOrderId,
            referred = tbDiag?.isReferredForDigitalChestXray,
            errorMsg = tbDiag?.errorMsgXray,
            manualResultPendingSync = tbDiag?.xrayManualResultPendingSync == true,
            declineReason = formatDenialReason(tbDiag?.reasonForDenialChestXray, tbDiag?.reasonForDenialChestXrayOther),
            notConductedReason = formatDenialReason(tbDiag?.reasonNotConductedChestXray, tbDiag?.reasonNotConductedChestXrayOther),
            reorderLabel = R.string.order_card_create_new_xray_order,
            completedButton = button(R.string.order_card_view_result, android.R.color.holo_green_dark, OrderAction.VIEW, DiagnosticOrderType.XRAY_CHEST),
            hasCollapsedResult = false,
            failureBelongsToRif = false,
            // The server can close an X-ray order that has a result: don't call it "not entered".
            closedAfterResult = !tbDiag?.chestXRayResult.isNullOrBlank(),
            notConductedIconEnd = true,
            orderIdLabel = "X-Ray Order ID",
        )
        SOURCE_TRUENAT -> OrderSlot(
            type = DiagnosticOrderType.SPUTUM_TRUENAT,
            rawStatus = tbDiag?.trueNatOrderStatus,
            orderId = tbDiag?.trueNatOrderId,
            referred = tbDiag?.isReferredForSputum,
            errorMsg = tbDiag?.errorMsgTrueNat,
            manualResultPendingSync = tbDiag?.trueNatManualResultPendingSync == true,
            declineReason = formatDenialReason(tbDiag?.reasonForDenialSputum, tbDiag?.reasonForDenialSputumOther),
            notConductedReason = formatDenialReason(tbDiag?.reasonNotConductedNaat, tbDiag?.reasonNotConductedNaatOther),
            reorderLabel = R.string.order_status_create_new_order,
            // MTB collapses to the result strip; any RIF action is in the RIF block.
            completedButton = button(null, android.R.color.holo_green_dark, OrderAction.NONE, DiagnosticOrderType.SPUTUM_TRUENAT)
                .copy(visible = false),
            hasCollapsedResult = !tbDiag?.naatResult.isNullOrBlank(),
            failureBelongsToRif = isMtbPositive(tbDiag),
            closedAfterResult = !tbDiag?.naatResult.isNullOrBlank(),
            notConductedIconEnd = false,
            orderIdLabel = "MTB Order ID",
        )
        else -> null
    }

    /** Role, NONE and in-flight retry adjustments shared by every list. */
    private fun finishPrimary(base: OrderButtonSpec, input: OrderCardInput): OrderButtonSpec {
        // Entering a liquid culture result is an action, so it needs canActOnReferral too.
        val isViewAction = base.action == OrderAction.VIEW || base.action == OrderAction.VIEW_LC
        val enabled = base.action != OrderAction.NONE && (input.canActOnReferral || isViewAction)
        val retrying = input.retryInFlight &&
                (base.action == OrderAction.RETRY_PUSH || base.action == OrderAction.REORDER)
        return if (retrying) {
            base.copy(enabled = false, alpha = 1.0f, iconRes = null, showSpinner = true)
        } else {
            base.copy(
                enabled = enabled,
                alpha = if (enabled) 1.0f else DIMMED,
                iconRes = if (base.action == OrderAction.COMPLETE) R.drawable.ic_pencil else null,
            )
        }
    }

    private fun statusText(slot: OrderSlot): UiText? = when {
        slot.referred == false -> if (slot.declineReason.isNotBlank()) {
            UiText(R.string.order_card_referral_declined_reason, listOf(slot.declineReason))
        } else {
            UiText(R.string.order_card_referral_declined)
        }
        // FAILED shows the error message, COMPLETED the result; PENDING / MANUAL_ENTRY the pill.
        slot.rawStatus.isStatus(OrderStatus.CLOSED) -> when {
            slot.declineReason.isNotBlank() -> UiText(R.string.order_card_closed_declined, listOf(slot.declineReason))
            slot.notConductedReason.isNotBlank() ->
                UiText(R.string.order_card_closed_not_conducted, listOf(slot.notConductedReason))
            // Closed after a result: the MTB strip and the RIF block say why.
            slot.closedAfterResult -> UiText(R.string.order_card_closed)
            else -> UiText(R.string.order_card_closed_expired)
        }
        else -> null
    }

    private fun orderIdText(input: OrderCardInput, slot: OrderSlot): String? {
        if (!input.showOrderIds) return null
        val tbDiag = input.diagnostics
        val orderId = slot.orderId?.takeIf { id -> id.isRealOrderId() }
        val hasOrderBeenPlaced = slot.referred == true || !slot.rawStatus.isNullOrBlank()
        val mainLine = when {
            orderId != null -> "${slot.orderIdLabel} : $orderId"
            hasOrderBeenPlaced -> "${slot.orderIdLabel} : Pending"
            else -> null
        }
        val isTrueNat = slot.type == DiagnosticOrderType.SPUTUM_TRUENAT
        val rifOrderId = if (isTrueNat) tbDiag?.rifOrderId?.takeIf { id -> id.isRealOrderId() } else null
        val rifLine = when {
            rifOrderId != null -> "RIF Order ID : $rifOrderId"
            isTrueNat && !tbDiag?.rifOrderStatus.isNullOrBlank() -> "RIF Order ID : Pending"
            else -> null
        }
        return listOfNotNull(mainLine, rifLine).joinToString("\n")
    }

    private fun mainPill(
        slot: OrderSlot,
        status: String?,
        tbDiag: TbDiagnosticsCardFields?,
        prefs: OrderCardPrefs,
    ): PillState? {
        if (slot.type == DiagnosticOrderType.SPUTUM_TRUENAT) {
            return if (mtbStrip(slot, tbDiag, prefs) != null) null
            else pill(status, slot.orderId, slot.manualResultPendingSync, prefs)
        }
        // A vendor X-ray result replaced the one entered by hand.
        val replacedByDevice = status.isStatus(OrderStatus.COMPLETED) && !slot.manualResultPendingSync &&
                DiagnosticResultLabels.replacedByDevice(slot.type.wireValue, prefs.manualXrayResult, tbDiag?.chestXRayResult)
        if (replacedByDevice) {
            return PillState.Shown(
                iconRes = R.drawable.ic_health_person,
                tintRes = android.R.color.holo_blue_dark,
                spinning = false,
                text = UiText(
                    R.string.order_status_xray_updated_by_device,
                    listOf(DiagnosticResultLabels.xrayRes(tbDiag?.chestXRayResult)?.let { UiText(it) } ?: tbDiag?.chestXRayResult)
                ),
                textColorRes = android.R.color.holo_blue_dark,
                caption = PillCaption.NONE,
            )
        }
        return pill(status, slot.orderId, slot.manualResultPendingSync, prefs)
    }

    /** The MTB result shows as soon as it is known, even while the order waits for RIF. */
    private fun mtbStrip(slot: OrderSlot, tbDiag: TbDiagnosticsCardFields?, prefs: OrderCardPrefs): ResultStrip? {
        if (slot.type != DiagnosticOrderType.SPUTUM_TRUENAT) return null
        if (tbDiag?.naatResult.isNullOrBlank() || slot.manualResultPendingSync) return null
        return ResultStrip(
            storedResult = tbDiag?.naatResult,
            replacedByDevice = DiagnosticResultLabels.replacedByDevice(
                DiagnosticOrderType.SPUTUM_TRUENAT.wireValue, prefs.manualTrueNatResult, tbDiag?.naatResult
            ),
        )
    }

    private fun isMtbPositive(tbDiag: TbDiagnosticsCardFields?): Boolean =
        MtbResult.fromResultText(tbDiag?.naatResult) == MtbResult.TB_POSITIVE

    /**
     * RIF has no order of its own, so no Retry Referral / Create New Order here; a new MTB order
     * brings a new RIF. Shown only while MTB is Detected: a later result that replaces it hides it.
     */
    private fun rifBlock(slot: OrderSlot, tbDiag: TbDiagnosticsCardFields?, input: OrderCardInput): RifBlockState? {
        if (slot.type != DiagnosticOrderType.SPUTUM_TRUENAT || !isMtbPositive(tbDiag)) return null
        val prefs = input.prefs
        val orderStatus = tbDiag?.trueNatOrderStatus
        val rifReason = formatDenialReason(tbDiag?.reasonNotConductedRif, tbDiag?.reasonNotConductedRifOther)
        fun rifPill(pillStatus: String?, pendingSync: Boolean) =
            pill(pillStatus, tbDiag?.trueNatOrderId, pendingSync, prefs, waitingText = R.string.order_status_waiting_rif)
        val enterRif = OrderButtonSpec(
            labelRes = R.string.order_status_enter_rif_result,
            tintRes = android.R.color.holo_red_dark,
            action = OrderAction.COMPLETE_RIF,
            orderType = DiagnosticOrderType.MDR_RIF,
            enabled = input.canActOnReferral,
            alpha = if (input.canActOnReferral) 1.0f else DIMMED,
            iconRes = R.drawable.ic_pencil,
        )
        return when {
            tbDiag?.rifManualResultPendingSync == true -> RifBlockState(pill = rifPill(orderStatus, pendingSync = true))
            !tbDiag?.trueNatRifResult.isNullOrBlank() -> RifBlockState(
                resultStrip = ResultStrip(
                    storedResult = tbDiag?.trueNatRifResult,
                    replacedByDevice = DiagnosticResultLabels.replacedByDevice(
                        DiagnosticOrderType.MDR_RIF.wireValue, prefs.manualRifResult, tbDiag?.trueNatRifResult
                    ),
                )
            )
            rifReason.isNotBlank() || tbDiag?.rifOrderStatus.isStatus(OrderStatus.CLOSED) -> RifBlockState(
                statusText = if (rifReason.isNotBlank()) {
                    UiText(R.string.order_status_rif_not_conducted, listOf(rifReason))
                } else {
                    UiText(R.string.order_status_rif_closed)
                }
            )
            // MTB Detected was saved here but has not reached the server; RIF follows once it has.
            tbDiag?.trueNatManualResultPendingSync == true -> RifBlockState(pill = rifPill(orderStatus, pendingSync = true))
            // The vendor completed the order with MTB Detected and no RIF yet; no manual RIF on it.
            orderStatus.isStatus(OrderStatus.COMPLETED) ->
                RifBlockState(pill = rifPill(OrderStatus.PENDING.name, pendingSync = false))
            // RIF test FAILED: the server takes a hand-entered RIF (but no reasonToCloseRif).
            orderStatus.isStatus(OrderStatus.FAILED) -> RifBlockState(
                failure = RifFailure(tbDiag?.errorMsgTrueNat?.takeIf { message -> message.isNotBlank() }),
                primary = enterRif,
            )
            // PENDING (vendor running RIF), MANUAL_ENTRY (no vendor) or INVALID (machine retests):
            // RIF can be entered or closed by hand.
            orderStatus.isStatus(OrderStatus.PENDING) || orderStatus.isStatus(OrderStatus.MANUAL_ENTRY) ||
                    orderStatus.isStatus(OrderStatus.INVALID) -> RifBlockState(
                pill = rifPill(orderStatus, pendingSync = false),
                primary = enterRif,
                secondary = enterRif.copy(
                    labelRes = R.string.order_status_rif_not_conducted_button,
                    tintRes = android.R.color.holo_orange_dark,
                    action = OrderAction.NOT_CONDUCTED,
                    iconRes = R.drawable.ic_block,
                ),
            )
            else -> RifBlockState()
        }
    }

    /** Status pill and its captions for one order. */
    internal fun pill(
        status: String?,
        orderId: String?,
        isPendingManualResultSync: Boolean,
        prefs: OrderCardPrefs,
        @StringRes waitingText: Int = R.string.order_status_fetching_from_device,
    ): PillState = when {
        isPendingManualResultSync -> PillState.Shown(
            R.drawable.ic_cloud_off_bottom_sheet, android.R.color.darker_gray, spinning = false,
            UiText(R.string.order_status_saved_locally_syncing), android.R.color.darker_gray, PillCaption.NONE
        )
        status.isStatus(OrderStatus.PENDING) && orderId.isMissingOrderId() -> PillState.Shown(
            R.drawable.ic_exclamation_circle, R.color.md_theme_light_error, spinning = false,
            UiText(R.string.order_status_order_not_created), R.color.md_theme_light_error, PillCaption.NONE
        )
        status.isStatus(OrderStatus.PENDING) && prefs.hubDisconnected -> PillState.Shown(
            R.drawable.ic_block, android.R.color.darker_gray, spinning = false,
            UiText(R.string.order_status_hub_disconnected), android.R.color.darker_gray, PillCaption.HUB_DISCONNECTED
        )
        status.isStatus(OrderStatus.PENDING) -> PillState.Shown(
            R.drawable.ic_health_person, android.R.color.holo_orange_dark, spinning = true,
            UiText(waitingText), android.R.color.holo_orange_dark,
            caption = when {
                // Results arrive only through the changes feed: no per-order check time to show.
                prefs.changesFeedActive -> PillCaption.FEED_AUTO_UPDATE
                prefs.lastCheckedAt > 0L -> PillCaption.LAST_CHECKED
                else -> PillCaption.NONE
            }
        )
        // Invalid run ("Error-2"): the machine retests the same order; a manual result is still allowed.
        status.isStatus(OrderStatus.INVALID) -> PillState.Shown(
            R.drawable.ic_exclamation_circle, android.R.color.holo_orange_dark, spinning = false,
            UiText(R.string.order_status_invalid_retest), android.R.color.holo_orange_dark, PillCaption.NONE
        )
        status.isStatus(OrderStatus.MANUAL_ENTRY) -> PillState.Shown(
            R.drawable.ic_health_person, android.R.color.holo_blue_dark, spinning = false,
            UiText(R.string.order_status_manual_action_required), android.R.color.white, PillCaption.NONE
        )
        else -> PillState.Hidden
    }

    /** "reason1\nreason2", with "Other" replaced by "Other: <text>" when given. */
    fun formatDenialReason(reason: String?, other: String?): String {
        if (reason.isNullOrBlank()) return ""
        return reason.split("|").joinToString("\n") { part ->
            if (part.equals("Other", ignoreCase = true) && !other.isNullOrBlank()) "Other: $other" else part
        }
    }

    private fun button(
        @StringRes labelRes: Int?,
        tintRes: Int,
        action: OrderAction,
        orderType: DiagnosticOrderType?,
    ) = OrderButtonSpec(labelRes = labelRes, tintRes = tintRes, action = action, orderType = orderType)

    private fun String?.isStatus(status: OrderStatus): Boolean = equals(status.name, ignoreCase = true)
}
