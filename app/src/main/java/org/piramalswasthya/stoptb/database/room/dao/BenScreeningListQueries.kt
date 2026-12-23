package org.piramalswasthya.stoptb.database.room.dao

import androidx.lifecycle.LiveData
import androidx.paging.PagingSource
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.model.*

/**
 * Disease screening, NCD, immunization and other programme lists.
 *
 * Part of [BenDao] (which extends this interface); split out only to keep the DAO
 * readable. Room generates these queries as part of BenDao_Impl - SQL and callers unchanged.
 */
interface BenScreeningListQueries {

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN :min and :max and reproductiveStatusId = 1  and villageId=:selectedVillage ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllEligibleCoupleList(
        selectedVillage: Int,
        min: Int = Konstants.minAgeForEligibleCouple, max: Int = Konstants.maxAgeForEligibleCouple
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE isKid = 1 or reproductiveStatusId in (2, 3) and villageId=:selectedVillage and  isDeactivate=0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllImmunizationDueList(selectedVillage: Int): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE hrpStatus = 1 and villageId=:selectedVillage and  isDeactivate=0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllHrpCasesList(selectedVillage: Int): Flow<List<BenBasicCache>>
    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE  CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER)<=:max and villageId=:selectedVillage ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllChildrenImmunizationList(
        selectedVillage: Int, max: Int = Konstants.maxAgeForAdolescentlist
    ): Flow<List<BenBasicCache>>

    @Query("SELECT * FROM BEN_BASIC_CACHE WHERE reproductiveStatusId = 4 and villageId=:selectedVillage and  isDeactivate=0 ORDER BY BEN_BASIC_CACHE.updatedDate DESC")
    fun getAllMotherImmunizationList(selectedVillage: Int): Flow<List<BenBasicCache>>


    @Query("select * from BEN_BASIC_CACHE b inner join tb_screening t on  b.benId = t.benId where villageId = :villageId and (t.bloodInSputum =1 or t.coughMoreThan2Weeks = 1 or feverMoreThan2Weeks = 1 or nightSweats = 1 or lossOfWeight = 1 or historyOfTb = 1) ORDER BY b.updatedDate DESC")
    fun getScreeningList(villageId: Int): Flow<List<BenBasicCache>>

    @Query("""
        SELECT * FROM BEN_BASIC_CACHE
        WHERE villageId = :selectedVillage AND isDeactivate = 0 AND screeningStatus = 'UNSCREENED'
        ORDER BY BEN_BASIC_CACHE.updatedDate DESC
    """)
    fun getUnscreenedList(selectedVillage: Int): Flow<List<BenBasicCache>>

    /**
     * PR 6: the Unscreened screen, paged. Same rows as [getUnscreenedList] minus beneficiaries
     * with a TB screening row (the screen dropped those in Kotlin against a whole-table id list),
     * searched in SQL on ID, full name and mobile as before; `query` lowercased, '' = all.
     */
    @Query("""
        SELECT * FROM BEN_BASIC_CACHE b
        WHERE b.villageId = :selectedVillage AND b.isDeactivate = 0 AND b.screeningStatus = 'UNSCREENED'
        AND NOT EXISTS (SELECT 1 FROM TB_SCREENING s WHERE s.benId = b.benId)
        AND (:query = ''
            OR CAST(b.benId AS TEXT) LIKE '%' || :query || '%'
            OR (IFNULL(b.benName, '') || ' ' || IFNULL(b.benSurname, '')) LIKE '%' || :query || '%'
            OR CAST(b.mobileNo AS TEXT) LIKE '%' || :query || '%')
        ORDER BY b.updatedDate DESC, b.benId DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getUnscreenedPage(selectedVillage: Int, query: String, limit: Int, offset: Int): List<BenBasicCache>

    /** A narrow search, first part: the members the search index matches (see BenTbListQueries.INDEX_MATCHES). */
    @Query("""
        SELECT * FROM BEN_BASIC_CACHE b
        WHERE b.villageId = :selectedVillage AND b.isDeactivate = 0 AND b.screeningStatus = 'UNSCREENED'
        AND NOT EXISTS (SELECT 1 FROM TB_SCREENING s WHERE s.benId = b.benId)
        AND b.benId IN (SELECT rowid FROM BEN_SEARCH_FTS WHERE BEN_SEARCH_FTS MATCH :ftsQuery)
        AND (CAST(b.benId AS TEXT) LIKE '%' || :query || '%'
            OR (IFNULL(b.benName, '') || ' ' || IFNULL(b.benSurname, '')) LIKE '%' || :query || '%'
            OR CAST(b.mobileNo AS TEXT) LIKE '%' || :query || '%')
        ORDER BY b.updatedDate DESC, b.benId DESC
        LIMIT :limit
    """)
    suspend fun getUnscreenedIndexMatches(selectedVillage: Int, ftsQuery: String, query: String, limit: Int): List<BenBasicCache>

    /** A narrow search, second part: [getUnscreenedPage] without the rows already shown. */
    @Query("""
        SELECT * FROM BEN_BASIC_CACHE b
        WHERE b.villageId = :selectedVillage AND b.isDeactivate = 0 AND b.screeningStatus = 'UNSCREENED'
        AND NOT EXISTS (SELECT 1 FROM TB_SCREENING s WHERE s.benId = b.benId)
        AND b.benId NOT IN (:shownIds)
        AND (:query = ''
            OR CAST(b.benId AS TEXT) LIKE '%' || :query || '%'
            OR (IFNULL(b.benName, '') || ' ' || IFNULL(b.benSurname, '')) LIKE '%' || :query || '%'
            OR CAST(b.mobileNo AS TEXT) LIKE '%' || :query || '%')
        ORDER BY b.updatedDate DESC, b.benId DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getUnscreenedPageExcept(selectedVillage: Int, query: String, shownIds: List<Long>, limit: Int, offset: Int): List<BenBasicCache>

    /** Count for the same rows as [getUnscreenedPaged] with no search. */
    @Query("""
        SELECT COUNT(*) FROM BEN_BASIC_CACHE b
        WHERE b.villageId = :selectedVillage AND b.isDeactivate = 0 AND b.screeningStatus = 'UNSCREENED'
        AND NOT EXISTS (SELECT 1 FROM TB_SCREENING s WHERE s.benId = b.benId)
    """)
    fun getUnscreenedNotTbScreenedCount(selectedVillage: Int): Flow<Int>

    @Query("UPDATE BENEFICIARY SET screeningStatus = :status, syncState = :unsynced, processed = 'U', serverUpdatedStatus = 2 WHERE beneficiaryId = :benId")
    suspend fun updateScreeningStatus(benId: Long, status: String, unsynced: SyncState = SyncState.UNSYNCED)
}
