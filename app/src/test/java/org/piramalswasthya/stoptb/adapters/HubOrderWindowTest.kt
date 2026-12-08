package org.piramalswasthya.stoptb.adapters

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.adapters.bencard.HUB_ORDER_CREATION_WINDOW_MS
import org.piramalswasthya.stoptb.adapters.bencard.hubOrderWindowRemaining
import org.piramalswasthya.stoptb.adapters.bencard.withoutHubPlaceholder
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields

class HubOrderWindowTest {

    private fun diag(screenedAt: Long?) = TbDiagnosticsCardFields(benId = 1L, latestScreeningAt = screenedAt)

    @Test
    fun freshScreeningWaitsForTheHub() {
        val remaining = hubOrderWindowRemaining(diag(System.currentTimeMillis() - 60_000L))
        assertThat(remaining).isGreaterThan(0L)
        assertThat(remaining).isAtMost(HUB_ORDER_CREATION_WINDOW_MS - 60_000L)
    }

    @Test
    fun screeningOlderThanTheWindowOffersRetry() {
        val old = System.currentTimeMillis() - HUB_ORDER_CREATION_WINDOW_MS - 1_000L
        assertThat(hubOrderWindowRemaining(diag(old))).isEqualTo(0L)
    }

    @Test
    fun noScreeningTimeOffersRetry() {
        assertThat(hubOrderWindowRemaining(diag(null))).isEqualTo(0L)
        assertThat(hubOrderWindowRemaining(null)).isEqualTo(0L)
    }

    @Test
    fun screeningTimeAheadOfThisClockIsCappedToTheWindow() {
        val future = System.currentTimeMillis() + 60 * 60_000L
        assertThat(hubOrderWindowRemaining(diag(future))).isEqualTo(HUB_ORDER_CREATION_WINDOW_MS)
    }

    @Test
    fun idLessPendingIsAPlaceholder() {
        assertThat("PENDING".withoutHubPlaceholder(null)).isNull()
        assertThat("PENDING".withoutHubPlaceholder("N/A")).isNull()
        assertThat("PENDING".withoutHubPlaceholder("ord-1")).isEqualTo("PENDING")
        assertThat("FAILED".withoutHubPlaceholder(null)).isEqualTo("FAILED")
    }
}
