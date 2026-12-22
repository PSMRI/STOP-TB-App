package org.piramalswasthya.stoptb.database.room.dao


import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.stoptb.model.HouseholdBasicCache
import org.piramalswasthya.stoptb.model.HouseholdCache

@Dao
interface HouseholdDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(vararg household: HouseholdCache)

    @Update
    suspend fun update(household: HouseholdCache)

    @Query("SELECT * FROM HOUSEHOLD WHERE isDraft = 1 LIMIT 1")
    suspend fun getDraftHousehold(): HouseholdCache?

    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage and ifnull(h.isDoorLocked, 0) = 0 group by h.householdId")
    fun getAllHouseholdWithNumMembers(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    /**
     * PR 6: All Household, paged. Same rows as [getAllHouseholdWithNumMembers]; the search (ID,
     * head's full name, head's phone) and the sort (active first, newest first) the screen ran
     * in Kotlin over the whole list now run here. `query` lowercased, '' = all. The household
     * id tie-break keeps the order the list had from the GROUP BY. [doorLocked] picks the
     * door-locked list (isDoorLocked = 1) instead of the main one.
     */
    @Query("""
        SELECT h.*, COUNT(b.householdId) AS numMembers FROM HOUSEHOLD AS h
        LEFT OUTER JOIN BENEFICIARY b ON b.householdId = h.householdId
        WHERE h.isDraft = 0 AND h.loc_village_Id = :selectedVillage
        AND (CASE WHEN :doorLocked THEN h.isDoorLocked = 1 ELSE IFNULL(h.isDoorLocked, 0) = 0 END)
        AND (:query = ''
            OR CAST(h.householdId AS TEXT) LIKE '%' || :query || '%'
            OR (IFNULL(h.fam_familyHeadName, '') || ' ' || IFNULL(h.fam_familyName, '')) LIKE '%' || :query || '%'
            OR CAST(h.fam_familyHeadPhoneNo AS TEXT) LIKE '%' || :query || '%')
        AND h.householdId NOT IN (:excludeIds)
        GROUP BY h.householdId
        ORDER BY h.isDeactivate ASC, h.createdTimeStamp DESC, h.householdId ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getHouseholdsWithNumMembersPage(selectedVillage: Int, doorLocked: Boolean, query: String, limit: Int, offset: Int, excludeIds: List<Long> = emptyList()): List<HouseholdBasicCache>

    /**
     * Exact matches of a broad household search: `query` (lowercased) is a whole word, or whole
     * words, of the head's full name, or the full household ID or head's phone number.
     */
    @Query("""
        SELECT h.*, COUNT(b.householdId) AS numMembers FROM HOUSEHOLD AS h
        LEFT OUTER JOIN BENEFICIARY b ON b.householdId = h.householdId
        WHERE h.isDraft = 0 AND h.loc_village_Id = :selectedVillage
        AND (CASE WHEN :doorLocked THEN h.isDoorLocked = 1 ELSE IFNULL(h.isDoorLocked, 0) = 0 END)
        AND ((' ' || LOWER(TRIM(IFNULL(h.fam_familyHeadName, '') || ' ' || IFNULL(h.fam_familyName, ''))) || ' ') LIKE '% ' || :query || ' %'
            OR CAST(h.householdId AS TEXT) = :query
            OR CAST(h.fam_familyHeadPhoneNo AS TEXT) = :query)
        GROUP BY h.householdId
        ORDER BY h.isDeactivate ASC, h.createdTimeStamp DESC, h.householdId ASC
        LIMIT :limit
    """)
    suspend fun getHouseholdExactMatches(selectedVillage: Int, doorLocked: Boolean, query: String, limit: Int): List<HouseholdBasicCache>

    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage and h.isDoorLocked = 1 group by h.householdId")
    fun getDoorLockHouseholds(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    @Query("SELECT h.*, count(b.householdId) as numMembers FROM HOUSEHOLD as h left outer join BENEFICIARY b on b.householdId = h.householdId WHERE h.isDraft = 0 and h.loc_village_Id = :selectedVillage AND h.registrationType = 'Yes' and ifnull(h.isDoorLocked, 0) = 0 group by h.householdId")
    fun getAllHouseholdForAshaFamilyMembers(selectedVillage: Int): Flow<List<HouseholdBasicCache>>

    @Query("SELECT COUNT(*) FROM HOUSEHOLD WHERE isDraft = 0 and loc_village_Id = :selectedVillage and isDeactivate =0 and ifnull(isDoorLocked, 0) = 0")
    fun getAllHouseholdsCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT COUNT(*) FROM HOUSEHOLD WHERE isDraft = 0 and loc_village_Id = :selectedVillage and isDeactivate = 0 and isDoorLocked = 1")
    fun getDoorLockHouseholdsCount(selectedVillage: Int): Flow<Int>

    @Query("SELECT * FROM HOUSEHOLD WHERE householdId =:hhId LIMIT 1")
    suspend fun getHousehold(hhId: Long): HouseholdCache?

    @Query("DELETE  FROM HOUSEHOLD WHERE isDraft=1")
    suspend fun deleteDraftHousehold()

    /**
     * Marks a household synced only if it is unchanged since it was read for upload
     * ([uploadedUpdatedTimeStamp]); an edit saved while the upload was in flight stays pending.
     * Returns 1 if marked, 0 if not.
     */
    @Query("UPDATE HOUSEHOLD SET processed = 'P' WHERE householdId = :hhId AND updatedTimeStamp IS :uploadedUpdatedTimeStamp")
    suspend fun householdSyncedWithServer(hhId: Long, uploadedUpdatedTimeStamp: Long?): Int

    @Query("UPDATE HOUSEHOLD SET householdId  = :newId WHERE householdId = :oldId ")
    suspend fun substituteHouseholdId(oldId: Long, newId: Long)

    @Query("SELECT * FROM household WHERE isDraft = 0 AND processed IN ('N', 'U') AND ifnull(isDoorLocked, 0) = 0")
    suspend fun getAllUnprocessedHousehold(): List<HouseholdCache>

}