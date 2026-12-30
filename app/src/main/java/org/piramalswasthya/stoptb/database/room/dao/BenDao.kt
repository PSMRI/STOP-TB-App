package org.piramalswasthya.stoptb.database.room.dao

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.model.*

data class VillageHeadcount(
    val population: Int = 0,
    val unscreened: Int = 0,
)

/** Tuberculosis screen card counts of one village ([BenCountQueries.villageTbCardCounts]). */
data class TbCardCounts(
    val screened: Int = 0,
    val presumptive: Int = 0,
    val confirmed: Int = 0,
    val att: Int = 0,
)

/** Referrals screen card counts of one village ([BenCountQueries.villageReferralCardCounts]). */
data class ReferralCardCounts(
    val xray: Int = 0,
    val trueNat: Int = 0,
    val hwc: Int = 0,
    val liquidCulture: Int = 0,
    val clinical: Int = 0,
)

/** Home counts of one village, from one pass over it ([BenCountQueries.villageBenCounts]). */
data class VillageBenCounts(
    val allBen: Int = 0,
    val nonHH: Int = 0,
    val population: Int = 0,
    val unscreened: Int = 0,
)

/**
 * Abnormal vitals / physical-sign predicate on BEN_VITALS (aliased `v`), shared by the
 * HWC-referral (source = 5) queries below. Kept as a `const val` so it stays a compile-time
 * constant usable inside Room `@Query` annotations.
 */
internal const val ABNORMAL_VITALS_CONDITION = """(
    (v.pulseRate IS NOT NULL AND v.pulseRate < 60)
    OR (v.pulseRate IS NOT NULL AND v.pulseRate > 90)
    OR (v.bpSystolic IS NOT NULL AND v.bpSystolic < 90)
    OR (v.bpSystolic IS NOT NULL AND v.bpSystolic >= 140)
    OR (v.bpDiastolic IS NOT NULL AND v.bpDiastolic < 60)
    OR (v.bpDiastolic IS NOT NULL AND v.bpDiastolic >= 90)
    OR (v.rbs IS NOT NULL AND v.rbs >= 100)
    OR (v.spo2 IS NOT NULL AND v.spo2 < 95)
    OR (v.haemoglobin IS NOT NULL AND v.haemoglobin <= 10)
    OR (v.pallorId = 1 OR UPPER(TRIM(IFNULL(v.pallor, ''))) IN ('PRESENT', 'YES'))
    OR (v.icterusId = 1 OR UPPER(TRIM(IFNULL(v.icterus, ''))) IN ('PRESENT', 'YES'))
    OR (v.cyanosisId = 1 OR UPPER(TRIM(IFNULL(v.cyanosis, ''))) IN ('PRESENT', 'YES'))
    OR (v.clubbingId = 1 OR UPPER(TRIM(IFNULL(v.clubbing, ''))) IN ('PRESENT', 'YES'))
    OR (v.lymphadenopathyId = 1 OR UPPER(TRIM(IFNULL(v.lymphadenopathy, ''))) IN ('PRESENT', 'YES'))
    OR (v.oedemaId = 1 OR UPPER(TRIM(IFNULL(v.oedema, ''))) IN ('PRESENT', 'YES'))
)"""

/**
 * Beneficiaries belonging on the Liquid Culture referral card (source = 8 queries and the
 * Referrals card count). The rule (suspected / diagnostics liquid culture conducted, or a
 * screening answer that recommends it) is TB_BEN_SUMMARY.lc, see TbBenSummarySql. If the
 * TB_SCREENING part changes, update the TB Screening post-submit popup logic that mirrors it.
 */
internal const val LIQUID_CULTURE_REFERRAL_CONDITION = """(
    benId IN (SELECT beneficiaryId FROM TB_BEN_SUMMARY WHERE lc = 1)
)"""

/**
 * STOP-964: saved height and weight give a BMI outside 5–99 (entered the wrong way round). Such
 * anthropometry doesn't count as filled, so the form opens for re-entry. Same BMI as
 * AnthropometryViewModel.calculateBmi, same range as AnthropometryFragment.
 */
internal const val ANTHROPOMETRY_BMI_OUT_OF_RANGE = """(
    IFNULL(height, 0) > 0 AND IFNULL(weight, 0) > 0
    AND ROUND(weight * 10000.0 / (height * height), 1) NOT BETWEEN 5 AND 99
)"""

