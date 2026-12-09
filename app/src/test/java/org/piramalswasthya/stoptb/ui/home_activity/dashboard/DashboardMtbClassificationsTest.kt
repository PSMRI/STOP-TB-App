package org.piramalswasthya.stoptb.ui.home_activity.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class DashboardMtbClassificationsTest {
    @Test fun totalsNeverCreateOutcomesWhileActualResultsAreLoading() {
        assertEquals(listOf(0, 0, 0, 0, 0, 0),
            DashboardClassifications.split(3, DashboardClassifications.mtb).map { it.second })
    }

    @Test fun displayedOutcomesUseActualCountsWithoutAllocatingUnknownResults() {
        val actual = listOf(0, 1, 0, 1, 0, 0)
        val definitions = DashboardClassifications.mtb.mapIndexed { index, def ->
            def.copy(actualCount = actual[index])
        }
        assertEquals(actual, DashboardClassifications.split(3, definitions).map { it.second })
    }

    @Test fun rifTotalsNeverCreateResistanceOutcomes() {
        assertEquals(listOf(0, 0, 0, 0),
            DashboardClassifications.split(5, DashboardClassifications.rif).map { it.second })
    }
}
