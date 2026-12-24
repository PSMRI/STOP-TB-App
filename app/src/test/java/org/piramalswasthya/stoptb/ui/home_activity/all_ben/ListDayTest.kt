package org.piramalswasthya.stoptb.ui.home_activity.all_ben

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ListDayTest {

    private val india = TimeZone.getTimeZone("Asia/Kolkata")

    private fun at(dayOfMonth: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(india).apply { clear(); set(2026, Calendar.DECEMBER, dayOfMonth, hour, minute) }.timeInMillis

    @Test
    fun `list stays current until midnight`() {
        val day = ListDay(at(23, 9))
        assertThat(day.hasPassed(at(23, 9), india)).isFalse()
        assertThat(day.hasPassed(at(23, 23, 59), india)).isFalse()
    }

    @Test
    fun `list is out of date at midnight even if read minutes before`() {
        assertThat(ListDay(at(23, 23, 59)).hasPassed(at(24, 0), india)).isTrue()
    }

    @Test
    fun `list is out of date when the user returns days later`() {
        assertThat(ListDay(at(21, 18)).hasPassed(at(24, 8), india)).isTrue()
    }

    @Test
    fun `each new day is reported once`() {
        val day = ListDay(at(22, 9))
        assertThat(day.hasPassed(at(23, 0), india)).isTrue()
        assertThat(day.hasPassed(at(23, 0, 1), india)).isFalse()
        assertThat(day.hasPassed(at(23, 20), india)).isFalse()
        assertThat(day.hasPassed(at(24, 0), india)).isTrue()
    }
}
