package org.piramalswasthya.stoptb.database.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import org.piramalswasthya.stoptb.model.BenBasicCache
import org.piramalswasthya.stoptb.model.ClinicalAssessmentBen

@Dao
interface ClinicalAssessmentDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<ClinicalAssessmentBen>)

    @Query("DELETE FROM CLINICAL_ASSESSMENT_BEN WHERE caBenId IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** One changes-feed page's Clinical Assessment items, in one transaction. */
    @Transaction
    suspend fun applyChanges(upserts: List<ClinicalAssessmentBen>, deletedIds: List<Long>) {
        if (deletedIds.isNotEmpty()) deleteByIds(deletedIds)
        if (upserts.isNotEmpty()) insertAll(upserts)
    }

    /**
     * Source 10 (Clinical Assessment): the beneficiaries the server listed, newest registration
     * first (as the list was before). Beneficiaries not on this device are left out. Same village,
     * active/alive and search/filter rules as the other beneficiary lists.
     */
    @Query(
        "SELECT BEN_BASIC_CACHE.* FROM CLINICAL_ASSESSMENT_BEN c" +
            " INNER JOIN BEN_BASIC_CACHE ON BEN_BASIC_CACHE.benId = c.caBenId" +
            " WHERE villageId IN (:villageIds) AND isDeactivate = 0 AND isDeath = 0" +
            BenListSql.FILTERS +
            " ORDER BY COALESCE(createdDate, regDate, 0) DESC, benId DESC" +
            BenListSql.PAGE
    )
    suspend fun listPage(
        villageIds: List<Int>, filterType: Int, query: String, ftsQuery: String, limit: Int, offset: Int,
        excludeIds: List<Long> = emptyList()
    ): List<BenBasicCache>
}