@Dao
interface BenDao :
    BenSearchQueries,
    BenCountQueries,
    BenSyncQueries,
    BenTbListQueries,
    BenHouseholdQueries,
    BenScreeningListQueries {

    /**
     * Insert, or update in place when the beneficiary already exists (PR 7.1). This was
     * @Insert(REPLACE), which for an existing row is DELETE + INSERT: every table referencing
     * BENEFICIARY with ON DELETE CASCADE (TB screening/suspected/diagnostics/confirmed, vitals,
     * OPD, CBAC, ...) lost that beneficiary's rows - e.g. editing a child in NewChildBenViewModel.
     * BENEFICIARY's only unique key is the primary key, so the stored row is the same as before.
     */
    @Upsert
    suspend fun upsert(vararg ben: BenRegCache)

    @Update
    suspend fun updateBen(ben: BenRegCache)

    // No-op when unchanged, so BENEFICIARY observers aren't invalidated. Leaves syncState alone.
    @Query("UPDATE BENEFICIARY SET nikshayId = :nikshayId WHERE beneficiaryId = :benId AND IFNULL(nikshayId, '') != :nikshayId")
    suspend fun updateNikshayId(benId: Long, nikshayId: String): Int

    // Token number from the beneficiary's latest X-ray order (changes feed). Same no-op-when-unchanged
    // rule as updateNikshayId; leaves syncState alone, as the token is server data.
    @Query("UPDATE BENEFICIARY SET tokenId = :tokenId WHERE beneficiaryId = :benId AND IFNULL(tokenId, 0) != :tokenId")
    suspend fun updateTokenId(benId: Long, tokenId: Long): Int

    @Query("SELECT tokenId FROM BENEFICIARY WHERE beneficiaryId = :benId")
    fun getTokenIdFlow(benId: Long): Flow<Long?>

    // Fills a missing beneficiary Nikshay ID from the latest TB diagnostics, else TB suspected, record.
    // Same rule as TBRepo.linkNikshayIdToBen: trimmed, blank and "N/A" skipped.
    @Query("""
        UPDATE BENEFICIARY SET nikshayId = COALESCE(
            (SELECT TRIM(d.nikshayId) FROM TB_DIAGNOSTICS d
                WHERE d.benId = BENEFICIARY.beneficiaryId AND UPPER(TRIM(IFNULL(d.nikshayId, ''))) NOT IN ('', 'N/A')
                ORDER BY d.visitDate DESC, d.id DESC LIMIT 1),
            (SELECT TRIM(s.nikshayId) FROM TB_SUSPECTED s
                WHERE s.benId = BENEFICIARY.beneficiaryId AND UPPER(TRIM(IFNULL(s.nikshayId, ''))) NOT IN ('', 'N/A')
                ORDER BY s.visitDate DESC, s.id DESC LIMIT 1)
        )
        WHERE UPPER(TRIM(IFNULL(nikshayId, ''))) IN ('', 'N/A')
        AND (
            EXISTS (SELECT 1 FROM TB_DIAGNOSTICS d WHERE d.benId = BENEFICIARY.beneficiaryId AND UPPER(TRIM(IFNULL(d.nikshayId, ''))) NOT IN ('', 'N/A'))
            OR EXISTS (SELECT 1 FROM TB_SUSPECTED s WHERE s.benId = BENEFICIARY.beneficiaryId AND UPPER(TRIM(IFNULL(s.nikshayId, ''))) NOT IN ('', 'N/A'))
        )
    """)
    suspend fun backfillNikshayIdFromTbRecords(): Int

    /**
     * Gives members the household's village / Pincode / Residential Area and marks only the members
     * that actually changed for upload. A member without its own GPS is sent with the household's GPS,
     * so it also counts as changed when [householdGpsChanged]. Members still waiting for server registration stay 'N'.
     * Returns how many members changed.
     */
    @Query("""UPDATE BENEFICIARY SET loc_village_id = :villageId, loc_village_name = :villageName,
        loc_village_nameHindi = :villageNameHindi, loc_village_nameAssamese = :villageNameAssamese,
        pinCode = :pinCode, residentialAreaId = :residentialAreaId, residentialArea = :residentialArea,
        syncState = :unsynced,
        serverUpdatedStatus = CASE WHEN processed = 'N' THEN serverUpdatedStatus ELSE 2 END,
        processed = CASE WHEN processed = 'N' THEN 'N' ELSE 'U' END
        WHERE householdId = :householdId AND (loc_village_id IS NOT :villageId
            OR pinCode IS NOT :pinCode OR residentialAreaId IS NOT :residentialAreaId
            OR residentialArea IS NOT :residentialArea
            OR (:householdGpsChanged AND gpsLatitude IS NULL))""")
    suspend fun updateChangedHouseholdMembersLocation(
        householdId: Long,
        villageId: Int,
        villageName: String,
        villageNameHindi: String?,
        villageNameAssamese: String?,
        pinCode: String?,
        residentialAreaId: Int,
        residentialArea: String?,
        householdGpsChanged: Boolean,
        unsynced: SyncState = SyncState.UNSYNCED
    ): Int

    @Query("UPDATE  BENEFICIARY SET isSpouseAdded = 1 , syncState = :unsynced ,processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND familyHeadRelationPosition = 19")
    suspend fun updateHofSpouseAdded(
        householdId: Long,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET isChildrenAdded = 1 , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND beneficiaryId = :benId"
    )
    suspend fun updateBeneficiaryChildrenAdded(
        householdId: Long,
        benId: Long,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET fatherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND fatherName = :parentName AND (familyHeadRelationPosition = 9 OR familyHeadRelationPosition = 10)"
    )
    suspend fun updateFatherInChildren(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET motherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND motherName = :parentName AND (familyHeadRelationPosition = 9 OR familyHeadRelationPosition = 10)"
    )
    suspend fun updateMotherInChildren(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_spouseName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE gen_maritalStatusId = 2 AND householdId = :householdId AND gen_spouseName = :spouseName AND (familyHeadRelationPosition = 5 OR familyHeadRelationPosition = 6)"
    )
    suspend fun updateSpouseOfHoF(
        benName: String,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_marriageDate = :marriageDate , gen_ageAtMarriage = :ageAtMarriage, syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateMarriageAgeOfWife(
        marriageDate: Long,
        ageAtMarriage: Int,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_marriageDate = :marriageDate , gen_ageAtMarriage = :ageAtMarriage, syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateMarriageAgeOfHusband(
        marriageDate: Long,
        ageAtMarriage: Int,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET gen_spouseName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE gen_maritalStatusId = 2 AND householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateSpouse(
        benName: String,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET fatherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND fatherName = :parentName"
    )
    suspend fun updateFather(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET motherName = :benName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND motherName = :parentName"
    )
    suspend fun updateMother(
        benName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET firstName = :babyName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND motherName = :parentName AND age < 1"
    )
    suspend fun updateBabyName(
        babyName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET lastName = :lastName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE gen_maritalStatusId = 2 AND householdId = :householdId AND gen_spouseName = :spouseName"
    )
    suspend fun updateSpouseLastName(
        lastName: String,
        householdId: Long,
        spouseName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query(
        "UPDATE BENEFICIARY " +
                "SET lastName = :lastName , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND fatherName = :parentName"
    )
    suspend fun updateChildrenLastName(
        lastName: String,
        householdId: Long,
        parentName: String,
        unsynced: SyncState,
        proccess: String,
        updateStatus: Int
    )

    @Query("UPDATE  BENEFICIARY SET isSpouseAdded = 1 , syncState = :unsynced , processed = :proccess , serverUpdatedStatus =:updateStatus WHERE householdId = :householdId AND beneficiaryId = :benId")
    suspend fun updateBeneficiarySpouseAdded(householdId: Long,benId: Long, unsynced: SyncState,  proccess: String,
                                             updateStatus: Int)

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND isDeactivate = 0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBen(selectedVillage: Int): Flow<List<BenBasicCache>>


    // Not filtered by village: the ben list can show other-village beneficiaries (block search),
        // and TB Screening status isn't village-filtered either.
        @Query("""
            SELECT beneficiaryId FROM BENEFICIARY
            WHERE isDeactivate = 0
            AND isDraft = 0
            AND (
                height IS NOT NULL
                OR weight IS NOT NULL
                OR bmi IS NOT NULL
                OR temperature IS NOT NULL
            )
            AND NOT $ANTHROPOMETRY_BMI_OUT_OF_RANGE
        """)


    fun getAnthropometryFilledBenIds(): Flow<List<Long>>

    /** PR 6: [getAnthropometryFilledBenIds] for the rows a paged list has loaded. */
    @Query("""
        SELECT beneficiaryId FROM BENEFICIARY
        WHERE beneficiaryId IN (:benIds) AND isDeactivate = 0 AND isDraft = 0
        AND (height IS NOT NULL OR weight IS NOT NULL OR bmi IS NOT NULL OR temperature IS NOT NULL)
        AND NOT $ANTHROPOMETRY_BMI_OUT_OF_RANGE
    """)
    fun getAnthropometryFilledBenIdsIn(benIds: Collection<Long>): Flow<List<Long>>

    /** [getAnthropometryFilledBenIds] for one beneficiary. */
    @Query("""
        SELECT EXISTS(SELECT 1 FROM BENEFICIARY
        WHERE beneficiaryId = :benId AND isDeactivate = 0 AND isDraft = 0
        AND (height IS NOT NULL OR weight IS NOT NULL OR bmi IS NOT NULL OR temperature IS NOT NULL)
        AND NOT $ANTHROPOMETRY_BMI_OUT_OF_RANGE)
    """)
    fun isAnthropometryFilled(benId: Long): Flow<Boolean>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND abhaId IS NOT NULL AND isDeactivate = 0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBenWithAbha(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND abhaId IS NULL and isDeactivate=0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBenWithoutAbha(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND rchId IS NOT NULL AND rchId != '' AND isDeactivate = 0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBenWithRch(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage AND  isDeactivate = 0 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBenAboveThirty(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE villageId = :selectedVillage AND isDeactivate=0 AND gender = 'Female' AND isDeath = 0 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49 AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2) ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBenWARA(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE where villageId = :selectedVillage and gender = :gender and isDeactivate=0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllBenGender(selectedVillage: Int, gender: String): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BENEFICIARY WHERE beneficiaryId =:benId AND householdId = :hhId LIMIT 1")
    suspend fun getBen(hhId: Long, benId: Long): BenRegCache?

    @Query("SELECT * FROM BENEFICIARY WHERE beneficiaryId =:benId LIMIT 1")
    suspend fun getBen(benId: Long): BenRegCache?

    @Query("SELECT * FROM BENEFICIARY WHERE benRegId = :benRegId LIMIT 1")
    suspend fun getBenByRegId(benRegId: Long): BenRegCache?

    /**
     * Resolves a whole chunk of server benRegIds to local beneficiaryIds in one statement.
     * [getBenByRegId] scans the beneficiary table for a single id because benRegId is not
     * indexed, so a pull calling it per record scans the table once per record.
     */
    @Query("SELECT benRegId, beneficiaryId FROM BENEFICIARY WHERE benRegId IN (:benRegIds)")
    suspend fun getBenIdsByRegIds(benRegIds: List<Long>): List<org.piramalswasthya.stoptb.model.BenRegIdMapping>

    /**
     * Which of [benIds] exist as local beneficiaryIds. Callers that resolve a server id first
     * by benRegId and then fall back to treating it as a local beneficiaryId use this for the
     * fallback leg, so the fallback is one statement per chunk rather than one per id.
     */
    @Query("SELECT beneficiaryId FROM BENEFICIARY WHERE beneficiaryId IN (:benIds)")
    suspend fun getExistingBenIds(benIds: List<Long>): List<Long>

    @Query("SELECT beneficiaryId FROM BENEFICIARY WHERE loc_village_id = :selectedVillage AND isDeactivate = 0 AND isDraft = 0")
    suspend fun getActiveBeneficiaryIds(selectedVillage: Int): List<Long>

    @Query("SELECT EXISTS(SELECT 1 FROM BENEFICIARY WHERE beneficiaryId = :benId AND isDeath = 1)")
    suspend fun isBenDead(benId: Long): Boolean

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE benId = :benId LIMIT 1")
    suspend fun getBenById(benId: Long): BenBasicCache?

    @Query("select min(beneficiaryId) from beneficiary")
    suspend fun getMinBenId(): Long?

    // syncState IN (0, 1) is syncState != SYNCED; written so it uses ind_ben_sync_processed
    // (+isDraft keeps SQLite off the isDraft index, which scans every row: 1M DB 1.6 s -> 4 ms).
    @Query("UPDATE BENEFICIARY SET processed = 'N', syncState = 0 WHERE +isDraft = 0 AND syncState IN (0, 1) AND (beneficiaryId <= 0 OR benRegId <= 0)")
    suspend fun requeueTempBeneficiariesForRegistration()
}
