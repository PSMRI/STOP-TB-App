package org.piramalswasthya.stoptb.ui.home_activity.all_ben

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.ui.home_activity.all_ben.AllBenViewModel.OrderActionResult

class RetryOutcomeTest {

    @Test
    fun pendingOrderIsReportedAsCreated() {
        val result = retryOutcome(DiagnosticOrderType.XRAY_CHEST, storedStatus = "PENDING", storedError = null)
        assertThat(result).isEqualTo(
            OrderActionResult.Success(R.string.order_action_new_order_created, DiagnosticOrderType.XRAY_CHEST)
        )
    }

    @Test
    fun failedOrderShowsTheServerReason() {
        val reason = "HTTP 400 BAD_REQUEST: Invalid dateOfBirth"
        val result = retryOutcome(DiagnosticOrderType.XRAY_CHEST, storedStatus = "FAILED", storedError = "  $reason ")
        assertThat(result).isEqualTo(
            OrderActionResult.Error(R.string.order_action_order_failed_reason, messageArg = reason)
        )
    }

    @Test
    fun failedOrderWithoutReasonShowsGenericFailure() {
        val result = retryOutcome(DiagnosticOrderType.SPUTUM_TRUENAT, storedStatus = "failed", storedError = " ")
        assertThat(result).isEqualTo(OrderActionResult.Error(R.string.order_action_order_failed))
    }

    @Test
    fun closedOrderIsNotTreatedAsFailure() {
        val result = retryOutcome(DiagnosticOrderType.SPUTUM_TRUENAT, storedStatus = "CLOSED", storedError = null)
        assertThat(result).isInstanceOf(OrderActionResult.Success::class.java)
    }

    @Test
    fun sameOrderBackIsReportedAsAlreadyCreated() {
        val result = retryOutcome(DiagnosticOrderType.XRAY_CHEST, storedStatus = "COMPLETED", storedError = null, sameOrderAsBefore = true)
        assertThat(result).isEqualTo(
            OrderActionResult.Success(R.string.order_action_already_created, DiagnosticOrderType.XRAY_CHEST)
        )
    }

    @Test
    fun resentDeclineIsReportedAsSent() {
        val result = retryOutcome(DiagnosticOrderType.SPUTUM_TRUENAT, storedStatus = "CLOSED", storedError = null, declineResent = true)
        assertThat(result).isEqualTo(
            OrderActionResult.Success(R.string.order_action_decline_sent, DiagnosticOrderType.SPUTUM_TRUENAT)
        )
    }

    @Test
    fun skippedRetryIsNotReportedAsADeclineSent() {
        assertThat(declineResent("Other: Travelling", org.piramalswasthya.stoptb.repositories.tb.LIVE_ORDER_KEPT)).isFalse()
        assertThat(declineResent("Other: Travelling", "ext-1")).isTrue()
        assertThat(declineResent(null, "ext-1")).isFalse()
    }

    /** The second tap of a double tap reads the new order the first tap made, so it queues nothing. */
    @Test
    fun createNewOrderOnlyReplacesAClosedOrder() {
        val closed = TBDiagnosticsCache(benId = 1L, xrayOrderId = "ext-1", xrayOrderStatus = "CLOSED")
        assertThat(canReorder(closed, "XRAY_CHEST")).isTrue()
        assertThat(canReorder(closed.copy(xrayOrderId = "ext-2", xrayOrderStatus = "PENDING"), "XRAY_CHEST")).isFalse()
        assertThat(canReorder(closed.copy(xrayOrderStatus = "FAILED"), "XRAY_CHEST")).isFalse()
        assertThat(canReorder(closed, "SPUTUM_TRUENAT")).isFalse()
        assertThat(canReorder(null, "XRAY_CHEST")).isFalse()
    }
}
