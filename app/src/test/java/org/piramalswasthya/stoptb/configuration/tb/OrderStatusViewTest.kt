package org.piramalswasthya.stoptb.configuration.tb

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class OrderStatusViewTest {

    @Test
    fun storedResultAlwaysShowsAsCompleted() {
        listOf(null, "", "PENDING", "MANUAL_ENTRY", "CLOSED", "FAILED", "COMPLETED").forEach { status ->
            assertThat(OrderStatusView.of(status, hasResult = true)).isEqualTo(OrderStatusView.COMPLETED)
        }
    }

    @Test
    fun noStatusIsNoOrder() {
        assertThat(OrderStatusView.of(null, hasResult = false)).isEqualTo(OrderStatusView.NO_ORDER)
        assertThat(OrderStatusView.of("  ", hasResult = false)).isEqualTo(OrderStatusView.NO_ORDER)
    }

    @Test
    fun pendingAndManualEntryBothWait() {
        assertThat(OrderStatusView.of("PENDING", false)).isEqualTo(OrderStatusView.WAITING)
        assertThat(OrderStatusView.of("MANUAL_ENTRY", false)).isEqualTo(OrderStatusView.WAITING)
        assertThat(OrderStatusView.of("IN_PROGRESS", false)).isEqualTo(OrderStatusView.WAITING)
        // Completed on the server but the result is not stored here yet.
        assertThat(OrderStatusView.of("COMPLETED", false)).isEqualTo(OrderStatusView.WAITING)
    }

    @Test
    fun invalidFailedClosedKeepTheirOwnView() {
        assertThat(OrderStatusView.of("INVALID", false)).isEqualTo(OrderStatusView.INVALID)
        assertThat(OrderStatusView.of("failed", false)).isEqualTo(OrderStatusView.FAILED)
        assertThat(OrderStatusView.of("Closed", false)).isEqualTo(OrderStatusView.CLOSED)
    }

    @Test
    fun conductedFollowsTheView() {
        assertThat(OrderStatusView.WAITING.conducted).isTrue()
        assertThat(OrderStatusView.INVALID.conducted).isTrue()
        assertThat(OrderStatusView.COMPLETED.conducted).isTrue()
        assertThat(OrderStatusView.CLOSED.conducted).isFalse()
        assertThat(OrderStatusView.NO_ORDER.conducted).isNull()
        assertThat(OrderStatusView.FAILED.conducted).isNull()
    }

    @Test
    fun onlyPendingOrInvalidAwaitsADevice() {
        assertThat(OrderStatusView.awaitsDeviceResult("PENDING")).isTrue()
        assertThat(OrderStatusView.awaitsDeviceResult("in_progress")).isTrue()
        assertThat(OrderStatusView.awaitsDeviceResult("INVALID")).isTrue()
        listOf(null, "", "MANUAL_ENTRY", "FAILED", "CLOSED", "COMPLETED").forEach {
            assertThat(OrderStatusView.awaitsDeviceResult(it)).isFalse()
        }
    }
}
