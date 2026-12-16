package org.piramalswasthya.stoptb.adapters

import org.piramalswasthya.stoptb.configuration.PendingList
import org.piramalswasthya.stoptb.model.PendingRowInfo
import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import androidx.paging.PagingDataAdapter
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.BenBasicDomain
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields
import org.piramalswasthya.stoptb.ui.TbDiagnosticsSnapshot
import org.piramalswasthya.stoptb.model.TbScreeningSymptoms

class BenPagingAdapter(
    private val clickListener: BenListAdapter.BenClickListener? = null,
    private val showBeneficiaries: Boolean = false,
    private val showRegistrationDate: Boolean = false,
    private val showSyncIcon: Boolean = false,
    private val showAbha: Boolean = false,
    private val showCall: Boolean = false,
    private val role: Int? = 0,
    private val pref: PreferenceDao? = null,
    var context: FragmentActivity,
    private val roleManager: RoleManager? = null,
    private val isSoftDeleteEnabled: Boolean = false,
    private val showActionButtons: Boolean = false,
    private val showResultButton: Boolean = false,
    private val showAnthropometryButton: Boolean = false,
    private val showExamineButton: Boolean = true,
    private val showScreeningStatus: Boolean = false,   // ADD THIS
    private val showRedesignedCard: Boolean = false,
    private val source: Int = 0,
    private val showContactTracingForms: Boolean = false,
    private val showAddMemberButton: Boolean = false,
    private val showVillageName: Boolean = false,
    /** Set on a Pending list: the card shows the Pending strip. */
    private val pendingList: PendingList? = null

) :
    PagingDataAdapter<BenBasicDomain, BenListAdapter.BenViewHolder>(BenListAdapter.BenDiffUtilCallBack) {

    // Sets: bind() checks every row against each of these (~15 lookups per row); with lists each
    // lookup was a linear scan. Each submit swaps in a new set (one pass over the list) and
    // rebinds only loaded rows whose membership changed - no full-set copies or diffs on Main.
    private var benIds: Set<Long> = emptySet()
    private var tbScreeningBenIds: Set<Long> = emptySet()
    private var generalOpdBenIds: Set<Long> = emptySet()
    private var anthropometryBenIds: Set<Long> = emptySet()
    private var unsyncedVitalBenIds: Set<Long> = emptySet()
    private var unsyncedTbScreeningBenIds: Set<Long> = emptySet()
    private var unsyncedGeneralOpdBenIds: Set<Long> = emptySet()
    private var syncingVitalBenIds: Set<Long> = emptySet()
    private var syncingTbScreeningBenIds: Set<Long> = emptySet()
    private var syncingGeneralOpdBenIds: Set<Long> = emptySet()
    private var diagnosisIds: Set<Long> = emptySet()
    private var contactFollowUpDoneIds: Set<Long> = emptySet()
    private var tptFollowUpDoneIds: Set<Long> = emptySet()
    private var tptEligibleIds: Set<Long> = emptySet()
    private var tptRegistrationDoneIds: Set<Long> = emptySet()
    private val childCountMap = mutableMapOf<Long, Int>()
    private val householdMemberCountMap = mutableMapOf<Long, Int>()
    private val householdHeadNameMap = mutableMapOf<Long, String>()
    private val tbDiagnosticsList = mutableListOf<TbDiagnosticsCardFields>()

    /**
     * The same rows as [tbDiagnosticsList], keyed by benId, because that is the only shape
     * bind() reads them in. Without it every card falls back to an empty map and the X-Ray and
     * TrueNat tiles render "Unscreened" with a blank result for beneficiaries that do have one.
     */
    private val tbDiagnosticsByBenId = mutableMapOf<Long, TbDiagnosticsCardFields>()

    /** Set by [submitTBDiagnostics]; until then a missing row means "not loaded yet". */
    private var tbDiagnosticsLoaded = false

    /**
     * The benIds the latest diagnostics snapshot was read for, when the screen reads them per
     * loaded row ([LoadedRowBadges]); null for a whole-table list. A row outside it is "not
     * loaded yet" even after the first snapshot - see [isTbDiagnosticsLoadedFor].
     */
    private var tbDiagnosticsCoveredBenIds: Set<Long>? = null

    private fun isTbDiagnosticsLoadedFor(benId: Long): Boolean =
        tbDiagnosticsLoaded && (tbDiagnosticsCoveredBenIds?.contains(benId) ?: true)

    /**
     * Per-row snapshot from [LoadedRowBadges]: rows whose benId the snapshot just started
     * covering are rebound, so they leave the "Checking" placeholder even when they have no
     * diagnostics row at all.
     */
    fun submitTBDiagnostics(snapshot: TbDiagnosticsSnapshot) {
        val previouslyCovered = tbDiagnosticsCoveredBenIds.orEmpty()
        tbDiagnosticsCoveredBenIds = snapshot.coveredBenIds
        submitTBDiagnostics(snapshot.rows, newlyCovered = snapshot.coveredBenIds - previouslyCovered)
    }

    private var tbScreeningMap: Map<Long, TbScreeningSymptoms> = emptyMap()
    private var retryingBenIds: Set<Long> = emptySet()
    private var tbSuspectedRecords: List<TBSuspectedCache> = emptyList()

    private companion object {
        const val PAYLOAD_RETRYING = "retrying"
        const val PAYLOAD_DIAGNOSTICS = "diagnostics"
        const val PAYLOAD_PENDING_STRIP = "pendingStrip"
    }

    override fun onCreateViewHolder(
        parent: ViewGroup, viewType: Int
    ) = BenListAdapter.BenViewHolder.from(parent)

    override fun onViewRecycled(holder: BenListAdapter.BenViewHolder) {
        holder.onRecycled()
        super.onViewRecycled(holder)
    }

    override fun onBindViewHolder(holder: BenListAdapter.BenViewHolder, position: Int, payloads: MutableList<Any>) {
        val item = getItem(position)
        // Day change: only the Pending strip.
        if (item != null && payloads.isNotEmpty() && payloads.all { it == PAYLOAD_PENDING_STRIP }) {
            holder.rebindPendingStrip(pendingList, pendingRowMap[item.benId])
            return
        }
        // Only order-block payloads: re-render that block instead of the whole card (~125 views).
        if (item != null && payloads.isNotEmpty() && payloads.all { it == PAYLOAD_RETRYING || it == PAYLOAD_DIAGNOSTICS } &&
            holder.rebindOrderBlockOnly(
                item, source, tbDiagnosticsByBenId, isTbDiagnosticsLoadedFor(item.benId),
                diagnosticsChanged = PAYLOAD_DIAGNOSTICS in payloads,
                showScreeningStatus = showScreeningStatus,
                showResultButton = showResultButton,
                pref = pref, roleManager = roleManager, retryingBenIds = retryingBenIds, clickListener = clickListener
            )
        ) return
        onBindViewHolder(holder, position)
    }

    override fun onBindViewHolder(holder: BenListAdapter.BenViewHolder, position: Int) {
        val item = getItem(position) ?: return
        holder.bind(
            item,
            clickListener,
            showAbha,
            showSyncIcon,
            showRegistrationDate,
            showBeneficiaries,
            role,
            showCall,
            isSoftDeleteEnabled,
            pref,
            context,
            benIds,
            tbScreeningBenIds,
            generalOpdBenIds,
            anthropometryBenIds,
            unsyncedVitalBenIds,
            unsyncedTbScreeningBenIds,
            unsyncedGeneralOpdBenIds,
            syncingVitalBenIds,
            syncingTbScreeningBenIds,
            syncingGeneralOpdBenIds,
            diagnosisIds,
            contactFollowUpDoneIds,
            tptFollowUpDoneIds,
            tptEligibleIds,
            childCountMap,
            tptRegistrationDoneBenIds = tptRegistrationDoneIds,
            showActionButtons = showActionButtons,
            showResultButton = showResultButton,
            showAnthropometryButton = showAnthropometryButton,
            showExamineButton = showExamineButton,
            tbDiagnosticsByBenId = tbDiagnosticsByBenId,
            tbDiagnosticsLoaded = isTbDiagnosticsLoadedFor(item.benId),
            tbScreeningMap = tbScreeningMap,
            showScreeningStatus = showScreeningStatus,   // ADD THIS
            showRedesignedCard = showRedesignedCard,
            householdMemberCountMap = householdMemberCountMap,
            householdHeadNameMap = householdHeadNameMap,
            source = source,
            retryingBenIds = retryingBenIds,
            showContactTracingForms = showContactTracingForms,
            roleManager = roleManager,
            showAddMemberButton = showAddMemberButton,
            showVillageName = showVillageName,
            tbSuspectedList = tbSuspectedRecords,
            pendingList = pendingList,
            pendingRow = pendingRowMap[item.benId]
        )
    }

    private var pendingRowMap: Map<Long, PendingRowInfo> = emptyMap()

    /** Redraws the Pending strips of loaded rows so "days pending" follows the clock. */
    fun refreshPendingStrips() {
        if (pendingList != null && itemCount > 0) notifyItemRangeChanged(0, itemCount, PAYLOAD_PENDING_STRIP)
    }

    fun submitPendingRows(map: Map<Long, PendingRowInfo>) {
        val old = pendingRowMap
        pendingRowMap = map
        notifyLoadedRowsWhere { benId -> old[benId] != map[benId] }
    }

    fun submitTBDiagnostics(list: List<TbDiagnosticsCardFields>, newlyCovered: Set<Long> = emptySet()) {
        // Diff instead of notifyDataSetChanged(), same pattern as the submit*() functions below
        // — a blanket refresh here rebinds every visible row on every emission, which was the
        // root cause of cards needing multiple taps to register.
        val oldByBenId = tbDiagnosticsList.associateBy { it.benId }
        val newByBenId = list.associateBy { it.benId }
        tbDiagnosticsList.clear()
        tbDiagnosticsList.addAll(list)
        tbDiagnosticsByBenId.clear()
        tbDiagnosticsByBenId.putAll(newByBenId)
        // A beneficiary with no diagnostics row at all appears in neither map, so the diff below
        // never names it; before the first emission such a card renders the "not loaded yet"
        // placeholder and would stay on that disabled placeholder for good. Only those rows need
        // the extra nudge - a blanket notifyDataSetChanged() here would rebind every visible row
        // and swallow a tap in flight, which is what the targeted diff exists to avoid.
        val firstLoad = !tbDiagnosticsLoaded
        tbDiagnosticsLoaded = true
        val changedBenIds = (oldByBenId.keys + newByBenId.keys)
            .filterTo(mutableSetOf()) { benId -> oldByBenId[benId] != newByBenId[benId] }
        changedBenIds += newlyCovered
        if (changedBenIds.isNotEmpty() || firstLoad) {
            val items = snapshot()
            items.forEachIndexed { index, item ->
                if (item != null &&
                    (item.benId in changedBenIds || (firstLoad && item.benId !in newByBenId))
                ) {
                    // The first load and newly covered rows leave the placeholder: full bind.
                    if (firstLoad || item.benId in newlyCovered) notifyItemChanged(index)
                    else notifyItemChanged(index, PAYLOAD_DIAGNOSTICS)
                }
            }
        }
    }


    fun submitTbScreeningList(list: List<TbScreeningSymptoms>) {
        // Rebind only loaded rows whose screening changed (was notifyDataSetChanged on every
        // emission, i.e. every TB_SCREENING write rebound the whole visible list).
        val oldMap = tbScreeningMap
        val newMap = list.associateBy { screening -> screening.benId }
        tbScreeningMap = newMap
        notifyLoadedRowsWhere { benId -> oldMap[benId] != newMap[benId] }
    }

    /** TB_SUSPECTED rows; only the Clinical Assessment list (source 10) shows them on the card. */
    fun submitTbSuspected(list: List<TBSuspectedCache>) {
        val old = tbSuspectedRecords.groupBy { it.benId }
        tbSuspectedRecords = list
        if (source != 10) return
        val new = list.groupBy { it.benId }
        notifyLoadedRowsWhere { benId -> old[benId] != new[benId] }
    }

    fun submitBenIds(list: List<Long>) { benIds = swapIds(benIds, list) }
    fun submitTbScreeningBenIds(list: List<Long>) { tbScreeningBenIds = swapIds(tbScreeningBenIds, list) }
    fun submitGeneralOpdBenIds(list: List<Long>) { generalOpdBenIds = swapIds(generalOpdBenIds, list) }
    fun submitAnthropometryBenIds(list: List<Long>) { anthropometryBenIds = swapIds(anthropometryBenIds, list) }
    fun submitUnsyncedVitalBenIds(list: List<Long>) { unsyncedVitalBenIds = swapIds(unsyncedVitalBenIds, list) }
    fun submitUnsyncedTbScreeningBenIds(list: List<Long>) { unsyncedTbScreeningBenIds = swapIds(unsyncedTbScreeningBenIds, list) }
    fun submitUnsyncedGeneralOpdBenIds(list: List<Long>) { unsyncedGeneralOpdBenIds = swapIds(unsyncedGeneralOpdBenIds, list) }
    fun submitSyncingVitalBenIds(list: List<Long>) { syncingVitalBenIds = swapIds(syncingVitalBenIds, list) }
    fun submitSyncingTbScreeningBenIds(list: List<Long>) { syncingTbScreeningBenIds = swapIds(syncingTbScreeningBenIds, list) }
    fun submitSyncingGeneralOpdBenIds(list: List<Long>) { syncingGeneralOpdBenIds = swapIds(syncingGeneralOpdBenIds, list) }
    fun submitRetryingBenIds(list: List<Long>) {
        val updated = list.toHashSet()
        val old = retryingBenIds
        retryingBenIds = updated
        snapshot().forEachIndexed { index, item ->
            if (item != null && (item.benId in old) != (item.benId in updated)) notifyItemChanged(index, PAYLOAD_RETRYING)
        }
    }
    fun submitDiagnosisBenIds(list: List<Long>) { diagnosisIds = swapIds(diagnosisIds, list) }
    fun submitContactFollowUpDoneBenIds(ids: Collection<Long>) { contactFollowUpDoneIds = swapIds(contactFollowUpDoneIds, ids) }
    fun submitTptFollowUpDoneBenIds(ids: Collection<Long>) { tptFollowUpDoneIds = swapIds(tptFollowUpDoneIds, ids) }
    fun submitTptEligibleBenIds(ids: Collection<Long>) { tptEligibleIds = swapIds(tptEligibleIds, ids) }
    fun submitTptRegistrationDoneBenIds(ids: Collection<Long>) { tptRegistrationDoneIds = swapIds(tptRegistrationDoneIds, ids) }

    /**
     * Returns the new id set for [ids] and rebinds the loaded rows whose membership changed.
     * The caller assigns the result before the rebind runs (notifyItemChanged only schedules it).
     * A Set is used as is (built off the main thread by the caller); a List is converted here.
     */
    private fun swapIds(old: Set<Long>, ids: Collection<Long>): Set<Long> {
        val updated: Set<Long> = when {
            ids.isEmpty() -> emptySet()
            ids is Set<Long> -> ids
            else -> ids.toHashSet()
        }
        notifyLoadedRowsWhere { benId -> (benId in old) != (benId in updated) }
        return updated
    }

    /** Rebinds loaded rows for which [changed] is true; cost is the number of loaded rows. */
    private inline fun notifyLoadedRowsWhere(changed: (Long) -> Boolean) {
        snapshot().forEachIndexed { index, item ->
            if (item != null && changed(item.benId)) notifyItemChanged(index)
        }
    }

    fun submitChildCounts(map: Map<Long, Int>) {
        val old = childCountMap.toMap()
        childCountMap.clear()
        childCountMap.putAll(map)
        val changed = map.entries.filter { (k, v) -> old[k] != v }.map { it.key }.toSet() +
            old.entries.filter { (k, v) -> map[k] != v }.map { it.key }.toSet()
        if (changed.isNotEmpty()) {
            val items = snapshot()
            items.forEachIndexed { index, item ->
                if (item != null && item.benId in changed) {
                    notifyItemChanged(index)
                }
            }
        }
    }

    fun submitHouseholdMemberCounts(map: Map<Long, Int>) {
        val old = householdMemberCountMap.toMap()
        householdMemberCountMap.clear()
        householdMemberCountMap.putAll(map)
        val changedHouseholds = (old.keys + map.keys).filterTo(mutableSetOf()) { old[it] != map[it] }
        if (changedHouseholds.isNotEmpty()) {
            snapshot().forEachIndexed { index, item ->
                if (item != null && item.hhId in changedHouseholds) notifyItemChanged(index)
            }
        }
    }

    fun submitHouseholdHeadNames(map: Map<Long, String>) {
        val old = householdHeadNameMap.toMap()
        householdHeadNameMap.clear()
        householdHeadNameMap.putAll(map)
        val changedHouseholds = (old.keys + map.keys).filterTo(mutableSetOf()) { old[it] != map[it] }
        if (changedHouseholds.isNotEmpty()) {
            snapshot().forEachIndexed { index, item ->
                if (item != null && item.hhId in changedHouseholds) notifyItemChanged(index)
            }
        }
    }

}
