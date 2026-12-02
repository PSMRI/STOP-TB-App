package org.piramalswasthya.stoptb.adapters

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.adapters.bencard.HUB_ORDER_CREATION_WINDOW_MS
import org.piramalswasthya.stoptb.adapters.bencard.OrderCardPrefs
import org.piramalswasthya.stoptb.adapters.bencard.hubOrderWindowRemaining
import org.piramalswasthya.stoptb.adapters.bencard.withoutHubPlaceholder
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields

class HubOrderWindowTest {

    private fun pref(camp: Boolean = true, hubCreates: Boolean = true) =
        OrderCardPrefs(campModeEnabled = camp, hubCreatesReferralOrders = hubCreates)

    private fun diag(screenedAt: Long?) = TbDiagnosticsCardFields(benId = 1L, latestScreeningAt = screenedAt)

    @Test
    fun freshScreeningOnAHubThatCreatesOrdersWaits() {
        val remaining = hubOrderWindowRemaining(diag(System.currentTimeMillis() - 60_000L), pref())
        assertThat(remaining).isGreaterThan(0L)
        assertThat(remaining).isAtMost(HUB_ORDER_CREATION_WINDOW_MS - 60_000L)
    }

    @Test
    fun screeningOlderThanTheWindowOffersRetry() {
        val old = System.currentTimeMillis() - HUB_ORDER_CREATION_WINDOW_MS - 1_000L
        assertThat(hubOrderWindowRemaining(diag(old), pref())).isEqualTo(0L)
    }

    @Test
    fun hubThatDoesNotCreateOrdersOffersRetry() {
        val now = System.currentTimeMillis()
        assertThat(hubOrderWindowRemaining(diag(now), pref(hubCreates = false))).isEqualTo(0L)
        assertThat(hubOrderWindowRemaining(diag(now), pref(camp = false))).isEqualTo(0L)
        assertThat(hubOrderWindowRemaining(diag(now), OrderCardPrefs.NONE)).isEqualTo(0L)
    }

    @Test
    fun noScreeningTimeOffersRetry() {
        assertThat(hubOrderWindowRemaining(diag(null), pref())).isEqualTo(0L)
        assertThat(hubOrderWindowRemaining(null, pref())).isEqualTo(0L)
    }

    @Test
    fun screeningTimeAheadOfThisClockIsCappedToTheWindow() {
        val future = System.currentTimeMillis() + 60 * 60_000L
        assertThat(hubOrderWindowRemaining(diag(future), pref())).isEqualTo(HUB_ORDER_CREATION_WINDOW_MS)
    }

    @Test
    fun idLessPendingIsAPlaceholderOnlyOnAHubThatCreatesOrders() {
        assertThat("PENDING".withoutHubPlaceholder(null, pref())).isNull()
        assertThat("PENDING".withoutHubPlaceholder("N/A", pref())).isNull()
        assertThat("PENDING".withoutHubPlaceholder("ord-1", pref())).isEqualTo("PENDING")
        assertThat("PENDING".withoutHubPlaceholder(null, pref(hubCreates = false))).isEqualTo("PENDING")
        assertThat("FAILED".withoutHubPlaceholder(null, pref())).isEqualTo("FAILED")
    }
}
