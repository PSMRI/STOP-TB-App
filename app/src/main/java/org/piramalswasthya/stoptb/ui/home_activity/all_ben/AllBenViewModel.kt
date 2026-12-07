package org.piramalswasthya.stoptb.ui.home_activity.all_ben

import android.content.Context
import android.os.SystemClock
import android.media.MediaScannerConnection
import android.os.Environment
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.piramalswasthya.stoptb.model.BenBasicDomain
import org.piramalswasthya.stoptb.repositories.ABHAGenratedRepo
import org.piramalswasthya.stoptb.repositories.BenRepo
import org.piramalswasthya.stoptb.repositories.HouseholdRepo
import org.piramalswasthya.stoptb.repositories.RecordsRepo
import org.piramalswasthya.stoptb.repositories.RowBadgeRepo
import org.piramalswasthya.stoptb.ui.LoadedRowBadges
import org.piramalswasthya.stoptb.repositories.TBRepo
import org.piramalswasthya.stoptb.repositories.VitalRepo
import org.piramalswasthya.stoptb.repositories.contactTracing.IContactTracingRepository
import java.io.File
import java.io.FileWriter
import javax.inject.Inject

import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.adapters.BenListAdapter
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.work.WorkerUtils
import org.piramalswasthya.stoptb.model.TbScreeningSymptoms
import org.piramalswasthya.stoptb.model.CxrRetest
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.repositories.tb.LIVE_ORDER_KEPT
import org.piramalswasthya.stoptb.repositories.tb.Reorder
import org.piramalswasthya.stoptb.repositories.tb.declineToResendFor
import org.piramalswasthya.stoptb.repositories.tb.isRealOrderId
import org.piramalswasthya.stoptb.repositories.tb.orderErrorFor
import org.piramalswasthya.stoptb.repositories.tb.orderIdFor
import org.piramalswasthya.stoptb.repositories.tb.orderStatusFor

