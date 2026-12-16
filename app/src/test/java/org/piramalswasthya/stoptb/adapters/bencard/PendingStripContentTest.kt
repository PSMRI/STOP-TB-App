package org.piramalswasthya.stoptb.adapters.bencard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.PendingList
import org.piramalswasthya.stoptb.model.PendingRowInfo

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
    fun otherListsHaveNoStrip() {
        assertNull(PendingStripContent.of(PendingList.SYMPTOMATIC, row(), now))
        assertNull(PendingStripContent.of(PendingList.DR_TB, row(), now))
        assertNull(PendingStripContent.of(PendingList.PRIORITY_VISITS, row(), now))
    }
}
