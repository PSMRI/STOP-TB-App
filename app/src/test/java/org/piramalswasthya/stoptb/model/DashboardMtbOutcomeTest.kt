package org.piramalswasthya.stoptb.model

import org.junit.Assert.*
import org.junit.Test

class DashboardMtbOutcomeTest {
    private fun result(mtb: String?, xray: String? = null, count: Int = 1,
                       senior: Boolean = false, gender: String = "MALE", child: Boolean = false) =
        DashboardMtbOutcome(gender, child, senior, false, mtb, xray, count)

    @Test fun threeNegativeTestsCannotCreateAPositiveCase() {
        val rows = listOf(result("TB Negative"), result("MTB not detected", "Normal"),
            result("negative", "TB Presumptive", senior = true))
        val counts = rows.mtbClassCounts()
        assertEquals(listOf(0, 1, 0, 1, 0, 1), counts[0])
        assertEquals(listOf(0, 0, 0, 0, 0, 1), counts[4])
    }

    @Test fun positiveAndInvalidUseActualResultsIncludingWireValues() {
        val counts = listOf(result("TB_POSITIVE", count = 2), result("MTB detected"),
            result("INVALID_ERROR"), result("invalid")).mtbClassCounts()
        assertEquals(listOf(3, 0, 2, 0, 0, 0), counts[0])
    }

    @Test fun missingAndUnknownResultsAreNeverAllocatedToACategory() {
        val counts = listOf(result(null, count = 3), result("PENDING"), result("unknown")).mtbClassCounts()
        assertTrue(counts.values.all { it.sum() == 0 })
    }

    @Test fun negativeXrayCategoriesAreExclusiveAndDemographicsOverlap() {
        val counts = listOf(result("TB Negative", "ABNORMAL_NOT_PRESUMPTIVE", gender = "FEMALE", child = true),
            result("TB Negative", "AI Invalid Result", gender = "OTHERS")).mtbClassCounts()
        assertEquals(listOf(0, 0, 0, 0, 1, 0), counts[1])
        assertEquals(counts[1], counts[3])
        assertEquals(listOf(0, 1, 0, 0, 0, 0), counts[5])
    }
}
