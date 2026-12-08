package org.piramalswasthya.stoptb.repositories

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONArray
import org.json.JSONObject
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.GeneralOpdPrescription
import org.piramalswasthya.stoptb.model.OpdMedicineDraft
import org.piramalswasthya.stoptb.model.TBConfirmedTreatmentCache
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.repositories.tb.Reorder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TBRepo @Inject constructor(
    private val tbDao: TBDao,
    private val deviceIntegrationRepo: org.piramalswasthya.stoptb.repositories.tb.DeviceIntegrationRepo,
    private val generalOpdRepo: org.piramalswasthya.stoptb.repositories.tb.GeneralOpdRepo,
    private val tbPushRepo: org.piramalswasthya.stoptb.repositories.tb.TbPushRepo,
    private val tbLocalRepo: org.piramalswasthya.stoptb.repositories.tb.TbLocalRepo,
    private val diagnosticOrderRepo: org.piramalswasthya.stoptb.repositories.tb.DiagnosticOrderRepo,
    private val manualResultRepo: org.piramalswasthya.stoptb.repositories.tb.ManualResultRepo,
    private val tbPullRepo: org.piramalswasthya.stoptb.repositories.tb.TbPullRepo
) {
    fun tbSuspectedFor(benIds: Collection<Long>): Flow<List<TBSuspectedCache>> = tbLocalRepo.tbSuspectedFor(benIds)

    suspend fun getDiagnosticsWithPendingOrder(): List<TBDiagnosticsCache> =
        tbLocalRepo.getDiagnosticsWithPendingOrder()

    suspend fun hasDiagnosticsWithPendingOrder(): Boolean = tbLocalRepo.hasDiagnosticsWithPendingOrder()

    suspend fun hasDiagnosticsWithPendingManualResult(): Boolean =
        tbLocalRepo.hasDiagnosticsWithPendingManualResult()

    suspend fun hasPollableOrder(xray: Boolean, truenat: Boolean, invalidTrueNat: Boolean = false): Boolean =
        tbLocalRepo.hasPollableOrder(xray, truenat, invalidTrueNat)

    suspend fun getTBScreening(benId: Long): TBScreeningCache? =
        tbLocalRepo.getTBScreening(benId)

    // General OPD + chief complaint / visit category masters moved to GeneralOpdRepo; these
    // delegates keep the existing callers unchanged.
    suspend fun getGeneralOpd(benId: Long): GeneralOpdCache? = generalOpdRepo.getGeneralOpd(benId)

    suspend fun getCachedChiefComplaintNames(): List<String> = generalOpdRepo.getCachedChiefComplaintNames()

    suspend fun getGeneralOpdPrescriptions(opdId: Int) = generalOpdRepo.getGeneralOpdPrescriptions(opdId)

    suspend fun saveGeneralOpdWithPrescriptions(cache: GeneralOpdCache, medicines: List<OpdMedicineDraft>) =
        generalOpdRepo.saveGeneralOpdWithPrescriptions(cache, medicines)

    internal suspend fun resolveChiefComplaintIds(cache: GeneralOpdCache): List<Int>? =
        generalOpdRepo.resolveChiefComplaintIds(cache)

    suspend fun refreshVisitCategories(): Boolean = generalOpdRepo.refreshVisitCategories()

    suspend fun refreshChiefComplaintMasters(): Boolean = generalOpdRepo.refreshChiefComplaintMasters()

    fun hasTbScreening(benId: Long): Flow<Boolean> = tbDao.hasTbScreening(benId).distinctUntilChanged()

    fun hasGeneralOpd(benId: Long): Flow<Boolean> = tbDao.hasGeneralOpd(benId).distinctUntilChanged()

    /** A TB_DIAGNOSTICS (new saves) or TB_SUSPECTED (legacy saves) record. */
    fun hasTbDiagnosis(benId: Long): Flow<Boolean> = tbDao.hasTbDiagnosis(benId).distinctUntilChanged()

    suspend fun getTBDiagnosticsById(benId: Long): TBDiagnosticsCache? =
        tbLocalRepo.getTBDiagnosticsById(benId)

    suspend fun backfillNikshayIdsOnce() = tbPullRepo.backfillNikshayIdsOnce()

    suspend fun getTBSuspected(benId: Long): TBSuspectedCache? =
        tbLocalRepo.getTBSuspected(benId)

    suspend fun markTbSuspectedConfirmed(benId: Long, createIfMissing: Boolean): Boolean =
        tbLocalRepo.markTbSuspectedConfirmed(benId, createIfMissing)

    suspend fun getTBConfirmed(benId: Long): TBConfirmedTreatmentCache? =
        tbLocalRepo.getTBConfirmed(benId)

    suspend fun saveTBConfirmed(tbConfirmedTreatmentCache: TBConfirmedTreatmentCache) =
        tbLocalRepo.saveTBConfirmed(tbConfirmedTreatmentCache)

    suspend fun getAllFollowUpsForBeneficiary(benId: Long): List<TBConfirmedTreatmentCache> =
        tbLocalRepo.getAllFollowUpsForBeneficiary(benId)

    /**
     * Writes "Contact of Known TB Patients" onto household members' saved screenings.
     * A null or non-positive [householdId] updates every household that has a confirmed case.
     */
    suspend fun applyKnownTbContactRiskFactors(householdId: Long? = null) =
        tbLocalRepo.applyKnownTbContactRiskFactors(householdId)

    suspend fun getTBScreeningDetailsFromServer(): Int =
        tbPullRepo.getTBScreeningDetailsFromServer()

    suspend fun getGeneralOpdDetailsFromServer(): Int =
        tbPullRepo.getGeneralOpdDetailsFromServer()

    // ── Records from the changes feed, in the same JSON each getAll returns ──
    // Each goes through the same save path as the full pull, so the rules for local edits are identical.

    suspend fun applyFeedTbScreenings(records: JSONArray) =
        tbPullRepo.applyFeedTbScreenings(records)

    suspend fun applyFeedGeneralOpd(records: JSONArray) =
        tbPullRepo.applyFeedGeneralOpd(records)

    suspend fun applyFeedDiagnostics(records: JSONArray) =
        tbPullRepo.applyFeedDiagnostics(records)

    suspend fun applyFeedTbSuspected(records: JSONArray) =
        tbPullRepo.applyFeedTbSuspected(records)

    suspend fun applyFeedTbConfirmed(records: JSONArray) =
        tbPullRepo.applyFeedTbConfirmed(records)

    suspend fun applyFeedDiagnosticOrders(records: JSONArray) =
        tbPullRepo.applyFeedDiagnosticOrders(records)

    suspend fun getTbDiagnosticsDetailsFromServer(): Int =
        tbPullRepo.getTbDiagnosticsDetailsFromServer()

    suspend fun getTbSuspectedDetailsFromServer(): Int =
        tbPullRepo.getTbSuspectedDetailsFromServer()

    suspend fun getTbConfirmedDetailsFromServer(): Int =
        tbPullRepo.getTbConfirmedDetailsFromServer()

    // RECORD-LEVEL ISOLATION: Coordinator always returns true so the
    // WorkManager worker succeeds. Each sub-method handles its own failures
    // independently — failed records stay UNSYNCED and retry on next sync cycle.
    // Previously, if any sub-method failed, the coordinator returned false which
    // could cause the worker to be marked as failed.
    // Push moved to TbPushRepo; these delegates keep the existing callers unchanged.
    suspend fun pushUnSyncedRecords() = tbPushRepo.pushUnSyncedRecords()

    suspend fun pushUnSyncedRecordsTBSuspected(): Int = tbPushRepo.pushUnSyncedRecordsTBSuspected()

    companion object {
        /** ManualResultRepo.submitManualResult's "stored locally, not yet accepted by the backend" result. */
        const val PENDING_SYNC = "PENDING_SYNC"

        internal fun canRecoverChiefComplaints(
            existing: GeneralOpdCache?,
            incoming: List<String>?,
            serverUpdatedDate: Long
        ): Boolean = existing != null && existing.syncState == SyncState.SYNCED &&
            existing.chiefComplaints.orEmpty().all { it.isBlank() } &&
            incoming.orEmpty().any { it.isNotBlank() } &&
            serverUpdatedDate > 0L && serverUpdatedDate == existing.serverUpdatedDate

        internal fun canRecoverGeneralOpdDrugs(
            existing: GeneralOpdCache?,
            incoming: List<GeneralOpdPrescription>,
            serverUpdatedDate: Long
        ): Boolean = existing != null && existing.syncState == SyncState.SYNCED &&
            incoming.isNotEmpty() && serverUpdatedDate > 0L &&
            serverUpdatedDate == existing.serverUpdatedDate

        internal fun JSONObject.optChiefComplaintsOrNull(): List<String>? {
            for (key in listOf("chiefComplaint", "chiefComplaints")) {
                val arrayValues = optStringListOrNull(key)
                    ?.map { it.trim() }?.filter { it.isNotEmpty() && !it.equals("null", true) }
                    ?.takeIf { it.isNotEmpty() }
                if (arrayValues != null) return arrayValues
                val text = optStringOrNull(key)?.trim() ?: continue
                // Older responses can return plain text instead of a JSON array.
                if (text.startsWith("[") || text.startsWith("{")) continue
                val values = text.split("|||", ",")
                    .map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
                if (values != null) return values
            }
            return null
        }

    }

    suspend fun retryPendingManualResultSyncs(): Boolean =
        manualResultRepo.retryPendingManualResultSyncs()

    suspend fun createOrder(
        benId: Long,
        testType: String,
        reasonForRefusal: String? = null,
        onlyIfNoLiveOrder: Boolean = false,
        reorder: Reorder? = null
    ): NetworkResponse<String> =
        diagnosticOrderRepo.createOrder(benId, testType, reasonForRefusal, onlyIfNoLiveOrder, reorder)

    suspend fun fetchOrderResult(
        benId: Long,
        orderType: String,
        pushSuspectedAfter: Boolean = true
    ): NetworkResponse<String> =
        diagnosticOrderRepo.fetchOrderResult(benId, orderType, pushSuspectedAfter)

    suspend fun refreshDeviceIntegrationConfig(maxAgeMs: Long = 0L) =
        deviceIntegrationRepo.refreshDeviceIntegrationConfig(maxAgeMs)

    fun isXrayIntegrated(): Boolean = deviceIntegrationRepo.isXrayIntegrated()

    fun isTruenatIntegrated(): Boolean = deviceIntegrationRepo.isTruenatIntegrated()
}
