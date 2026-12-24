package org.piramalswasthya.stoptb.adapters.bencard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.PendingList
import org.piramalswasthya.stoptb.model.PendingRowInfo
import org.piramalswasthya.stoptb.model.PriorityVisitRow
import java.util.Calendar
import java.util.TimeZone

class PendingStripContentTest {

    private val day = 86_400_000L
    private val now = 1_765_000_000_000L

    private fun row(
        xrayRef: Long = now - 3 * day, tnRef: Long = now - 9 * day,
        pregnant: Boolean = false, xrayPresumptive: Boolean = false, xrayAbnormal: Boolean = false, symptomatic: Boolean = false,
        xrayInvalid: Boolean = false, naatInvalid: Boolean = false,
    ) = PendingRowInfo(1L, xrayRef, tnRef, pregnant, xrayPresumptive, xrayAbnormal, symptomatic, xrayInvalid, naatInvalid)

    @Test
    fun xrayShowsScreeningDoneAndItsOwnDate() {
        val content = PendingStripContent.of(PendingList.CHEST_XRAY, row(naatInvalid = true), now)!!
        assertEquals(now - 3 * day, content.referredOn)
        assertEquals(3, content.daysPending)
        assertEquals(listOf(R.string.pending_list_reason_screening_done), content.reasons)
        assertFalse("NAAT invalid must not tag the X-ray list", content.invalid)
    }

    @Test
    fun naatListsEveryReasonThatApplies() {
        val content = PendingStripContent.of(
            PendingList.NAAT, row(pregnant = true, xrayPresumptive = true, symptomatic = true, naatInvalid = true), now
        )!!
        assertEquals(9, content.daysPending)
        assertEquals(
            listOf(
                R.string.pending_list_reason_xray_presumptive,
                R.string.pending_list_reason_pregnant,
                R.string.pending_list_reason_symptomatic,
            ),
            content.reasons
        )
        assertTrue(content.invalid)
    }

    @Test
    fun abnormalXrayIsItsOwnReason() {
        val content = PendingStripContent.of(PendingList.NAAT, row(xrayAbnormal = true), now)!!
        assertEquals(listOf(R.string.pending_list_reason_xray_abnormal), content.reasons)
    }

    @Test
    fun naatWithNoMatchingReasonHasNoChips() {
        assertTrue(PendingStripContent.of(PendingList.NAAT, row(), now)!!.reasons.isEmpty())
    }

    @Test
    fun xrayInvalidTagsTheXrayList() {
        assertTrue(PendingStripContent.of(PendingList.CHEST_XRAY, row(xrayInvalid = true), now)!!.invalid)
    }

    @Test
    fun unknownDateHasNoDayCount() {
        val content = PendingStripContent.of(PendingList.CHEST_XRAY, row(xrayRef = 0), now)!!
        assertNull(content.daysPending)
    }

    @Test
    fun futureDateCountsAsZeroDays() {
        assertEquals(0, PendingStripContent.daysSince(now + day, now))
    }

    @Test
    fun symptomaticIsUndatedWithScreeningNotDone() {
        val content = PendingStripContent.SYMPTOMATIC
        assertTrue(content.undated)
        assertNull(content.daysPending)
        assertEquals(listOf(R.string.pending_list_reason_screening_not_done), content.reasons)
        assertFalse(content.invalid)
    }

    @Test
    fun rowBasedStripIsNotForSymptomaticOrLaterLists() {
        assertNull(PendingStripContent.of(PendingList.SYMPTOMATIC, row(), now))
        assertNull(PendingStripContent.of(PendingList.DR_TB, row(), now))
        assertNull(PendingStripContent.of(PendingList.PRIORITY_VISITS, row(), now))
    }

    @Test
    fun priorityVisitShowsEveryOpenTagAndNoPendingStatus() {
        val content = PendingStripContent.ofPriorityVisit(
            PriorityVisitRow(1L, hhc = true, age60 = true, indoorAir = true, xrayReason = "Fear/anxiety|Misconceptions", testInvalid = true)
        )!!
        assertEquals(
            listOf(R.string.priority_visit_hhc, R.string.priority_visit_age_60, R.string.priority_visit_indoor_air),
            content.reasons
        )
        assertTrue("no pending status row on Priority Visits", content.reasonOnly)
        assertFalse(content.undated)
        assertNull(content.daysPending)
        assertEquals("Fear/anxiety, Misconceptions", content.xrayNotDoneReason)
        assertTrue(content.invalid)
    }

    @Test
    fun priorityVisitShowsOnlyTheTagStillOpen() {
        val row = PriorityVisitRow(1L, hhc = false, age60 = true, indoorAir = false, xrayReason = null, testInvalid = false)
        assertEquals(listOf(R.string.priority_visit_age_60), PendingStripContent.ofPriorityVisit(row)!!.reasons)
        assertNull(PendingStripContent.ofPriorityVisit(row.copy(age60 = false)))
    }

    private val india =TimeZone.getTimeZone("Asia/Kolkata")

    private fun at(zone: TimeZone, year: Int, month: Int, dayOfMonth: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(zone).apply { clear(); set(year, month, dayOfMonth, hour, minute) }.timeInMillis

    @Test
    fun daysAreCalendarDaysNotWholeTwentyFourHours() {
        // Referred late evening, checked next morning: one day pending although under 24 hours.
        val referred = at(india, 2026, Calendar.DECEMBER, 15, 22)
        assertEquals(1, PendingStripContent.daysSince(referred, at(india, 2026, Calendar.DECEMBER, 16, 8), india))
        assertEquals(0, PendingStripContent.daysSince(referred, at(india, 2026, Calendar.DECEMBER, 15, 23, 59), india))
    }

    @Test
    fun clockChangeDayStillCountsAsOneDay() {
        val berlin = TimeZone.getTimeZone("Europe/Berlin") // 23-hour day on 29 Mar 2026
        val referred = at(berlin, 2026, Calendar.MARCH, 28, 12)
        assertEquals(2, PendingStripContent.daysSince(referred, at(berlin, 2026, Calendar.MARCH, 30, 0, 30), berlin))
        assertEquals(1, PendingStripContent.daysSince(referred, at(berlin, 2026, Calendar.MARCH, 29, 23, 30), berlin))
    }

    @Test
    fun nextRefreshIsAtLocalMidnight() {
        val evening = at(india, 2026, Calendar.DECEMBER, 16, 23, 30)
        assertEquals(30 * 60_000L, PendingStripContent.msUntilNextDay(evening, india))
    }

    @Test
    fun drTbShowsOnlyTheReason() {
        val content = PendingStripContent.DR_TB
        assertTrue(content.reasonOnly)
        assertEquals(listOf(R.string.result_display_rif_detected), content.reasons)
        assertNull(content.daysPending)
        assertFalse(content.invalid)
        assertNull("DR-TB needs no row data", PendingStripContent.of(PendingList.DR_TB, row(), now))
    }
}
