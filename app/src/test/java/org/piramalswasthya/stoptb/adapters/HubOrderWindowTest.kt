package org.piramalswasthya.stoptb.adapters

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.adapters.bencard.HUB_ORDER_CREATION_WINDOW_MS
import org.piramalswasthya.stoptb.adapters.bencard.OrderCardPrefs
import org.piramalswasthya.stoptb.adapters.bencard.hubOrderWindowRemaining
import org.piramalswasthya.stoptb.adapters.bencard.withoutHubPlaceholder
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields

class HubOrderWindowTest {

    private fun diag(screenedAt: Long?, notUploaded: Boolean = false) =
        TbDiagnosticsCardFields(benId = 1L, latestScreeningAt = screenedAt, screeningNotUploaded = notUploaded)

    private val noOutage = OrderCardPrefs(campModeEnabled = true, campHubConnected = true)
    private fun hubTimes(disconnectedAt: Long, reconnectedAt: Long) =
        noOutage.copy(hubDisconnectedAt = disconnectedAt, hubReconnectedAt = reconnectedAt)

    @Test
    fun noWaitOutsideCampMode() {
        val fresh = diag(System.currentTimeMillis() - 60_000L, notUploaded = true)
        assertThat(hubOrderWindowRemaining(fresh, OrderCardPrefs.NONE)).isEqualTo(0L)
    }

    @Test
    fun freshScreeningWaitsForTheHub() {
        val remaining = hubOrderWindowRemaining(diag(System.currentTimeMillis() - 60_000L), noOutage)
        assertThat(remaining).isGreaterThan(0L)
        assertThat(remaining).isAtMost(HUB_ORDER_CREATION_WINDOW_MS - 60_000L)
    }

    @Test
    fun screeningOlderThanTheWindowOffersRetry() {
        val old = System.currentTimeMillis() - HUB_ORDER_CREATION_WINDOW_MS - 1_000L
        assertThat(hubOrderWindowRemaining(diag(old), noOutage)).isEqualTo(0L)
    }

    @Test
    fun noScreeningTimeOffersRetry() {
        assertThat(hubOrderWindowRemaining(diag(null), noOutage)).isEqualTo(0L)
        assertThat(hubOrderWindowRemaining(null, noOutage)).isEqualTo(0L)
    }

    @Test
    fun screeningTimeAheadOfThisClockOffersRetry() {
        // Otherwise the wait would stay at the full window until this clock caught up.
        val future = System.currentTimeMillis() + 60 * 60_000L
        assertThat(hubOrderWindowRemaining(diag(future), noOutage)).isEqualTo(0L)
    }

    @Test
    fun reconnectTimeAheadOfThisClockOffersRetry() {
        val now = 1_000_000_000L
        val screenedAt = now - 2 * 60_000L
        val prefs = hubTimes(disconnectedAt = screenedAt - 60_000L, reconnectedAt = now + 24 * 60 * 60_000L)
        assertThat(hubOrderWindowRemaining(diag(screenedAt), prefs, now)).isEqualTo(0L)
    }

    @Test
    fun idLessPendingIsAPlaceholder() {
        assertThat("PENDING".withoutHubPlaceholder(null)).isNull()
        assertThat("PENDING".withoutHubPlaceholder("N/A")).isNull()
        assertThat("PENDING".withoutHubPlaceholder("ord-1")).isEqualTo("PENDING")
        assertThat("FAILED".withoutHubPlaceholder(null)).isEqualTo("FAILED")
    }

    private val minute = 60_000L
    private val window = HUB_ORDER_CREATION_WINDOW_MS

    @Test
    fun screeningSavedDuringOutageWaitsFromTheReconnect() {
        val now = 1_000_000_000L
        val screenedAt = now - 22 * minute
        val prefs = hubTimes(disconnectedAt = screenedAt - 2 * minute, reconnectedAt = now - minute)
        assertThat(hubOrderWindowRemaining(diag(screenedAt), prefs, now)).isEqualTo(window - minute)
    }

    @Test
    fun hubStillOfflineOffersRetryAfterTheWindow() {
        val now = 1_000_000_000L
        val screenedAt = now - 8 * minute
        // Dropped before the screening, not back yet: the last reconnect is older than the screening.
        val prefs = hubTimes(disconnectedAt = screenedAt - minute, reconnectedAt = screenedAt - 60 * minute)
        assertThat(hubOrderWindowRemaining(diag(screenedAt, notUploaded = true), prefs, now)).isEqualTo(0L)
    }

    @Test
    fun oldUploadedScreeningIsNotRestartedByAReconnect() {
        val now = 1_000_000_000L
        val screenedAt = now - 3 * 24 * 60 * minute
        val prefs = hubTimes(disconnectedAt = now - 10 * minute, reconnectedAt = now - minute)
        assertThat(hubOrderWindowRemaining(diag(screenedAt), prefs, now)).isEqualTo(0L)
    }

    @Test
    fun screeningNotUploadedBeforeTheOutageWaitsFromTheReconnect() {
        val now = 1_000_000_000L
        val screenedAt = now - 60 * minute
        val prefs = hubTimes(disconnectedAt = now - 30 * minute, reconnectedAt = now - 2 * minute)
        assertThat(hubOrderWindowRemaining(diag(screenedAt, notUploaded = true), prefs, now)).isEqualTo(window - 2 * minute)
    }

    @Test
    fun reconnectBeforeTheScreeningDoesNotMoveTheWindow() {
        val now = 1_000_000_000L
        val screenedAt = now - 6 * minute
        val prefs = hubTimes(disconnectedAt = now - 20 * minute, reconnectedAt = now - 10 * minute)
        assertThat(hubOrderWindowRemaining(diag(screenedAt, notUploaded = true), prefs, now)).isEqualTo(0L)
    }

    @Test
    fun screeningUploadedAfterTheReconnectKeepsWaitingFromTheReconnect() {
        val now = 1_000_000_000L
        val screenedAt = now - 60 * minute
        val prefs = hubTimes(disconnectedAt = now - 30 * minute, reconnectedAt = now - 2 * minute)
        val uploadedAt = now - minute
        assertThat(hubOrderWindowRemaining(diag(screenedAt), prefs, now, uploadedAt)).isEqualTo(window - 2 * minute)
    }

    @Test
    fun screeningUploadedBeforeTheOutageIsNotRestarted() {
        val now = 1_000_000_000L
        val screenedAt = now - 60 * minute
        val prefs = hubTimes(disconnectedAt = now - 30 * minute, reconnectedAt = now - 2 * minute)
        val uploadedAt = now - 50 * minute
        assertThat(hubOrderWindowRemaining(diag(screenedAt), prefs, now, uploadedAt)).isEqualTo(0L)
    }
}
