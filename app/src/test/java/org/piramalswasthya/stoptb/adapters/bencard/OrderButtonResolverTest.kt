package org.piramalswasthya.stoptb.adapters.bencard

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.PendingList
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.OrderAction
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields

class OrderButtonResolverTest {

    private val now = 1_000_000_000L
    private val hubPrefs = OrderCardPrefs(campModeEnabled = true, campHubConnected = true)

    private fun resolve(
        source: Int,
        diag: TbDiagnosticsCardFields?,
        loaded: Boolean = true,
        prefs: OrderCardPrefs = OrderCardPrefs.NONE,
        canAct: Boolean = true,
        retrying: Boolean = false,
        showOrderIds: Boolean = false,
    ) = OrderButtonResolver.resolve(
        OrderCardInput(source, diag, loaded, prefs, canAct, retrying, showOrderIds, nowMs = now)
    )

    private fun xray(source: Int = XRAY) = source == XRAY

    private fun diag(
        source: Int,
        status: String? = null,
        orderId: String? = null,
        referred: Boolean? = null,
        error: String? = null,
        pendingSync: Boolean? = null,
        naat: String? = null,
        build: TbDiagnosticsCardFields.() -> TbDiagnosticsCardFields = { this },
    ): TbDiagnosticsCardFields {
        val base = if (xray(source)) {
            TbDiagnosticsCardFields(
                benId = 1L, xrayOrderStatus = status, xrayOrderId = orderId,
                isReferredForDigitalChestXray = referred, errorMsgXray = error, xrayManualResultPendingSync = pendingSync
            )
        } else {
            TbDiagnosticsCardFields(
                benId = 1L, trueNatOrderStatus = status, trueNatOrderId = orderId, naatResult = naat,
                isReferredForSputum = referred, errorMsgTrueNat = error, trueNatManualResultPendingSync = pendingSync
            )
        }
        return base.build()
    }

    private fun typeOf(source: Int) =
        if (xray(source)) DiagnosticOrderType.XRAY_CHEST else DiagnosticOrderType.SPUTUM_TRUENAT

    @Test
    fun `row not loaded yet shows Checking and no retry`() {
        for (source in BOTH) {
            val state = resolve(source, null, loaded = false)
            assertThat(state.primary.labelRes).isEqualTo(R.string.order_status_checking)
            assertThat(state.primary.action).isEqualTo(OrderAction.NONE)
            assertThat(state.primary.enabled).isFalse()
            assertThat(state.primary.alpha).isEqualTo(0.5f)
        }
    }

