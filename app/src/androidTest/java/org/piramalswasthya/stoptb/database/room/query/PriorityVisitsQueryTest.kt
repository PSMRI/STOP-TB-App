package org.piramalswasthya.stoptb.database.room.query

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.piramalswasthya.stoptb.database.room.BenSearchSql
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.TbBenSummarySql
import org.piramalswasthya.stoptb.database.room.dao.PriorityVisitSql
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.model.HouseholdAmenities
import org.piramalswasthya.stoptb.model.HouseholdCache
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.PriorityVisitRow
import java.util.Calendar

/** Pending List: Priority Visits (STOP-921). Test names carry the ticket's acceptance criteria. */
@RunWith(AndroidJUnit4::class)
class PriorityVisitsQueryTest {

    private lateinit var db: InAppDb

    @Before
    fun createDb() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), InAppDb::class.java)
            .addCallback(TbBenSummarySql.CALLBACK).allowMainThreadQueries().build()
    }

    @After
    fun closeDb() = db.close()

    private val sql get() = db.openHelper.writableDatabase

    private val location = LocationRecord(
        country = LocationEntity(1, "India"), state = LocationEntity(2, "State"),
        district = LocationEntity(3, "District"), block = LocationEntity(4, "Block"),
        village = LocationEntity(VILLAGE, "Village")
    )

    private fun born(years: Int, plusDays: Int = 0): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, plusDays)
        add(Calendar.YEAR, -years)
    }.timeInMillis

    private fun household(id: Long, fuelId: Int = LPG) = runBlocking {
        db.householdDao.upsert(
            HouseholdCache(
                householdId = id, ashaId = 1, amenities = HouseholdAmenities(fuelUsedId = fuelId),
                locationRecord = location, processed = "P", isDraft = false
            )
        )
    }

    private fun ben(id: Long, hhId: Long?, dob: Long = born(30), name: String = "Ben$id", nonHH: Boolean = false) = runBlocking {
        db.benDao.upsert(
            BenRegCache(
                beneficiaryId = id, householdId = hhId, isDeath = false, reasonOfDeathId = 0, placeOfDeathId = 0,
                ashaId = 1, isKid = false, isAdult = true, locationRecord = location,
                syncState = SyncState.SYNCED, isDraft = false, gender = Gender.FEMALE, dob = dob, isDeactivate = false,
                isNonHH = nonHH
            ).apply { firstName = name }
        )
    }

    private fun screening(id: Long) =
        sql.execSQL("INSERT INTO TB_SCREENING (benId, visitDate, syncState) VALUES ($id, 1000, 2)")

    private fun diagnostics(id: Long, column: String, value: String) =
        sql.execSQL("INSERT INTO TB_DIAGNOSTICS (benId, visitDate, syncState, isConfirmed, $column) VALUES ($id, 1000, 2, 0, '$value')")

    private fun confirm(id: Long) = diagnostics(id, "naatResult", "MTB Detected")

    /** A Contact Follow-Up answer to "Status of Clinical Screening". */
    private fun followUp(id: Long, optionId: Int, status: String = "SUBMITTED") {
        val t = "createdAt, updatedAt"
        sql.execSQL("INSERT OR IGNORE INTO t_dynamic_form (formId, formUuid, formName, formType, followUpDelayDays, $t) VALUES (1, 'CFU', 'CFU', 'CONTACT_FOLLOW_UP', 15, 0, 0)")
        sql.execSQL("INSERT OR IGNORE INTO t_form_version (versionId, formId, versionNumber, isActive, $t) VALUES (1, 1, 1, 1, 0, 0)")
        sql.execSQL("INSERT OR IGNORE INTO t_form_section (sectionId, versionId, sectionName, sectionOrder, sectionPhase, isEditable, hasSubmitButton, $t) VALUES (1, 1, 'S', 1, 'PRE_SUBMIT', 0, 0, 0, 0)")
        sql.execSQL(
            "INSERT OR IGNORE INTO t_section_question (questionId, sectionId, questionText, questionType, questionOrder, isRequired, questionUuid, allowMultiple," +
                " containsPii, visibleByDefault, requiresBackFill, editableAfterSubmit, autoPopulated, $t)" +
                " VALUES (1, 1, 'Q', 'RADIO', 1, 1, 'CFU_CLINICAL_SCREENING_STATUS', 0, 0, 1, 0, 0, 0, 0, 0)"
        )
        listOf("RECOMMEND_FOR_ATT", "RECOMMEND_FOR_TPT", "TPT_NOT_RECOMMENDED").forEachIndexed { index, value ->
            sql.execSQL("INSERT OR IGNORE INTO t_question_option (optionId, questionId, optionText, optionValue, optionOrder, isExclusive, $t) VALUES (${index + 1}, 1, 'O', '$value', $index, 0, 0, 0)")
        }
        sql.execSQL("INSERT INTO t_form_response (responseId, beneficiaryId, formVersionId, status, syncStatus, isHistorySnapshot, $t) VALUES ($id, $id, 1, '$status', 'SYNCED', 0, 0, 0)")
        sql.execSQL("INSERT INTO t_section_response (sectionResponseId, formResponseId, sectionId, $t) VALUES ($id, $id, 1, 0, 0)")
        sql.execSQL("INSERT INTO t_question_response (sectionResponseId, questionId, optionId, $t) VALUES ($id, 1, $optionId, 0, 0)")
    }

    private fun list(category: String = "", query: String = "", limit: Int = 100, offset: Int = 0): List<Long> = runBlocking {
        db.benDao.priorityVisitsPage(listOf(VILLAGE), 0, query, BenSearchSql.toFtsQuery(query), category, limit, offset).map { it.benId }
    }

    private fun tags(id: Long): PriorityVisitRow? = runBlocking {
        db.tbDao.getPriorityVisitRowsIn(listOf(id)).first().firstOrNull()
    }

    private fun assertTags(id: Long, hhc: Boolean = false, age60: Boolean = false, indoorAir: Boolean = false) {
        val row = tags(id)
        assertEquals("hhc", hhc, row?.hhc ?: false)
        assertEquals("age60", age60, row?.age60 ?: false)
        assertEquals("indoorAir", indoorAir, row?.indoorAir ?: false)
        assertEquals("listed", hhc || age60 || indoorAir, id in list())
    }

    /** The card count must equal the list whatever the data. */
    private fun assertCountMatchesList() = runBlocking {
        assertEquals(list().size, db.benDao.villagePendingCardCounts(VILLAGE).priorityVisits)
    }

    @Test
    fun ac01_02_09_membersOfAConfirmedCaseAreListedButNotTheCase() {
        household(1); ben(1, 1); ben(2, 1); household(2); ben(3, 2)
        assertTags(2)
        confirm(1)
        assertTags(1)
        assertTags(2, hhc = true)
        assertTags(3)
        // Contact Follow-Up "Recommend for ATT" sets the confirmed flag on TB_SUSPECTED.
        ben(4, 2)
        sql.execSQL("INSERT INTO TB_SUSPECTED (benId, visitDate, syncState, hasSymptoms, isConfirmed, isTBConfirmed) VALUES (3, 1000, 2, 0, 1, 1)")
        assertTags(4, hhc = true)
        assertCountMatchesList()
        confirm(2)
        assertTags(2)
    }

    @Test
    fun ac03_04_ageCountsFromTheSixtiethBirthday() {
        household(1)
        ben(1, 1, dob = born(60)); ben(2, 1, dob = born(60, plusDays = 1)); ben(3, 1, dob = born(75))
        assertTags(1, age60 = true)
        assertTags(2)
        assertTags(3, age60 = true)
    }

    @Test
    fun ac05_06_24_onlySmokeFuelsCount() {
        for (fuel in 1..10) { household(fuel.toLong(), fuel); ben(fuel.toLong(), fuel.toLong()) }
        assertEquals(setOf(1L, 2L, 3L, 4L), list().toSet())
        household(1, LPG)
        assertTags(1)
        assertCountMatchesList()
    }

    @Test
    fun ac07_12_oneRowPerPersonInPriorityOrder() {
        household(1, FIREWOOD)
        ben(1, 1); confirm(1)
        ben(2, 1, dob = born(70), name = "Zed"); ben(3, 1, dob = born(3), name = "Young"); ben(4, 1, name = "Asha")
        household(2, FIREWOOD)
        ben(5, 2, dob = born(65), name = "Old"); ben(6, 2, name = "Air")
        assertTags(2, hhc = true, age60 = true, indoorAir = true)
        assertEquals(listOf(3L, 4L, 2L, 5L, 6L), list())
        assertEquals("paging keeps the order", list(), list(limit = 2) + list(limit = 2, offset = 2) + list(limit = 2, offset = 4))
        assertCountMatchesList()
    }

    @Test
    fun ac08_deceasedIsRemoved() {
        household(1); ben(1, 1, dob = born(70))
        assertTags(1, age60 = true)
        sql.execSQL("UPDATE BENEFICIARY SET isDeath = 1 WHERE beneficiaryId = 1")
        assertFalse(1L in list())
        assertCountMatchesList()
    }

    @Test
    fun ac10_nonHouseholdQualifiesOnAgeOnly() {
        household(1, FIREWOOD); ben(1, 1); confirm(1)
        ben(2, 1, dob = born(70), nonHH = true); ben(3, 1, nonHH = true); ben(4, null, dob = born(70), nonHH = true)
        assertTags(2, age60 = true)
        assertTags(3)
        assertTags(4, age60 = true)
    }

    @Test
    fun ac11_filterAndSearch() {
        household(1, FIREWOOD); ben(1, 1); confirm(1); ben(2, 1, name = "Meena")
        household(2, FIREWOOD); ben(3, 2, dob = born(65), name = "Kamla"); ben(4, 2, name = "Ravi")
        assertEquals(listOf(2L), list(PriorityVisitSql.CATEGORY_HHC))
        assertEquals(listOf(3L), list(PriorityVisitSql.CATEGORY_AGE_60))
        assertEquals(listOf(2L, 3L, 4L), list(PriorityVisitSql.CATEGORY_INDOOR_AIR))
        assertEquals(listOf(3L), list(query = "kaml"))
        assertTrue(list(PriorityVisitSql.CATEGORY_HHC, query = "kaml").isEmpty())
    }

    @Test
    fun ac13_21_22_visitClosesOnScreeningAndFinalXray() {
        household(1, FIREWOOD); ben(1, 1, dob = born(70))
        screening(1)
        assertTags(1, age60 = true, indoorAir = true)
        diagnostics(1, "chestXRayResult", "Normal")
        assertTags(1)
        // X-ray alone is not enough.
        ben(2, 1, dob = born(70)); diagnostics(2, "chestXRayResult", "Normal")
        assertTags(2, age60 = true, indoorAir = true)
        // A result on the legacy TB_SUSPECTED record counts too.
        ben(3, 1); screening(3)
        sql.execSQL("INSERT INTO TB_SUSPECTED (benId, visitDate, syncState, hasSymptoms, isConfirmed, chestXRayResult) VALUES (3, 1000, 2, 0, 0, 'Normal')")
        assertTags(3)
        assertCountMatchesList()
    }

    @Test
    fun ac14_15_householdContactClosesOnASubmittedTptDecision() {
        household(1, FIREWOOD); ben(1, 1); confirm(1)
        ben(2, 1); screening(2); diagnostics(2, "chestXRayResult", "Normal")
        assertTags(2, hhc = true)
        ben(3, 1); followUp(3, RECOMMEND_TPT, status = "DRAFT")
        assertTags(3, hhc = true, indoorAir = true)
        sql.execSQL("UPDATE t_form_response SET status = 'SUBMITTED' WHERE beneficiaryId = 3")
        assertTags(3, indoorAir = true)
        followUp(2, NOT_RECOMMENDED)
        assertTags(2)
        assertCountMatchesList()
    }

    @Test
    fun ac17_pregnantNeedsNaatNotXray() {
        household(1, FIREWOOD); ben(1, 1)
        sql.execSQL("UPDATE BENEFICIARY SET gen_reproductiveStatusId = 1 WHERE beneficiaryId = 1")
        screening(1); diagnostics(1, "chestXRayResult", "Normal")
        assertTags(1, indoorAir = true)
        sql.execSQL("UPDATE TB_DIAGNOSTICS SET naatResult = 'Invalid' WHERE benId = 1")
        assertTags(1, indoorAir = true)
        assertTrue(tags(1)!!.testInvalid)
        sql.execSQL("UPDATE TB_DIAGNOSTICS SET naatResult = 'MTB Not Detected' WHERE benId = 1")
        assertTags(1)
    }

    @Test
    fun ac18_19_onlyPatientRefusedCountsAsDone() {
        household(1, FIREWOOD)
        ben(1, 1); screening(1); diagnostics(1, "reasonNotConductedChestXray", "Patient refused")
        ben(2, 1); screening(2); diagnostics(2, "reasonForDenialChestXray", "Fear/anxiety|Patient refused")
        ben(3, 1); screening(3); diagnostics(3, "reasonNotConductedChestXray", "Patient absent")
        ben(4, 1); screening(4); diagnostics(4, "reasonNotConductedChestXray", "Other")
        sql.execSQL("UPDATE TB_DIAGNOSTICS SET reasonNotConductedChestXrayOther = 'Van late' WHERE benId = 4")
        assertTags(1)
        assertTags(2)
        assertTags(3, indoorAir = true)
        assertEquals("Patient absent", tags(3)!!.xrayReason)
        assertEquals("Other (Van late)", tags(4)!!.xrayReason)
    }

    @Test
    fun ac20_aiInvalidStaysOpen() {
        household(1, FIREWOOD); ben(1, 1); screening(1); diagnostics(1, "chestXRayResult", "AI Invalid Result")
        assertTags(1, indoorAir = true)
        assertTrue(tags(1)!!.testInvalid)
        assertNull(tags(1)!!.xrayReason)
    }

    @Test
    fun ac24_correctedIndexResultRemovesTheTag() {
        household(1); ben(1, 1); confirm(1); ben(2, 1)
        assertTags(2, hhc = true)
        sql.execSQL("UPDATE TB_DIAGNOSTICS SET naatResult = 'MTB Not Detected' WHERE benId = 1")
        assertTags(2)
    }

    private companion object {
        const val VILLAGE = 101
        const val FIREWOOD = 1
        const val LPG = 6
        const val RECOMMEND_TPT = 2
        const val NOT_RECOMMENDED = 3
    }
}
