package org.piramalswasthya.stoptb.model

import org.junit.Assert.*
import org.junit.Test

class DashboardMtbOutcomeTest {
    private fun result(mtb: String?, xray: String? = null, count: Int = 1,
                       senior: Boolean = false, gender: String = "MALE", child: Boolean = false, rif: String? = null) =
        DashboardMtbOutcome(gender, child, senior, false, mtb, xray, rif, count)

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

    @Test fun rifIsNeverCountedWithoutAnMtbPositiveResult() {
        val rows = listOf(result("TB Negative", rif = "Rif Resistance Detected"),
            result("Invalid/Error", rif = "DR TB"), result(null, rif = "Non DR TB"), result("TB Negative", count = 4))
        assertTrue(rows.mtbPositiveOnly().isEmpty())
        assertTrue(rows.all { it.rifCategory() == null })
        assertTrue(rows.mtbPositiveOnly().rifClassCounts().values.all { it.sum() == 0 })
    }

    @Test fun rifResultsOfPositiveCasesUseActualValuesIncludingWireValues() {
        val rows = listOf(result("TB Positive", rif = "Rif Resistance Detected"), result("TB_POSITIVE", rif = "DR_TB"),
            result("MTB detected", rif = "Non DR TB", count = 2), result("TB Positive", rif = "Indeterminate"),
            result("TB Positive", rif = "INVALID_ERROR"), result("TB Positive", rif = null, count = 3),
            result("TB Negative", rif = "DR TB"))
        val positives = rows.mtbPositiveOnly()
        assertEquals(9, positives.sumOf { it.count })
        assertEquals(listOf(2, 2, 1, 1), positives.rifClassCounts()[0])
    }

    @Test fun rifDemographicsOverlapLikeMtb() {
        val counts = listOf(result("TB Positive", rif = "DR TB", gender = "FEMALE", child = true),
            result("TB Positive", rif = "Non DR TB", gender = "OTHERS", senior = true)).rifClassCounts()
        assertEquals(listOf(1, 0, 0, 0), counts[1])
        assertEquals(counts[1], counts[3])
        assertEquals(listOf(0, 1, 0, 0), counts[5])
        assertEquals(counts[5], counts[4])
    }
}
