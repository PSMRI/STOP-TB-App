package org.piramalswasthya.stoptb.database.room.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Upsert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import org.piramalswasthya.stoptb.model.GeneralOpdPrescription
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.TBConfirmedTreatmentCache
import org.piramalswasthya.stoptb.model.PendingDeviceOrderCounts
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.TbScreeningSymptoms

/**
 * Diagnostic order lookups by order id / external id and order-status updates.
 *
 * Part of [TBDao] (which extends this interface); split out only to keep the DAO
 * readable. Room generates these queries as part of TBDao_Impl - SQL and callers unchanged.
 */
interface TbDiagnosticOrderQueries {

    @Query("SELECT * FROM TB_DIAGNOSTICS")
    suspend fun getDiagnosticsList(): List<TBDiagnosticsCache>

    /**
     * Rows with at least one PENDING order, or an INVALID TrueNat run (polled without the feed
     * while the machine retests). The result poll only acts on these, so it no longer
     * loads every TB_DIAGNOSTICS row each cycle. NOCASE matches the callers'
     * equals(ignoreCase = true) for the ASCII status values.
     */
    @Query(
        """SELECT * FROM TB_DIAGNOSTICS
        WHERE xrayOrderStatus = 'PENDING' COLLATE NOCASE
           OR trueNatOrderStatus = 'PENDING' COLLATE NOCASE
           OR trueNatOrderStatus = 'INVALID' COLLATE NOCASE
           OR rifOrderStatus = 'PENDING' COLLATE NOCASE"""
    )
    suspend fun getDiagnosticsWithPendingOrder(): List<TBDiagnosticsCache>

    /** Rows holding a manually entered result that hasn't been accepted by the server yet. */
    @Query(
        """SELECT * FROM TB_DIAGNOSTICS
        WHERE xrayManualResultPendingSync = 1
           OR trueNatManualResultPendingSync = 1
           OR rifManualResultPendingSync = 1"""
    )
    suspend fun getDiagnosticsWithPendingManualResult(): List<TBDiagnosticsCache>

    /**
     * Whether any row has a PENDING order. Same condition as [getDiagnosticsWithPendingOrder], but
     * stops at the first match and builds no row objects: the poll only needs a yes/no, and loading
     * every pending row each minute cost seconds and risked running out of memory at 1M orders.
     */
    @Query(
        """SELECT EXISTS(SELECT 1 FROM TB_DIAGNOSTICS
        WHERE xrayOrderStatus = 'PENDING' COLLATE NOCASE
           OR trueNatOrderStatus = 'PENDING' COLLATE NOCASE
           OR rifOrderStatus = 'PENDING' COLLATE NOCASE)"""
    )
    suspend fun hasDiagnosticsWithPendingOrder(): Boolean

    /** Whether any row has a manually entered result still waiting to sync. */
    @Query(
        """SELECT EXISTS(SELECT 1 FROM TB_DIAGNOSTICS
        WHERE xrayManualResultPendingSync = 1
           OR trueNatManualResultPendingSync = 1
           OR rifManualResultPendingSync = 1)"""
    )
    suspend fun hasDiagnosticsWithPendingManualResult(): Boolean

    /**
     * Whether any order is still waiting for an automated result: PENDING, with a real order id
     * (not blank, not "N/A"), for a device that is integrated. X-ray checks [xray]; TrueNat and RIF
     * check [truenat]. The same test the result poll applied in Kotlin to every pending row.
     * [invalidTrueNat] also counts INVALID TrueNat orders (waiting for the machine's retest), which
     * direct polling covers.
     */
    @Query(
        """SELECT EXISTS(SELECT 1 FROM TB_DIAGNOSTICS WHERE
           (:xray AND xrayOrderStatus = 'PENDING' COLLATE NOCASE
             AND TRIM(COALESCE(xrayOrderId, ''), char(32, 9, 10, 13)) != ''
             AND xrayOrderId != 'N/A' COLLATE NOCASE)
        OR (:truenat AND (trueNatOrderStatus = 'PENDING' COLLATE NOCASE
               OR (:invalidTrueNat AND trueNatOrderStatus = 'INVALID' COLLATE NOCASE))
             AND TRIM(COALESCE(trueNatOrderId, ''), char(32, 9, 10, 13)) != ''
             AND trueNatOrderId != 'N/A' COLLATE NOCASE)
        OR (:truenat AND rifOrderStatus = 'PENDING' COLLATE NOCASE
             AND TRIM(COALESCE(rifOrderId, ''), char(32, 9, 10, 13)) != ''
             AND rifOrderId != 'N/A' COLLATE NOCASE))"""
    )
    suspend fun hasPollableOrder(xray: Boolean, truenat: Boolean, invalidTrueNat: Boolean = false): Boolean

    /**
     * Orders waiting for a device result, per test: PENDING with a real order id; TrueNat also
     * counts INVALID (machine retest) and RIF. One scan of TB_DIAGNOSTICS (suspects only), run
     * when a camp device setting is switched.
     */
    @Query(
        """SELECT
           COALESCE(SUM(CASE WHEN xrayOrderStatus = 'PENDING' COLLATE NOCASE
               AND TRIM(COALESCE(xrayOrderId, ''), char(32, 9, 10, 13)) != ''
               AND xrayOrderId != 'N/A' COLLATE NOCASE THEN 1 ELSE 0 END), 0) AS xray,
           COALESCE(SUM(CASE WHEN ((trueNatOrderStatus = 'PENDING' COLLATE NOCASE
                   OR trueNatOrderStatus = 'INVALID' COLLATE NOCASE)
                 AND TRIM(COALESCE(trueNatOrderId, ''), char(32, 9, 10, 13)) != ''
                 AND trueNatOrderId != 'N/A' COLLATE NOCASE)
               OR (rifOrderStatus = 'PENDING' COLLATE NOCASE
                 AND TRIM(COALESCE(rifOrderId, ''), char(32, 9, 10, 13)) != ''
                 AND rifOrderId != 'N/A' COLLATE NOCASE) THEN 1 ELSE 0 END), 0) AS truenat
        FROM TB_DIAGNOSTICS"""
    )
    suspend fun countPendingDeviceOrders(): PendingDeviceOrderCounts

    @Query("SELECT * FROM TB_DIAGNOSTICS WHERE benId IN (:benIds)")
    suspend fun getDiagnosticsForBenIds(benIds: List<Long>): List<TBDiagnosticsCache>
}
