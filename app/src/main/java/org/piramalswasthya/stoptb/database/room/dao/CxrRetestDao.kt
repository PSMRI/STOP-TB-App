package org.piramalswasthya.stoptb.database.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.stoptb.model.CxrRetestListRow
import org.piramalswasthya.stoptb.model.CxrRetestRequest

@Dao
interface CxrRetestDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<CxrRetestRequest>)

    @Query("DELETE FROM CXR_RETEST_REQUEST WHERE retestRequestId IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** One changes-feed page's CXR items, in one transaction so the list never shows half of it. */
    @Transaction
    suspend fun applyChanges(upserts: List<CxrRetestRequest>, deletedIds: List<Long>) {
        if (deletedIds.isNotEmpty()) deleteByIds(deletedIds)
        if (upserts.isNotEmpty()) insertAll(upserts)
    }

    /**
     * Source 12 (CXR Assessment): one row per request, newest request first. Beneficiaries not
     * on this device are left out (the card and "Create New Order" need the local record).
     * Same village, active/alive and search/filter rules as the other beneficiary lists.
     */
    @Query(LIST_ROWS + BenListSql.PAGE)
    suspend fun listPage(
        villageIds: List<Int>, filterType: Int, query: String, ftsQuery: String, limit: Int, offset: Int,
        excludeIds: List<Long> = emptyList()
    ): List<CxrRetestListRow>

    @Query("SELECT COUNT(*)" + FROM_JOIN + " WHERE villageId = :villageId AND isDeactivate = 0 AND isDeath = 0")
    fun countForVillage(villageId: Int): Flow<Int>

    companion object {
        private const val FROM_JOIN = " FROM CXR_RETEST_REQUEST r" +
            " INNER JOIN BEN_BASIC_CACHE ON BEN_BASIC_CACHE.benId = r.retestBenId"

        const val LIST_ROWS = "SELECT BEN_BASIC_CACHE.*, r.retestRequestId, r.retestTestType, r.retestOrderType" +
            FROM_JOIN +
            " WHERE villageId IN (:villageIds) AND isDeactivate = 0 AND isDeath = 0" +
            BenListSql.FILTERS +
            " ORDER BY r.retestRequestedAt DESC, r.retestRequestId DESC"
    }
}
