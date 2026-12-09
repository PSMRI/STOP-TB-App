package org.piramalswasthya.stoptb.database.room.query

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.DashboardBreakdownCounts
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.mtbPositiveOnly

/**
 * PR 5: each dashboard section's single breakdown query must give exactly the numbers the
 * separate COUNT queries gave (total, male, female, children, others, senior, pregnant), for several
 * filter combinations, on data that exercises every section's conditions.
 */
@RunWith(AndroidJUnit4::class)
class DashboardBreakdownEquivalenceTest {

    private lateinit var db: InAppDb
    private lateinit var tbDao: TBDao

    /** old(gender, isChild, isSenior) per section, and the new breakdown, for one filter set. */
    private class Section(
        val name: String,
        val hasSenior: Boolean,
        val old: (gender: String, isChild: Int, isSenior: Int) -> Flow<Int>,
        val new: () -> Flow<DashboardBreakdownCounts>,
        /** The section's pregnant-women COUNT, where the dashboard shows one. */
        val oldPregnant: (() -> Flow<Int>)? = null
    )

    private fun sections(ids: List<Int>, village: String, start: Long, end: Long) = listOf(
        Section("TbScreening", true, { g, c, s -> tbDao.getDashboardTbScreeningCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardTbScreeningBreakdown(ids, village, start, end) },
            { tbDao.getDashboardTbScreeningCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("PresumptiveTb", false, { g, c, _ -> tbDao.getDashboardPresumptiveTbCount(ids, village, start, end, g, c) },
            { tbDao.getDashboardPresumptiveTbBreakdown(ids, village, start, end) },
            { tbDao.getDashboardPresumptiveTbCount(ids, village, start, end, "FEMALE", 0, 1) }),
        Section("PastHistoryTb", true, { g, c, s -> tbDao.getDashboardPastHistoryTbCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardPastHistoryTbBreakdown(ids, village, start, end) },
            { tbDao.getDashboardPastHistoryTbCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("AntiTbDrugs", true, { g, c, s -> tbDao.getDashboardAntiTbDrugsCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardAntiTbDrugsBreakdown(ids, village, start, end) },
            { tbDao.getDashboardAntiTbDrugsCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("TbSuspected", true, { g, c, s -> tbDao.getDashboardTbSuspectedCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardTbSuspectedBreakdown(ids, village, start, end) }),
        Section("Nikshay", true, { g, c, s -> tbDao.getDashboardNikshayCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardNikshayBreakdown(ids, village, start, end) },
            { tbDao.getDashboardNikshayCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("DigitalChestXRay", true, { g, c, s -> tbDao.getDashboardDigitalChestXRayCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardDigitalChestXRayBreakdown(ids, village, start, end) }),
        Section("SputumCollection", true, { g, c, s -> tbDao.getDashboardSputumCollectionCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardSputumCollectionBreakdown(ids, village, start, end) },
            { tbDao.getDashboardSputumCollectionCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("TrueNat", true, { g, c, s -> tbDao.getDashboardTrueNatCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardTrueNatBreakdown(ids, village, start, end) },
            { tbDao.getDashboardTrueNatCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("LiquidCulture", true, { g, c, s -> tbDao.getDashboardLiquidCultureCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardLiquidCultureBreakdown(ids, village, start, end) },
            { tbDao.getDashboardLiquidCultureCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("HwcReferral", true, { g, c, s -> tbDao.getDashboardHwcReferralCount(ids, village, start, end, g, c, s) },
            { tbDao.getDashboardHwcReferralBreakdown(ids, village, start, end) },
            { tbDao.getDashboardHwcReferralCount(ids, village, start, end, "FEMALE", 0, 0, 1) }),
        Section("Unscreened", false, { g, c, _ -> tbDao.getDashboardUnscreenedCount(ids, village, start, end, g, c) },
            { tbDao.getDashboardUnscreenedBreakdown(ids, village, start, end) }),
    )

    @Before
    fun createDb() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, InAppDb::class.java).allowMainThreadQueries().build()
        tbDao = db.tbDao
        seed()
    }

    @After
    fun closeDb() = db.close()

    @Test
    fun everySectionMatchesItsCountQueries() = runBlocking {
        val filters = listOf(
            listOf(101, 102, 103) to ("" to (0L to 0L)),
            listOf(101, 102, 103) to ("" to (BASE + 50_000L to BASE + 250_000L)),
            listOf(101, 102, 103) to ("Village 102" to (0L to 0L)),
            listOf(103, 103) to ("" to (0L to 0L)),
        )
        var nonZeroSections = 0
        var pregnantSections = 0
        for ((ids, rest) in filters) {
            val (village, range) = rest
            for (section in sections(ids, village, range.first, range.second)) {
                val expected = DashboardBreakdownCounts(
                    total = section.old("", 0, 0).first(),
                    male = section.old("MALE", 0, 0).first(),
                    female = section.old("FEMALE", 0, 0).first(),
                    children = section.old("", 1, 0).first(),
                    others = section.old("OTHERS", 0, 0).first(),
                    seniorCitizen = if (section.hasSenior) section.old("", 0, 1).first() else 0,
                    pregnant = section.oldPregnant?.invoke()?.first() ?: 0
                )
                assertEquals("${section.name} ids=$ids village='$village' range=$range", expected, section.new().first())
                if (expected.total > 0) nonZeroSections++
                if (expected.pregnant > 0) pregnantSections++
            }
        }
        assertTrue("seed data should give pregnant counts, got $pregnantSections", pregnantSections >= 5)
        assertTrue("seed data should give most sections non-zero counts, got $nonZeroSections", nonZeroSections >= 25)
    }

    /** PR 5: home-card counts in SQL equal the size of the lists they used to load. */
    @Test
    fun homeCardCountsEqualListSizes() = runBlocking {
        var nonZero = 0
        for (villageId in listOf(101, 102, 103)) {
            val presumptive = db.benDao.getTbScreeningList(villageId).first()
            assertEquals(presumptive.size, db.benDao.getTbPresumptiveListCount(villageId).first())
            val updated = presumptive.map { row -> row.ben.updatedDate ?: 0L }
            assertEquals("presumptive list is newest first", updated.sortedDescending(), updated)
            val confirmed = db.benDao.getTbConfirmedList(villageId).first()
            assertEquals(confirmed.size, db.benDao.getTbConfirmedListCount(villageId).first())
            if (presumptive.isNotEmpty() && confirmed.isNotEmpty()) nonZero++
        }
        assertTrue("seed should give non-empty lists", nonZero > 0)
    }

    /**
     * Presumptive and Confirmed use one definition (TbCaseSql): with no filters, each dashboard
     * tile equals the sum of its list's counts over the villages, and the gender split adds up.
     */
    @Test
    fun dashboardTilesEqualListCounts() = runBlocking {
        val villages = listOf(101, 102, 103)
        val presumptiveListTotal = villages.sumOf { villageId -> db.benDao.getTbPresumptiveListCount(villageId).first() }
        val confirmedListTotal = villages.sumOf { villageId -> db.benDao.getTbConfirmedListCount(villageId).first() }
        val presumptiveTile = tbDao.getDashboardPresumptiveTbBreakdown(villages, "", 0L, 0L).first()
        assertEquals(presumptiveListTotal, presumptiveTile.total)
        assertEquals(presumptiveListTotal, tbDao.getDashboardPresumptiveTbCount(villages, "", 0L, 0L, "", 0).first())
        assertEquals(presumptiveTile.total, presumptiveTile.male + presumptiveTile.female + presumptiveTile.others)
        assertEquals(confirmedListTotal, db.benDao.getDashboardFilteredTbConfirmedCount(villages, 0L, 0L, "", 0, 0).first())
        assertTrue("seed should give presumptive and confirmed rows", presumptiveListTotal > 0 && confirmedListTotal > 0)
    }

    private fun resetMtbSources() {
        db.openHelper.writableDatabase.apply {
            execSQL("DELETE FROM TB_DIAGNOSTICS")
            execSQL("DELETE FROM TB_SUSPECTED")
            execSQL("UPDATE beneficiary SET isDeath = 0 WHERE beneficiaryId = $FIRST_BEN_ID")
        }
    }

    private fun diagnostic(date: Long, result: String?, status: String?, conducted: Int? = 1, rif: String? = null) {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO TB_DIAGNOSTICS (benId, visitDate, isConfirmed, syncState, isNaatConducted, naatResult, trueNatOrderStatus, chestXRayResult, trueNatRifResult) VALUES (?, ?, 0, 2, ?, ?, ?, 'Normal', ?)",
            arrayOf(FIRST_BEN_ID, date, conducted, result, status, rif))
    }

    private fun suspected(date: Long, result: String, rif: String? = null) {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO TB_SUSPECTED (benId, visitDate, hasSymptoms, isConfirmed, syncState, isNaatConducted, naatResult, mdrRifResult) VALUES (?, ?, 0, 0, 2, 1, ?, ?)",
            arrayOf(FIRST_BEN_ID, date, result, rif))
    }

    private suspend fun mtbResults(start: Long = 0, end: Long = 0) =
        tbDao.getDashboardMtbOutcomes(listOf(101, 101), "", start, end).first()

    @Test fun xrayOnlyDiagnosticsDoNotHideSuspectedPositive() = runBlocking {
        resetMtbSources()
        suspected(BASE, "TB Positive")
        diagnostic(BASE + 1, null, null, null)
        diagnostic(BASE + 2, null, null, 0)
        assertEquals(listOf("TB Positive"), mtbResults().map { it.mtbResult })
    }

    @Test fun completedDiagnosticsWithoutResultUseAvailableSuspectedResult() = runBlocking {
        resetMtbSources()
        suspected(BASE, "TB Positive")
        diagnostic(BASE + 1, null, "COMPLETED")
        assertEquals(listOf("TB Positive"), mtbResults().map { it.mtbResult })
    }

    @Test fun boundedPeriodUsesItsOwnResultInsteadOfLaterResult() = runBlocking {
        resetMtbSources()
        diagnostic(BASE, "TB Positive", "COMPLETED")
        diagnostic(BASE + 100_000, "TB Negative", "COMPLETED")
        assertEquals(listOf("TB Positive"), mtbResults(BASE, BASE + 10).map { it.mtbResult })
        assertEquals(listOf("TB Negative"), mtbResults().map { it.mtbResult })
        assertEquals(1, mtbResults().sumOf { it.count })
    }

    @Test fun diagnosticsOutsidePeriodCannotReplaceSuspectedResultInsidePeriod() = runBlocking {
        resetMtbSources()
        suspected(BASE, "TB Positive")
        diagnostic(BASE + 100_000, "TB Negative", "COMPLETED")
        assertEquals(listOf("TB Positive"), mtbResults(BASE, BASE + 10).map { it.mtbResult })
    }

    @Test fun suspectedSourceAlsoUsesLatestResultWithinSelectedPeriod() = runBlocking {
        resetMtbSources()
        suspected(BASE, "TB Positive")
        suspected(BASE + 100_000, "TB Negative")
        assertEquals(listOf("TB Positive"), mtbResults(BASE, BASE + 10).map { it.mtbResult })
        assertEquals(listOf("TB Negative"), mtbResults().map { it.mtbResult })
    }

    @Test fun laterPendingRowCannotEraseBoundedOutcomeOrResurrectAllTimeLegacyResult() = runBlocking {
        resetMtbSources()
        suspected(BASE, "TB Positive")
        diagnostic(BASE, "TB Positive", "COMPLETED")
        diagnostic(BASE + 100_000, null, "PENDING", null)
        assertEquals(listOf("TB Positive"), mtbResults(BASE, BASE + 10).map { it.mtbResult })
        assertTrue(mtbResults().isEmpty())
    }

    @Test fun negativeMtbResultGivesNoRifCountEvenWithARifValue() = runBlocking {
        resetMtbSources()
        diagnostic(BASE, "TB Negative", "COMPLETED", rif = "Rif Resistance Detected")
        val rows = mtbResults()
        assertEquals(1, rows.sumOf { it.count })
        assertEquals(0, rows.mtbPositiveOnly().sumOf { it.count })
    }

    @Test fun rifResultComesFromTheSameRowAsTheMtbResult() = runBlocking {
        resetMtbSources()
        suspected(BASE, "TB Positive", rif = "Non DR TB")
        assertEquals(listOf("Non DR TB"), mtbResults().map { it.rifResult })
        diagnostic(BASE + 1, "TB Positive", "COMPLETED", rif = "DR TB")
        assertEquals(listOf("DR TB"), mtbResults().map { it.rifResult })
        assertEquals(listOf(0), mtbResults().map { it.rifCategory() })
    }

    @Test fun closedInvalidIsReplacedByLatestSuccessfulResult() = runBlocking {
        resetMtbSources()
        diagnostic(BASE, "Invalid/Error", "CLOSED")
        assertEquals(listOf("Invalid/Error"), mtbResults().map { it.mtbResult })
        diagnostic(BASE + 1, "TB Negative", "COMPLETED")
        assertEquals(listOf("TB Negative"), mtbResults().map { it.mtbResult })
        assertEquals(1, mtbResults().sumOf { it.count })
    }

    private suspend fun seed() {
        for (index in 0 until 240) {
            val villageId = listOf(101, 102, 103)[index % 3]
            val ageYears = 3 + (index * 7) % 80
            db.benDao.upsert(
                BenRegCache(
                    beneficiaryId = FIRST_BEN_ID + index, isDeath = index % 13 == 0, reasonOfDeathId = 0,
                    placeOfDeathId = 0, ashaId = 1, isKid = ageYears < 15, isAdult = ageYears >= 15,
                    locationRecord = LocationRecord(
                        country = LocationEntity(1, "India"), state = LocationEntity(2, "State"),
                        district = LocationEntity(3, "District"), block = LocationEntity(4, "Block"),
                        village = LocationEntity(villageId, "Village $villageId")
                    ),
                    syncState = SyncState.SYNCED, isDraft = false,
                    gender = when (index % 5) { 0, 2 -> Gender.MALE; 1, 3 -> Gender.FEMALE; else -> Gender.TRANSGENDER },
                    dob = System.currentTimeMillis() - ageYears * MILLIS_PER_YEAR,
                    updatedDate = BASE + index * 1_000L,
                    isDeactivate = index % 29 == 0
                )
            )
        }
        val sql = db.openHelper.writableDatabase
        val results = listOf("POSITIVE", "TB Presumptive", "Normal", "MTB DETECTED", "TB Positive", "Negative",
            "Abnormal but not TB Presumptive", null)
        for (index in 0 until 240) {
            val benId = FIRST_BEN_ID + index
            val visit = BASE + index * 1_000L
            fun b(n: Int) = if (index % n == 0) 1 else 0
            fun r(shift: Int) = results[(index + shift) % results.size]?.let { "'$it'" } ?: "NULL"
            if (index % 2 == 0) sql.execSQL(
                """INSERT INTO TB_SCREENING (benId, visitDate, syncState, coughMoreThan2Weeks, bloodInSputum, feverMoreThan2Weeks,
                   lossOfWeight, nightSweats, riseOfFever, lossOfAppetite, familySufferingFromTB, contactWithTBPatient,
                   historyOfTBInLastFiveYrs, historyOfTb, takingAntiTBDrugs)
                   VALUES ($benId, $visit, 2, ${b(3)}, ${b(5)}, ${b(7)}, ${b(4)}, ${b(9)}, ${b(11)}, ${b(6)}, ${b(8)}, ${b(10)},
                   ${b(12)}, ${b(14)}, ${b(4)})"""
            )
            if (index % 3 == 0) sql.execSQL(
                """INSERT INTO TB_SUSPECTED (benId, visitDate, hasSymptoms, isConfirmed, syncState, isTBConfirmed, chestXRayResult,
                   nikshayId, isChestXRayDone, isSputumCollected, isNaatConducted, isLiquidCultureConducted)
                   VALUES ($benId, $visit, ${b(2)}, ${b(4)}, 2, ${b(5)}, ${r(0)}, ${if (index % 6 == 0) "'NK$index'" else "NULL"},
                   ${b(2)}, ${b(4)}, ${b(5)}, ${b(7)})"""
            )
            if (index % 4 == 0) sql.execSQL(
                """INSERT INTO TB_DIAGNOSTICS (benId, visitDate, isConfirmed, syncState, isTBConfirmed, chestXRayResult, isChestXRayDone,
                   isReferredForSputum, reasonForDenialSputum, isNaatConducted, naatResult, isLiquidCultureConducted,
                   liquidCultureResult, trueNatOrderStatus, xrayOrderStatus)
                   VALUES ($benId, $visit, ${b(8)}, 2, ${b(12)}, ${r(1)}, ${b(2)}, ${b(3)}, ${if (index % 5 == 0) "'Refused'" else "NULL"},
                   ${b(2)}, ${r(2)}, ${b(3)}, ${r(3)}, ${if (index % 3 == 0) "'COMPLETED'" else "'PENDING'"},
                   ${if (index % 2 == 0) "'COMPLETED'" else "NULL"})"""
            )
            // Pregnant (reproductive status 1) on some women; the beneficiary's Nikshay ID as the
            // app copies it from TB_SUSPECTED.
            if (index % 5 == 1 && index % 2 == 0) sql.execSQL("UPDATE BENEFICIARY SET gen_reproductiveStatusId = 1 WHERE beneficiaryId = $benId")
            if (index % 6 == 0) sql.execSQL("UPDATE BENEFICIARY SET nikshayId = 'NK$index' WHERE beneficiaryId = $benId")
            if (index % 11 == 0) sql.execSQL(
                """INSERT INTO TB_CONFIRMED_TREATMENT (benId, treatmentStartDate, reasonForDeath, syncState, createdAt, updatedAt)
                   VALUES ($benId, $visit, '', 2, $visit, $visit)"""
            )
        }
    }

    private companion object {
        const val FIRST_BEN_ID = 700_000L
        const val BASE = 1_700_000_000_000L
        const val MILLIS_PER_YEAR = 365L * 24 * 60 * 60 * 1000
    }
}