@HiltViewModel
class AllBenViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val recordsRepo: RecordsRepo,
    abhaGenratedRepo: ABHAGenratedRepo,
    private val benRepo: BenRepo,
    private val householdRepo: HouseholdRepo,
    private val vitalRepo: VitalRepo,
    val tbRepo: TBRepo,
    private val contactTracingRepo: IContactTracingRepository,
    private val rowBadgeRepo: RowBadgeRepo
) : ViewModel() {

    suspend fun isHouseholdMemberLimitReached(hhId: Long) = householdRepo.isMemberLimitReached(hhId)

    suspend fun getTotalHhMembers(hhId: Long) = householdRepo.getTotalHhMembers(hhId)

    private var _selectedHouseholdIdForAddMember: Long = 0L
    val selectedHouseholdIdForAddMember: Long get() = _selectedHouseholdIdForAddMember

    private val _householdBenListForAddMember = mutableListOf<BenRegCache>()
    val householdBenListForAddMember: List<BenRegCache> get() = _householdBenListForAddMember

    fun resetSelectedHouseholdForAddMember() {
        _selectedHouseholdIdForAddMember = 0L
        _householdBenListForAddMember.clear()
    }

    suspend fun setSelectedHouseholdForAddMember(hhId: Long) {
        _selectedHouseholdIdForAddMember = hhId
        val members = withContext(Dispatchers.IO) {
            benRepo.getBenListFromHousehold(hhId)
        }
        // A newer selection, or a reset, happened while this lookup was running.
        if (_selectedHouseholdIdForAddMember != hhId) return
        _householdBenListForAddMember.clear()
        _householdBenListForAddMember.addAll(members)
    }

    private companion object {
        const val PUSH_VISIBLE_TIMEOUT_MS = 5_000L
        const val deviceIntegrationRefreshIntervalMs = 5 * 60_000L
        var lastDeviceIntegrationRefreshAt = 0L
    }

    private var sourceFromArgs = AllBenFragmentArgs.fromSavedStateHandle(savedStateHandle).source

    private val filterOrg = MutableStateFlow("")
    private val kindOrg = MutableStateFlow(0)
    private val expandToBlock = MutableStateFlow(false)

    /** Vulnerable Population list (source 11) filter: "" = All, "TRIBAL", or a risk-factor code. */
    private val _vulnerabilityCode = MutableStateFlow("")
    val vulnerabilityCode: StateFlow<String> = _vulnerabilityCode.asStateFlow()

    /** True once the current search text can offer/has used the "search other villages" fallback. */
    val canExpandSearchToBlock: Flow<Boolean> = combine(filterOrg, expandToBlock) { text, expanded ->
        text.isNotBlank() && !expanded
    }

    /** True only while the user has typed search text - excludes the initial unfiltered page load. */
    val isSearching: Flow<Boolean> = filterOrg.map { it.isNotBlank() }

    /** Tracks genuinely new searches (text/filter/expand changes),
     * not background reloads, so the UI can distinguish a fresh search from a silent re-run.
     * */
    private val _searchGeneration = MutableStateFlow(0)
    val searchGeneration: StateFlow<Int> = _searchGeneration.asStateFlow()

    init {
        val now = SystemClock.elapsedRealtime()
        if (now - lastDeviceIntegrationRefreshAt > deviceIntegrationRefreshIntervalMs) {
            lastDeviceIntegrationRefreshAt = now
            viewModelScope.launch {
                tbRepo.refreshDeviceIntegrationConfig()
            }
        }
    }

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val benList: Flow<PagingData<BenBasicDomain>> = combine(filterOrg, kindOrg, expandToBlock, _vulnerabilityCode) { text, kind, expanded, vulnerability ->
        BenListQuery(text, kind, expanded, vulnerability)
    }.debounce { query ->
        if (query.text.isEmpty()) 0L else 300L
    }.flatMapLatest { query ->
        _searchGeneration.update { it + 1 }
        // maxSize bounds memory and keeps the loaded-row id list (badge queries) small.
        val config = PagingConfig(pageSize = 30, prefetchDistance = 10, maxSize = 300, enablePlaceholders = false)
        if (sourceFromArgs == BenListAdapter.CXR_ASSESSMENT_SOURCE) {
            // One row per request (each card needs its own test / order type).
            Pager(config) {
                recordsRepo.cxrRetestPagedSource(query.text, query.kind, query.expanded)
            }.flow.map { pagingData ->
                pagingData.map { it.asBasicDomainModel() }
            }
        } else {
            Pager(config) {
                recordsRepo.searchBenPagedSource(query.text, query.kind, sourceFromArgs, query.expanded, query.vulnerabilityCode)
            }.flow.map { pagingData ->
                pagingData.map { it.asBasicDomainModel() }
            }
        }
    }.cachedIn(viewModelScope)

    // PR 6 (6.3): row badges for the rows the list has loaded, not whole tables (RowBadgeRepo).
    private val rowBadges = LoadedRowBadges(viewModelScope, rowBadgeRepo)

    // Household details for the loaded rows only: the village-wide maps took seconds per run at
    // 1M (child counts 8-27 s on a tablet) and re-ran on every beneficiary write.
    private fun <T> forLoadedRows(query: (Set<Long>) -> Flow<Map<Long, T>>): Flow<Map<Long, T>> =
        rowBadges.loadedIds.flatMapLatest { ids -> if (ids.isEmpty()) flowOf(emptyMap()) else query(ids) }

    val childCounts: Flow<Map<Long, Int>> = forLoadedRows(recordsRepo::childCountsFor)
    val householdMemberCounts: Flow<Map<Long, Int>> = forLoadedRows(recordsRepo::householdMemberCountsFor)
    val householdHeadNames: Flow<Map<Long, String>> = forLoadedRows(recordsRepo::householdHeadNamesFor)

    fun onRowsLoaded(benIds: Set<Long>) = rowBadges.onRowsLoaded(benIds)

    val vitalBenIds: Flow<List<Long>> = rowBadges.vitalBenIds
    val unsyncedVitalBenIds: Flow<List<Long>> = rowBadges.unsyncedVitalBenIds
    val syncingVitalBenIds: Flow<List<Long>> = rowBadges.syncingVitalBenIds
    val tbScreeningBenIds: Flow<List<Long>> = rowBadges.tbScreeningBenIds
    val unsyncedTbScreeningBenIds: Flow<List<Long>> = rowBadges.unsyncedTbScreeningBenIds
    val syncingTbScreeningBenIds: Flow<List<Long>> = rowBadges.syncingTbScreeningBenIds
    val generalOpdBenIds: Flow<List<Long>> = rowBadges.generalOpdBenIds
    val unsyncedGeneralOpdBenIds: Flow<List<Long>> = rowBadges.unsyncedGeneralOpdBenIds
    val syncingGeneralOpdBenIds: Flow<List<Long>> = rowBadges.syncingGeneralOpdBenIds
    val anthropometryFilledBenIds: Flow<List<Long>> = rowBadges.anthropometryBenIds
    // Contact tracing / TPT badges for the loaded rows only (the whole response tables are
    // read otherwise), built into sets off Main so the adapter doesn't convert on every emission.
    private fun loadedSet(query: (Set<Long>) -> Flow<List<Long>>): Flow<Set<Long>> =
        rowBadges.loadedIds.flatMapLatest { ids -> if (ids.isEmpty()) flowOf(emptyList()) else query(ids) }
            .map { benIds -> benIds.toHashSet() }.flowOn(Dispatchers.Default)

    val contactFollowUpDoneBenIds: Flow<Set<Long>> = loadedSet { contactTracingRepo.observeContactFollowUpDoneBenIds(it) }
    val tptFollowUpDoneBenIds: Flow<Set<Long>> = loadedSet { contactTracingRepo.observeTptFollowUpTargetReachedBenIds(it) }
    val tptEligibleBenIds: Flow<Set<Long>> = loadedSet { contactTracingRepo.observeTptEligibleBenIds(it) }
    val tptRegistrationDoneBenIds: Flow<Set<Long>> = loadedSet { contactTracingRepo.observeTptRegistrationDoneBenIds(it) }

    /** Diagnosis = TB_DIAGNOSTICS (new saves) OR TB_SUSPECTED (legacy saves), for the loaded rows. */
    val diagnosisBenIds: Flow<List<Long>> = rowBadges.diagnosisBenIds

    private val _abha = MutableLiveData<String?>()
    val abha: LiveData<String?>
        get() = _abha

    private val _benId = MutableLiveData<Long?>()
    val benId: LiveData<Long?>
        get() = _benId

    private val _benRegId = MutableLiveData<Long?>()
    val benRegId: LiveData<Long?>
        get() = _benRegId

    fun filterText(text: String) {
        viewModelScope.launch {
            expandToBlock.emit(false)
            filterOrg.emit(text)
        }
    }

    fun expandSearchToBlock() {
        viewModelScope.launch {
            expandToBlock.emit(true)
        }
    }

    fun filterType(type: Int) {
        viewModelScope.launch {
            kindOrg.emit(type)
        }

    }

    fun filterVulnerability(code: String) {
        _vulnerabilityCode.value = code
    }

    fun fetchAbha(benId: Long) {
        _abha.value = null
        _benRegId.value = null
        _benId.value = benId
        viewModelScope.launch {
            benRepo.getBenFromId(benId)?.let {
                _benRegId.value = it.benRegId
            }
        }
    }

    suspend fun getBenFromId(benId: Long):Long{
        var benRegId = 0L
             val result = benRepo.getBenFromId(benId)
             if (result != null) {
                 benRegId = result.benRegId
             }
         return benRegId
    }
    fun resetBenRegId() {
        _benRegId.value = null
    }

    fun downloadCsv(context: Context) {
        viewModelScope.launch {
            val users = recordsRepo.searchBenOnce(filterOrg.value, kindOrg.value, sourceFromArgs, vulnerabilityCode = _vulnerabilityCode.value)
            if (users.isNotEmpty()) {
                createCsvFile(context, users)
            } else {
                Toast.makeText(context, context.getString(R.string.csv_no_data_to_export), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun createCsvFile(context: Context, users: List<BenBasicDomain>): File? {
        return try {
            val fileName = "ABHAUsers_${System.currentTimeMillis()}.csv"
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadsDir.exists()) downloadsDir.mkdirs()

            val file = File(downloadsDir, fileName)

            FileWriter(file).use { writer ->

                writer.append("Ben ID,Beneficiary Name,Mobile,ABHA ID,Age,IsNewAbha,RCH ID\n")
                for (user in users) {
                    writer.append("${user.benId}\t,${user.benFullName},${user.mobileNo},${user.abhaId},${user.age},${user.isNewAbha},${user.rchId}\t\n")
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)

            Toast.makeText(context, context.getString(R.string.csv_downloaded, file.name), Toast.LENGTH_LONG).show()

            file
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    val allTbDiagnostics: Flow<org.piramalswasthya.stoptb.ui.TbDiagnosticsSnapshot> =
        rowBadges.tbDiagnostics

    val allTbScreening: Flow<List<TbScreeningSymptoms>> =
        rowBadges.tbScreeningSymptoms

    // Clinical Assessment cards: TB_SUSPECTED for the loaded rows only (was the whole table).
    val allTbSuspected: Flow<List<TBSuspectedCache>> =
        rowBadges.loadedIds.flatMapLatest { ids -> if (ids.isEmpty()) flowOf(emptyList()) else tbRepo.tbSuspectedFor(ids) }

    sealed class OrderActionResult {
        object Idle : OrderActionResult()
        object Loading : OrderActionResult()
        data class Success(@StringRes val messageRes: Int, val orderType: DiagnosticOrderType? = null) : OrderActionResult()

        /**
         * [messageRes] when the app wrote the message (formatted with [messageArg] if set);
         * otherwise [detail] is the repository's text.
         */
        data class Error(
            @StringRes val messageRes: Int? = null,
            val detail: String? = null,
            val isNetworkFailure: Boolean = false,
            val messageArg: String? = null
        ) : OrderActionResult()
    }

    private val _orderActionState = MutableStateFlow<OrderActionResult>(OrderActionResult.Idle)
    val orderActionState: StateFlow<OrderActionResult> = _orderActionState.asStateFlow()

    fun resetOrderActionState() {
        _orderActionState.value = OrderActionResult.Idle
    }

    /*retry referral loading spinner */
    private val _retryingBenIds = MutableStateFlow<List<Long>>(emptyList())
    val retryingBenIds: StateFlow<List<Long>> = _retryingBenIds.asStateFlow()

    /** CXR Assessment "Create New Order" taps in flight, per card ([CxrRetest.newOrderKey]). */
    private val _creatingOrderKeys = MutableStateFlow<Set<String>>(emptySet())
    val creatingOrderKeys: StateFlow<Set<String>> = _creatingOrderKeys.asStateFlow()

    fun retryTest(benId: Long, orderType: DiagnosticOrderType, context: Context) {
        if (_retryingBenIds.value.contains(benId)) return
        _retryingBenIds.value += benId
        viewModelScope.launch {
            try {
                val existingBeforePush = tbRepo.getTBDiagnosticsById(benId)
                val statusBeforePush = existingBeforePush?.orderStatusFor(orderType.wireValue)
                val orderIdBeforePush = existingBeforePush?.orderIdFor(orderType.wireValue)
                if (statusBeforePush.equals("PENDING", ignoreCase = true) && orderIdBeforePush.isRealOrderId()) {
                    _orderActionState.value = OrderActionResult.Success(
                        R.string.order_action_already_created, orderType
                    )
                    return@launch
                }
                val pushActive = withContext(Dispatchers.IO) {
                    WorkerUtils.isDiagnosticOrderPushActive(context, benId)
                }
                if (pushActive) {
                    _orderActionState.value = OrderActionResult.Error(R.string.order_action_push_in_progress)
                    return@launch
                }
                _orderActionState.value = OrderActionResult.Loading
                // A declined referral whose push failed is retried as the decline, never as an order.
                val declineReason = existingBeforePush?.declineToResendFor(orderType.wireValue)
                val response = tbRepo.createOrder(
                    benId, orderType.wireValue, reasonForRefusal = declineReason, onlyIfNoLiveOrder = true
                )
                if (response is NetworkResponse.Success) {
                    WorkerUtils.triggerDiagnosticResultPollWorker(context)
                    // The call can succeed while the server returns the order itself as FAILED.
                    val stored = tbRepo.getTBDiagnosticsById(benId)
                    val storedOrderId = stored?.orderIdFor(orderType.wireValue)
                    _orderActionState.value = retryOutcome(
                        orderType = orderType,
                        storedStatus = stored?.orderStatusFor(orderType.wireValue),
                        storedError = stored?.orderErrorFor(orderType.wireValue),
                        // Skipped because another push created the order first: nothing new was made.
                        sameOrderAsBefore = response.data == LIVE_ORDER_KEPT ||
                            (declineReason == null && storedOrderId.isRealOrderId() && storedOrderId == orderIdBeforePush),
                        declineResent = declineResent(declineReason, response.data)
                    )
                } else {
                    val errorMsg = (response as? NetworkResponse.Error)?.message?.takeIf { it.isNotBlank() }
                    _orderActionState.value = if (errorMsg == null) {
                        OrderActionResult.Error(R.string.order_action_create_failed)
                    } else {
                        OrderActionResult.Error(detail = errorMsg, isNetworkFailure = isNetworkFailure(errorMsg))
                    }
                }
            } finally {
                _retryingBenIds.value -= benId
            }
        }
    }

    // Routed through the DiagnosticOrderPushWorker chain (serialized per benId) instead of a
    // direct createOrder() call, so two quick taps can't create a duplicate order. The spinner is
    // held here only until the queued work shows up in the screen's pushing set.
    fun createNewOrder(benId: Long, orderType: DiagnosticOrderType, context: Context) {
        if (sourceFromArgs == CxrRetest.CXR_LIST_SOURCE) {
            createCxrNewOrder(benId, orderType, context)
            return
        }
        if (_retryingBenIds.value.contains(benId)) return
        _retryingBenIds.value += benId
        viewModelScope.launch {
            try {
                val stored = tbRepo.getTBDiagnosticsById(benId)
                // The card offers this only for a CLOSED order. Anything else means the card was
                // stale (the new order already exists, or its push failed): nothing is queued.
                if (!canReorder(stored, orderType.wireValue)) {
                    _orderActionState.value = OrderActionResult.Success(R.string.order_action_already_created, orderType)
                    return@launch
                }
                // A tap queued behind another push is skipped once that push makes a live order.
                val replacingOrderId = stored?.orderIdFor(orderType.wireValue)
                WorkerUtils.triggerDiagnosticOrderPushWorkers(
                    context, benId, listOf(orderType.wireValue), Reorder(replacingOrderId)
                )
                _orderActionState.value = OrderActionResult.Success(R.string.order_action_new_order_queued, orderType)
                val pushes = WorkerUtils.diagnosticOrderPushBenIds(context)
                val queued = withTimeoutOrNull(PUSH_VISIBLE_TIMEOUT_MS) { pushes.first { pushing -> benId in pushing } }
                // Held until the push ends, so the card never sees a gap between this marker and
                // its own view of the push set.
                if (queued != null) pushes.first { pushing -> benId !in pushing }
            } finally {
                _retryingBenIds.value -= benId
            }
        }
    }

    // CXR Assessment: the same push as createNewOrder, but busy per card (benId + order type) so a
    // beneficiary's X-ray and NAAT cards spin and accept taps on their own. The card offers Create
    // New Order while no new order is under way (none yet, or the earlier one COMPLETED / CLOSED),
    // so canReorder's CLOSED-only rule doesn't apply; Reorder still drops a second tap's push.
    private fun createCxrNewOrder(benId: Long, orderType: DiagnosticOrderType, context: Context) {
        val key = CxrRetest.newOrderKey(benId, orderType)
        if (key in _creatingOrderKeys.value) return
        _creatingOrderKeys.update { it + key }
        viewModelScope.launch {
            try {
                val stored = tbRepo.getTBDiagnosticsById(benId)
                val inProgress = CxrRetest.orderCardSource(
                    orderType, stored?.xrayOrderStatus, stored?.trueNatOrderStatus
                ) != CxrRetest.CXR_LIST_SOURCE
                if (inProgress) {
                    _orderActionState.value = OrderActionResult.Success(R.string.order_action_already_created, orderType)
                    return@launch
                }
                val replacingOrderId = stored?.orderIdFor(orderType.wireValue)
                WorkerUtils.triggerDiagnosticOrderPushWorkers(
                    context, benId, listOf(orderType.wireValue),
                    Reorder(replacingOrderId, keepOrderOnFailure = true)
                )
                _orderActionState.value = OrderActionResult.Success(R.string.order_action_new_order_queued, orderType)
                val pushes = WorkerUtils.diagnosticOrderPushBenIds(context)
                val queued = withTimeoutOrNull(PUSH_VISIBLE_TIMEOUT_MS) { pushes.first { pushing -> benId in pushing } }
                if (queued != null) {
                    pushes.first { pushing -> benId !in pushing }
                    // A failed push leaves the earlier order as it was (Reorder.keepOrderOnFailure):
                    // the card offers Create New Order again, so say the tap made no order.
                    val after = tbRepo.getTBDiagnosticsById(benId)
                    val noNewOrder = after?.orderIdFor(orderType.wireValue) == replacingOrderId &&
                        CxrRetest.orderCardSource(
                            orderType, after?.xrayOrderStatus, after?.trueNatOrderStatus
                        ) == CxrRetest.CXR_LIST_SOURCE
                    if (noNewOrder) {
                        _orderActionState.value = OrderActionResult.Error(R.string.order_action_cxr_order_not_created)
                    }
                }
            } finally {
                _creatingOrderKeys.update { it - key }
            }
        }
    }
}

/** Create New Order replaces a CLOSED order only. */
internal fun canReorder(stored: TBDiagnosticsCache?, testType: String): Boolean =
    stored?.orderStatusFor(testType).equals(OrderStatus.CLOSED.name, ignoreCase = true)

/** A skipped retry (another push made the order first) sent no decline. */
internal fun declineResent(declineReason: String?, responseData: String?): Boolean =
    declineReason != null && responseData != LIVE_ORDER_KEPT

/**
 * Toast after a Retry Referral call the server accepted: the order it returned may itself be FAILED
 * (e.g. the vendor rejected the patient's details), in which case that reason is shown instead.
 */
internal fun retryOutcome(
    orderType: DiagnosticOrderType,
    storedStatus: String?,
    storedError: String?,
    sameOrderAsBefore: Boolean = false,
    declineResent: Boolean = false
): AllBenViewModel.OrderActionResult = when {
    storedStatus.equals(OrderStatus.FAILED.name, ignoreCase = true) -> {
        val reason = storedError?.trim()?.takeIf { it.isNotEmpty() }
        if (reason == null) {
            AllBenViewModel.OrderActionResult.Error(R.string.order_action_order_failed)
        } else {
            AllBenViewModel.OrderActionResult.Error(R.string.order_action_order_failed_reason, messageArg = reason)
        }
    }
    declineResent -> AllBenViewModel.OrderActionResult.Success(R.string.order_action_decline_sent, orderType)
    // The server already held this order (or another push created it first): nothing new was made.
    sameOrderAsBefore -> AllBenViewModel.OrderActionResult.Success(R.string.order_action_already_created, orderType)
    else -> AllBenViewModel.OrderActionResult.Success(R.string.order_action_new_order_created, orderType)
}

/**
 * The repository passes a failed request on as the exception's message only. These are the
 * platform/OkHttp exception messages (never translated), not text shown to the user.
 */
internal fun isNetworkFailure(errorMessage: String): Boolean = NETWORK_FAILURE_MARKERS.any { marker ->
    errorMessage.contains(marker, ignoreCase = true)
}

private val NETWORK_FAILURE_MARKERS = listOf(
    "Unable to resolve host",
    "failed to connect",
    "timeout",
    "timed out",
    "Network is unreachable",
    "No address associated with hostname"
)

private data class BenListQuery(
    val text: String,
    val kind: Int,
    val expanded: Boolean,
    val vulnerabilityCode: String
)