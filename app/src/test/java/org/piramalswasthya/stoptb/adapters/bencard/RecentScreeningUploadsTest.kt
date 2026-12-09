package org.piramalswasthya.stoptb.adapters.bencard

import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao

class RecentScreeningUploadsTest {

    @Before
    fun reset() = RecentScreeningUploads.resetForTest()

    @Test
    fun encodeAndDecodeRoundTrip() {
        val entries = mapOf(11L to 1_000L, 22L to 2_000L)
        assertThat(RecentScreeningUploads.decode(RecentScreeningUploads.encode(entries))).isEqualTo(entries)
    }

    @Test
    fun decodeSkipsBrokenEntries() {
        assertThat(RecentScreeningUploads.decode("1:5,bad,2:,:3,4:9")).isEqualTo(mapOf(1L to 5L, 4L to 9L))
        assertThat(RecentScreeningUploads.decode(null)).isEmpty()
    }

    @Test
    fun uploadTimeSurvivesARestartWithinTheWindow() {
        val now = System.currentTimeMillis()
        val recent = now - 60_000L
        val expired = now - HUB_ORDER_CREATION_WINDOW_MS - 1L
        val store = mock(PreferenceDao::class.java)
        `when`(store.getRecentScreeningUploads()).thenReturn("7:$recent,8:$expired")
        assertThat(RecentScreeningUploads.uploadedAt(7L, store)).isEqualTo(recent)
        assertThat(RecentScreeningUploads.uploadedAt(8L, store)).isNull()
    }

    @Test
    fun recordSavesTheTimes() {
        val store = mock(PreferenceDao::class.java)
        RecentScreeningUploads.record(listOf(5L), store, nowMs = 1_000L)
        verify(store).setRecentScreeningUploads("5:1000")
    }

    @Test
    fun recordingNothingWritesNothing() {
        val store = mock(PreferenceDao::class.java)
        RecentScreeningUploads.record(emptyList(), store)
        verify(store, never()).setRecentScreeningUploads(anyString())
    }
}
