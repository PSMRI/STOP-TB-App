package org.piramalswasthya.stoptb.ui.home_activity.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test
import org.piramalswasthya.stoptb.model.TptDashboardRow
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptDashboardCalculator.KIND_CFU
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptDashboardCalculator.KIND_START
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptDashboardCalculator.KIND_VISIT
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptStatus.COMPLETED
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptStatus.DISCONTINUED
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptStatus.ELIGIBLE
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptStatus.INITIATED
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptStatus.NOT_ELIGIBLE
import org.piramalswasthya.stoptb.ui.home_activity.dashboard.TptStatus.ONGOING

class TptDashboardCalculatorTest {

    private val now = TptDashboardCalculator.parseDate("03-12-2026")!!
    private val yearMs = 365L * 24 * 60 * 60 * 1000
    private var nextId = 1L

    private fun dobForAge(age: Int) = now - age * yearMs - 30L * 24 * 60 * 60 * 1000

    private inner class Ben(val id: Long, val gender: String, age: Int) {
        private val dob = dobForAge(age)
        val rows = mutableListOf<TptDashboardRow>()
        private fun row(kind: String, value: String? = null, date: String? = null) =
            TptDashboardRow(id, gender, dob, kind, value, date, createdAt = nextId, responseId = nextId++).also { rows += it }

        fun cfu(status: String, date: String = "01-12-2026") = apply { row(KIND_CFU, status, date) }
        fun start(date: String = "02-12-2026") = apply { row(KIND_START, date = date) }
        fun visit(outcome: String?, date: String = "03-12-2026") = apply { row(KIND_VISIT, outcome, date) }
    }

    private fun statuses(ben: Ben) = TptDashboardCalculator.statusesOf(ben.rows)

    @Test
    fun `status rules`() {
        assertEquals(setOf(ELIGIBLE), statuses(Ben(1, "MALE", 35).cfu("RECOMMEND_FOR_TPT")))
        assertEquals(setOf(ELIGIBLE), statuses(Ben(1, "MALE", 35).cfu("TPT_ELIGIBLE")))
        assertEquals(setOf(ELIGIBLE, INITIATED), statuses(Ben(2, "FEMALE", 28).cfu("RECOMMEND_FOR_TPT").start()))
        assertEquals(
            setOf(ELIGIBLE, INITIATED, ONGOING),
            statuses(Ben(2, "FEMALE", 28).cfu("RECOMMEND_FOR_TPT").start().visit(null))
        )
        assertEquals(
            setOf(ELIGIBLE, INITIATED, ONGOING),
            statuses(Ben(2, "FEMALE", 28).cfu("RECOMMEND_FOR_TPT").start().visit("TREATMENT_REGIMEN_CHANGED"))
        )
        assertEquals(
            setOf(ELIGIBLE, INITIATED, COMPLETED),
            statuses(Ben(3, "MALE", 8).cfu("RECOMMEND_FOR_TPT").start().visit("COMPLETED"))
        )
        listOf("LOST_TO_FOLLOW_UP", "TPT_DISCONTINUED_TOXICITY", "TREATMENT_FAILURE", "DIED_DURING_TPT").forEach { outcome ->
            assertEquals(
                outcome,
                setOf(ELIGIBLE, INITIATED, DISCONTINUED),
                statuses(Ben(4, "FEMALE", 65).cfu("RECOMMEND_FOR_TPT").start().visit(outcome))
            )
        }
        listOf("TPT_NOT_RECOMMENDED", "NO_TREATMENT", "RECOMMEND_FOR_ATT", "FULL_TREATMENT").forEach { status ->
            assertEquals(status, setOf(NOT_ELIGIBLE), statuses(Ben(5, "MALE", 50).cfu(status)))
        }
        assertEquals(emptySet<TptStatus>(), statuses(Ben(6, "MALE", 50)))
    }

    @Test
    fun `latest visit by visit date decides the outcome`() {
        val ben = Ben(7, "MALE", 40).cfu("RECOMMEND_FOR_TPT").start()
            .visit("COMPLETED", date = "20-12-2026")
            .visit(null, date = "05-12-2026")
        assertEquals(setOf(ELIGIBLE, INITIATED, COMPLETED), statuses(ben))
    }

    @Test
    fun `started without a contact follow up still counts as eligible and initiated`() {
        assertEquals(setOf(ELIGIBLE, INITIATED), statuses(Ben(8, "MALE", 40).start()))
        assertEquals(setOf(ELIGIBLE, INITIATED, ONGOING), statuses(Ben(8, "MALE", 40).visit(null)))
    }