    @Test
    fun `no order offers Retry Referral`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, error = "timeout"))
            assertThat(state.primary.labelRes).isEqualTo(R.string.order_status_retry_referral)
            assertThat(state.primary.action).isEqualTo(OrderAction.RETRY_PUSH)
            assertThat(state.primary.orderType).isEqualTo(typeOf(source))
            assertThat(state.primary.enabled).isTrue()
            assertThat(state.errorMessage).isEqualTo("timeout")
            assertThat(state.secondary).isNull()
            assertThat(state.managesSecondary).isTrue()
        }
        // A loaded row with no diagnostics at all is "no order" too.
        assertThat(resolve(XRAY, null).primary.action).isEqualTo(OrderAction.RETRY_PUSH)
    }

    @Test
    fun `fresh screening waits for the hub instead of Retry`() {
        for (source in BOTH) {
            val fresh = diag(source) { copy(latestScreeningAt = now - 60_000L) }
            val state = resolve(source, fresh, prefs = hubPrefs)
            assertThat(state.primary.labelRes).isEqualTo(R.string.order_status_being_created)
            assertThat(state.primary.action).isEqualTo(OrderAction.NONE)
            assertThat(state.hubRefreshDelayMs).isEqualTo(HUB_ORDER_CREATION_WINDOW_MS - 60_000L)
            assertThat(state.errorMessage).isNull()
        }
    }

    @Test
    fun `id-less PENDING is a placeholder, not an order`() {
        for (source in BOTH) {
            val placeholder = diag(source, status = "PENDING") { copy(latestScreeningAt = now - 60_000L) }
            val waiting = resolve(source, placeholder, prefs = hubPrefs)
            assertThat(waiting.primary.labelRes).isEqualTo(R.string.order_status_being_created)
            assertThat(waiting.mainPill).isEqualTo(PillState.Hidden)

            val expired = diag(source, status = "PENDING") { copy(latestScreeningAt = now - HUB_ORDER_CREATION_WINDOW_MS) }
            assertThat(resolve(source, expired, prefs = hubPrefs).primary.action).isEqualTo(OrderAction.RETRY_PUSH)
        }
    }

    @Test
    fun `Retry Referral notes a screening not uploaded yet`() {
        for (source in BOTH) {
            val stuck = diag(source) { copy(latestScreeningAt = now - HUB_ORDER_CREATION_WINDOW_MS - 60_000L, screeningNotUploaded = true) }
            val state = resolve(source, stuck, prefs = hubPrefs)
            assertThat(state.primary.action).isEqualTo(OrderAction.RETRY_PUSH)
            assertThat(state.showScreeningNotUploaded).isTrue()

            // Uploaded: Retry Referral as before, no note.
            val uploaded = resolve(source, diag(source) { copy(latestScreeningAt = now - HUB_ORDER_CREATION_WINDOW_MS - 60_000L, screeningNotUploaded = false) }, prefs = hubPrefs)
            assertThat(uploaded.primary.action).isEqualTo(OrderAction.RETRY_PUSH)
            assertThat(uploaded.showScreeningNotUploaded).isFalse()

            // Still waiting for the hub: no note beside "Order being created".
            val waiting = resolve(source, diag(source) { copy(latestScreeningAt = now - 60_000L, screeningNotUploaded = true) }, prefs = hubPrefs)
            assertThat(waiting.primary.labelRes).isEqualTo(R.string.order_status_being_created)
            assertThat(waiting.showScreeningNotUploaded).isFalse()

            // A declined referral's Retry re-sends the decline: no note.
            val declined = resolve(source, diag(source, status = "FAILED", referred = false) { copy(screeningNotUploaded = true) }, prefs = hubPrefs)
            assertThat(declined.showScreeningNotUploaded).isFalse()
        }
    }

    @Test
    fun `pending order offers Enter Result and Not Conducted with a waiting pill`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, status = "PENDING", orderId = "ord-1"))
            assertThat(state.primary.labelRes).isEqualTo(R.string.order_status_enter_result)
            assertThat(state.primary.action).isEqualTo(OrderAction.COMPLETE)
            assertThat(state.primary.iconRes).isEqualTo(R.drawable.ic_pencil)
            val secondary = state.secondary!!
            assertThat(secondary.action).isEqualTo(OrderAction.NOT_CONDUCTED)
            assertThat(secondary.orderType).isEqualTo(typeOf(source))
            assertThat(secondary.iconRes).isEqualTo(R.drawable.ic_block)
            // X-ray puts the icon at the end; TrueNat keeps the button's own gravity.
            assertThat(secondary.iconGravityEnd).isEqualTo(xray(source))
            val pill = state.mainPill as PillState.Shown
            assertThat(pill.spinning).isTrue()
            assertThat(pill.text.res).isEqualTo(R.string.order_status_fetching_from_device)
            assertThat(pill.caption).isEqualTo(PillCaption.NONE)
            assertThat(state.statusText).isNull()
        }
    }

    @Test
    fun `waiting pill caption follows the feed and the last check`() {
        val pending = diag(XRAY, status = "PENDING", orderId = "ord-1")
        val feed = resolve(XRAY, pending, prefs = OrderCardPrefs(changesFeedActive = true, lastCheckedAt = 5L))
        assertThat((feed.mainPill as PillState.Shown).caption).isEqualTo(PillCaption.FEED_AUTO_UPDATE)
        val checked = resolve(XRAY, pending, prefs = OrderCardPrefs(lastCheckedAt = 5L))
        assertThat((checked.mainPill as PillState.Shown).caption).isEqualTo(PillCaption.LAST_CHECKED)
        val disconnected = resolve(XRAY, pending, prefs = OrderCardPrefs(campModeEnabled = true))
        val pill = disconnected.mainPill as PillState.Shown
        assertThat(pill.text.res).isEqualTo(R.string.order_status_hub_disconnected)
        assertThat(pill.caption).isEqualTo(PillCaption.HUB_DISCONNECTED)
        assertThat(pill.spinning).isFalse()
    }

    @Test
    fun `a decline whose push failed offers Retry to send the decline again`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, status = "FAILED", referred = false, error = "timeout"))
            assertThat(state.primary.action).isEqualTo(OrderAction.RETRY_PUSH)
            assertThat(state.errorMessage).isEqualTo("timeout")
        }
    }

    @Test
    fun `a declined referral that reached the server offers nothing`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, status = "CLOSED", referred = false))
            assertThat(state.primary.labelRes).isEqualTo(R.string.order_card_test_refused)
            assertThat(state.primary.action).isEqualTo(OrderAction.NONE)
        }
    }

    @Test
    fun `failed order offers Retry Referral with its error`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, status = "FAILED", orderId = "ord-1", error = "vendor down"))
            assertThat(state.primary.action).isEqualTo(OrderAction.RETRY_PUSH)
            assertThat(state.errorMessage).isEqualTo("vendor down")
            assertThat(state.statusText).isNull()
        }
    }

    @Test
    fun `retry in flight shows a spinner on a disabled button`() {
        for (source in BOTH) {
            val failed = resolve(source, diag(source, status = "FAILED", orderId = "ord-1"), retrying = true)
            assertThat(failed.primary.showSpinner).isTrue()
            assertThat(failed.primary.enabled).isFalse()
            assertThat(failed.primary.alpha).isEqualTo(1.0f)
            assertThat(failed.primary.iconRes).isNull()

            val closed = resolve(source, diag(source, status = "CLOSED", orderId = "ord-1"), retrying = true)
            assertThat(closed.primary.action).isEqualTo(OrderAction.REORDER)
            assertThat(closed.primary.showSpinner).isTrue()

            // Only Retry and Create New Order spin.
            val pending = resolve(source, diag(source, status = "PENDING", orderId = "ord-1"), retrying = true)
            assertThat(pending.primary.showSpinner).isFalse()
            assertThat(pending.primary.enabled).isTrue()
        }
    }

    @Test
    fun `refused referral is disabled and says declined`() {
        for (source in BOTH) {
            val plain = resolve(source, diag(source, referred = false))
            assertThat(plain.primary.labelRes).isEqualTo(R.string.order_card_test_refused)
            assertThat(plain.primary.enabled).isFalse()
            assertThat(plain.statusText).isEqualTo(UiText(R.string.order_card_referral_declined))

            val withReason = diag(source, referred = false) {
                if (xray(source)) copy(reasonForDenialChestXray = "Busy|Other", reasonForDenialChestXrayOther = "travel")
                else copy(reasonForDenialSputum = "Busy|Other", reasonForDenialSputumOther = "travel")
            }
            assertThat(resolve(source, withReason).statusText)
                .isEqualTo(UiText(R.string.order_card_referral_declined_reason, listOf("Busy\nOther: travel")))
        }
    }

    @Test
    fun `closed order offers a new order and says why it closed`() {
        for (source in BOTH) {
            val expired = resolve(source, diag(source, status = "CLOSED", orderId = "ord-1"))
            assertThat(expired.primary.action).isEqualTo(OrderAction.REORDER)
            assertThat(expired.primary.labelRes).isEqualTo(
                if (xray(source)) R.string.order_card_create_new_xray_order else R.string.order_status_create_new_order
            )
            assertThat(expired.primary.tintRes).isEqualTo(android.R.color.holo_blue_dark)
            assertThat(expired.statusText).isEqualTo(UiText(R.string.order_card_closed_expired))

            val declined = diag(source, status = "CLOSED") {
                if (xray(source)) copy(reasonForDenialChestXray = "Busy") else copy(reasonForDenialSputum = "Busy")
            }
            assertThat(resolve(source, declined).statusText)
                .isEqualTo(UiText(R.string.order_card_closed_declined, listOf("Busy")))

            val notConducted = diag(source, status = "CLOSED") {
                if (xray(source)) copy(reasonNotConductedChestXray = "Machine down")
                else copy(reasonNotConductedNaat = "Machine down")
            }
            assertThat(resolve(source, notConducted).statusText)
                .isEqualTo(UiText(R.string.order_card_closed_not_conducted, listOf("Machine down")))
        }
    }

    @Test
    fun `TrueNat closed after a result did not expire`() {
        val state = resolve(TRUENAT, diag(TRUENAT, status = "CLOSED", orderId = "ord-1", naat = "Invalid"))
        assertThat(state.statusText).isEqualTo(UiText(R.string.order_card_closed))
        assertThat(state.primary.action).isEqualTo(OrderAction.REORDER)
        // An X-ray closed with a stored result is not "Result not entered".
        val xrayState = resolve(XRAY, diag(XRAY, status = "CLOSED", orderId = "ord-1") { copy(chestXRayResult = "Normal") })
        assertThat(xrayState.statusText).isEqualTo(UiText(R.string.order_card_closed))
        val expired = resolve(XRAY, diag(XRAY, status = "CLOSED", orderId = "ord-1"))
        assertThat(expired.statusText).isEqualTo(UiText(R.string.order_card_closed_expired))
    }

    @Test
    fun `completed X-ray offers View Result even without the referral privilege`() {
        val state = resolve(XRAY, diag(XRAY, status = "COMPLETED", orderId = "ord-1"), canAct = false)
        assertThat(state.primary.labelRes).isEqualTo(R.string.order_card_view_result)
        assertThat(state.primary.action).isEqualTo(OrderAction.VIEW)
        assertThat(state.primary.enabled).isTrue()
        assertThat(state.mainPill).isEqualTo(PillState.Hidden)
    }

    @Test
    fun `X-ray result replaced by the device shows a blue pill`() {
        val completed = diag(XRAY, status = "COMPLETED", orderId = "ord-1") { copy(chestXRayResult = "Normal") }
        val state = resolve(XRAY, completed, prefs = OrderCardPrefs(manualXrayResult = "Abnormal"))
        val pill = state.mainPill as PillState.Shown
        assertThat(pill.text.res).isEqualTo(R.string.order_status_xray_updated_by_device)
        assertThat(pill.tintRes).isEqualTo(android.R.color.holo_blue_dark)
    }

    @Test
    fun `completed TrueNat collapses to the MTB strip`() {
        val state = resolve(TRUENAT, diag(TRUENAT, status = "COMPLETED", orderId = "ord-1", naat = "TB Negative"))
        assertThat(state.primary.visible).isFalse()
        assertThat(state.primary.action).isEqualTo(OrderAction.NONE)
        assertThat(state.mtbStrip).isEqualTo(ResultStrip("TB Negative", replacedByDevice = false))
        assertThat(state.mainPill).isNull()
        assertThat(state.rif).isNull()
    }

    @Test
    fun `MANUAL_ENTRY offers Enter Result with no polling caption`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, status = "MANUAL_ENTRY", orderId = "ord-1"))
            assertThat(state.primary.action).isEqualTo(OrderAction.COMPLETE)
            assertThat(state.secondary!!.action).isEqualTo(OrderAction.NOT_CONDUCTED)
            val pill = state.mainPill as PillState.Shown
            assertThat(pill.text.res).isEqualTo(R.string.order_status_manual_action_required)
            assertThat(pill.caption).isEqualTo(PillCaption.NONE)
        }
    }

    @Test
    fun `manual result waiting to sync shows the saved-locally pill`() {
        for (source in BOTH) {
            val state = resolve(
                source, diag(source, status = "PENDING", orderId = "ord-1", pendingSync = true, naat = "TB Positive".takeIf { !xray(source) })
            )
            assertThat((state.mainPill as PillState.Shown).text.res).isEqualTo(R.string.order_status_saved_locally_syncing)
            assertThat(state.mtbStrip).isNull()
        }
    }

    @Test
    fun `MTB Detected while RIF is pending offers Enter RIF and RIF Not Conducted`() {
        val state = resolve(TRUENAT, diag(TRUENAT, status = "PENDING", orderId = "ord-1", naat = "MTB Detected"))
        assertThat(state.primary.visible).isFalse()
        assertThat(state.mtbStrip).isNotNull()
        val rif = state.rif!!
        assertThat(rif.primary!!.action).isEqualTo(OrderAction.COMPLETE_RIF)
        assertThat(rif.primary!!.orderType).isEqualTo(DiagnosticOrderType.MDR_RIF)
        assertThat(rif.secondary!!.action).isEqualTo(OrderAction.NOT_CONDUCTED)
        assertThat(rif.secondary!!.orderType).isEqualTo(DiagnosticOrderType.MDR_RIF)
        assertThat((rif.pill as PillState.Shown).text.res).isEqualTo(R.string.order_status_waiting_rif)
    }

    @Test
    fun `RIF failure belongs to the RIF block, not Retry Referral`() {
        val state = resolve(TRUENAT, diag(TRUENAT, status = "FAILED", orderId = "ord-1", naat = "TB Positive", error = "RIF error"))
        assertThat(state.primary.action).isEqualTo(OrderAction.NONE)
        assertThat(state.primary.visible).isFalse()
        assertThat(state.errorMessage).isNull()
        val rif = state.rif!!
        assertThat(rif.failure).isEqualTo(RifFailure("RIF error"))
        assertThat(rif.primary!!.action).isEqualTo(OrderAction.COMPLETE_RIF)
        assertThat(rif.secondary).isNull()
    }

    @Test
    fun `RIF result, reason and vendor-completed states`() {
        val withResult = diag(TRUENAT, status = "COMPLETED", orderId = "ord-1", naat = "TB Positive") {
            copy(trueNatRifResult = "DR TB")
        }
        assertThat(resolve(TRUENAT, withResult).rif!!.resultStrip).isEqualTo(ResultStrip("DR TB", replacedByDevice = false))

        val notConducted = diag(TRUENAT, status = "PENDING", orderId = "ord-1", naat = "TB Positive") {
            copy(reasonNotConductedRif = "No sample")
        }
        assertThat(resolve(TRUENAT, notConducted).rif!!.statusText)
            .isEqualTo(UiText(R.string.order_status_rif_not_conducted, listOf("No sample")))

        // Completed with MTB Detected and no RIF yet: waiting pill, no buttons.
        val awaitingRif = resolve(TRUENAT, diag(TRUENAT, status = "COMPLETED", orderId = "ord-1", naat = "TB Positive")).rif!!
        assertThat((awaitingRif.pill as PillState.Shown).spinning).isTrue()
        assertThat(awaitingRif.primary).isNull()
    }

    @Test
    fun `MTB not detected shows no RIF block`() {
        assertThat(resolve(TRUENAT, diag(TRUENAT, status = "COMPLETED", orderId = "ord-1", naat = "TB Negative")).rif).isNull()
    }

    @Test
    fun `role without the referral privilege cannot act but can view`() {
        for (source in BOTH) {
            val state = resolve(source, diag(source, status = "PENDING", orderId = "ord-1"), canAct = false)
            assertThat(state.primary.enabled).isFalse()
            assertThat(state.primary.alpha).isEqualTo(0.5f)
            assertThat(state.secondary!!.enabled).isFalse()
            assertThat(state.secondary!!.alpha).isEqualTo(0.5f)
        }
        val rif = resolve(TRUENAT, diag(TRUENAT, status = "PENDING", orderId = "ord-1", naat = "TB Positive"), canAct = false).rif!!
        assertThat(rif.primary!!.enabled).isFalse()
        assertThat(rif.secondary!!.enabled).isFalse()
    }

    @Test
    fun `liquid culture enter needs the privilege, view does not`() {
        val enter = resolve(LC, TbDiagnosticsCardFields(benId = 1L), canAct = false)
        assertThat(enter.primary.action).isEqualTo(OrderAction.ENTER_LC)
        assertThat(enter.primary.enabled).isFalse()
        assertThat(enter.managesSecondary).isFalse()

        val view = resolve(LC, TbDiagnosticsCardFields(benId = 1L, liquidCultureResult = "Positive"), canAct = false)
        assertThat(view.primary.action).isEqualTo(OrderAction.VIEW_LC)
        assertThat(view.primary.enabled).isTrue()
        assertThat(view.orderIdText).isNull()
    }

    @Test
    fun `pending DR-TB shows View Result for every role, even before the row loads`() {
        for (loaded in listOf(true, false)) {
            val state = resolve(PendingList.DR_TB.source, null, loaded = loaded, canAct = false)
            assertThat(state.primary.action).isEqualTo(OrderAction.VIEW_RIF)
            assertThat(state.primary.orderType).isEqualTo(DiagnosticOrderType.MDR_RIF)
            assertThat(state.primary.labelRes).isEqualTo(R.string.order_card_view_result)
            assertThat(state.primary.enabled).isTrue()
            assertThat(state.managesSecondary).isFalse()
        }
    }

    @Test
    fun `order ids are listed only when asked`() {
        val pending = diag(TRUENAT, status = "PENDING", orderId = "ord-1") { copy(rifOrderStatus = "PENDING") }
        assertThat(resolve(TRUENAT, pending).orderIdText).isNull()
        assertThat(resolve(TRUENAT, pending, showOrderIds = true).orderIdText)
            .isEqualTo("MTB Order ID : ord-1\nRIF Order ID : Pending")
        assertThat(resolve(XRAY, diag(XRAY, referred = true), showOrderIds = true).orderIdText)
            .isEqualTo("X-Ray Order ID : Pending")
        assertThat(resolve(XRAY, diag(XRAY), showOrderIds = true).orderIdText).isEmpty()
    }

    @Test
    fun `formatDenialReason joins reasons and fills in Other`() {
        assertThat(OrderButtonResolver.formatDenialReason(null, "x")).isEmpty()
        assertThat(OrderButtonResolver.formatDenialReason("A|Other", null)).isEqualTo("A\nOther")
        assertThat(OrderButtonResolver.formatDenialReason("A|other", "B")).isEqualTo("A\nOther: B")
    }

    private companion object {
        const val XRAY = OrderButtonResolver.SOURCE_XRAY
        const val TRUENAT = OrderButtonResolver.SOURCE_TRUENAT
        const val LC = OrderButtonResolver.SOURCE_LIQUID_CULTURE
        val BOTH = listOf(XRAY, TRUENAT)
    }

    @Test
    fun `liquid culture waits for diagnostics before offering Enter Result`() {
        val state = resolve(LC, null, loaded = false)
        assertThat(state.primary.labelRes).isEqualTo(R.string.order_status_checking)
        assertThat(state.primary.action).isEqualTo(OrderAction.NONE)
        assertThat(resolve(LC, null, loaded = true).primary.action).isEqualTo(OrderAction.ENTER_LC)
    }
}