    @Test
    fun `dashboard totals and demographic groups`() {
        val bens = listOf(
            Ben(1, "MALE", 35).cfu("RECOMMEND_FOR_TPT"),
            Ben(2, "FEMALE", 28).cfu("RECOMMEND_FOR_TPT").start(),
            Ben(3, "MALE", 8).cfu("RECOMMEND_FOR_TPT").start().visit("COMPLETED"),
            Ben(4, "FEMALE", 65).cfu("RECOMMEND_FOR_TPT").start().visit("LOST_TO_FOLLOW_UP"),
            Ben(5, "TRANSGENDER", 40).cfu("RECOMMEND_FOR_TPT").start().visit("TPT_DISCONTINUED_TOXICITY"),
            Ben(6, "PREFER_NOT_TO_SAY", 30).cfu("RECOMMEND_FOR_TPT").start().visit(null),
            Ben(7, "MALE", 50).cfu("RECOMMEND_FOR_ATT"),
            Ben(8, "FEMALE", 22).cfu("TPT_NOT_RECOMMENDED"),
            Ben(9, "FEMALE", 30).cfu("RECOMMEND_FOR_TPT").start().visit("NOT_EVALUATED"),
            Ben(10, "MALE", 30), // no TPT data at all
        )
        val counts = TptDashboardCalculator.compute(bens.flatMap { it.rows }, 0, 0, now)

        with(counts.breakdown) {
            assertEquals(9, total)
            assertEquals(3, male)
            assertEquals(4, female)
            assertEquals(1, children)
            assertEquals(1, seniorCitizen)
            assertEquals(2, others) // TRANSGENDER and PREFER_NOT_TO_SAY
            assertEquals(total, male + female + others)
            assertEquals(0, pregnant)
        }
        // eligible, initiated, ongoing, completed, discontinued, not eligible
        assertEquals(listOf(2, 1, 0, 1, 0, 1), counts.byGroup[TptGroup.MALE])
        assertEquals(listOf(3, 3, 1, 0, 1, 1), counts.byGroup[TptGroup.FEMALE])
        assertEquals(listOf(1, 1, 0, 1, 0, 0), counts.byGroup[TptGroup.CHILDREN])
        assertEquals(listOf(1, 1, 0, 0, 1, 0), counts.byGroup[TptGroup.SENIOR])
        assertEquals(listOf(2, 2, 1, 0, 1, 0), counts.byGroup[TptGroup.TRANSGENDER])
    }

    @Test
    fun `unknown gender counts in the transgender row`() {
        val counts = TptDashboardCalculator.compute(Ben(1, "", 30).cfu("RECOMMEND_FOR_TPT").rows, 0, 0, now)
        assertEquals(1, counts.breakdown.others)
        assertEquals(listOf(1, 0, 0, 0, 0, 0), counts.byGroup[TptGroup.TRANSGENDER])
    }

    @Test
    fun `status and period date use the same latest contact follow up`() {
        // Synced row: higher responseId but older createdAt than the local row.
        val local = TptDashboardRow(1, "MALE", dobForAge(30), KIND_CFU, "RECOMMEND_FOR_TPT", "03-12-2026", createdAt = 200, responseId = 1)
        val synced = TptDashboardRow(1, "MALE", dobForAge(30), KIND_CFU, "TPT_NOT_RECOMMENDED", "15-11-2026", createdAt = 100, responseId = 2)
        val dayStart = TptDashboardCalculator.parseDate("03-12-2026")!!
        val counts = TptDashboardCalculator.compute(listOf(local, synced), dayStart, dayStart + 24L * 60 * 60 * 1000 - 1, now)
        assertEquals(1, counts.breakdown.total)
        assertEquals(listOf(1, 0, 0, 0, 0, 0), counts.byGroup[TptGroup.MALE])
    }

    @Test
    fun `period filter uses the contact follow up date`() {
        val rows = listOf(
            Ben(1, "MALE", 35).cfu("RECOMMEND_FOR_TPT", date = "03-12-2026"),
            Ben(2, "MALE", 35).cfu("RECOMMEND_FOR_TPT", date = "15-11-2026").start(date = "03-12-2026"),
        ).flatMap { it.rows }
        val dayStart = TptDashboardCalculator.parseDate("03-12-2026")!!
        val counts = TptDashboardCalculator.compute(rows, dayStart, dayStart + 24L * 60 * 60 * 1000 - 1, now)
        assertEquals(1, counts.breakdown.total)
    }

    @Test
    fun `cache round trip`() {
        val rows = Ben(3, "MALE", 8).cfu("RECOMMEND_FOR_TPT").start().visit("COMPLETED").rows
        val counts = TptDashboardCalculator.compute(rows, 0, 0, now)
        assertEquals(counts, TptDashboardCounts.fromCache(counts.toCache()))
    }

    @Test
    fun `parses both date formats`() {
        assertEquals(TptDashboardCalculator.parseDate("03-12-2026"), TptDashboardCalculator.parseDate("2026-12-03"))
        assertEquals(null, TptDashboardCalculator.parseDate("garbage"))
    }
}
