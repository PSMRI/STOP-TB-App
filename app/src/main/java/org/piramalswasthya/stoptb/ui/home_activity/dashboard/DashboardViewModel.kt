package org.piramalswasthya.stoptb.ui.home_activity.dashboard

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.DashboardBreakdownCounts
import org.piramalswasthya.stoptb.model.DashboardMtbOutcome
import org.piramalswasthya.stoptb.model.mtbClassCounts
import org.piramalswasthya.stoptb.model.mtbPositiveOnly
import org.piramalswasthya.stoptb.model.rifClassCounts
import org.piramalswasthya.stoptb.model.LocationEntity
import java.util.Calendar
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.dao.VillageHeadcount
import org.piramalswasthya.stoptb.utils.throttledQuery
import javax.inject.Inject

data class TbGenderBreakdown(
    val total: Int = 0,
    val male: Int = 0,
    val female: Int = 0,
    val pregnant: Int = 0,
    val children: Int = 0,
    val others: Int = 0,
    val seniorCitizen: Int = 0,
    val mtbClassCounts: Map<Int, List<Int>> = emptyMap(),
    val rifClassCounts: Map<Int, List<Int>> = emptyMap()
)

data class CoverageStats(
    val population: Int = 0,
    val screened: Int = 0,
    val unscreened: Int = 0,
) {
    val coveragePercent: Int
        get() = if (population <= 0) 0 else ((screened * 100f) / population).toInt()

    val unscreenedPercent: Int
        get() = if (population <= 0) 0 else ((unscreened * 100f) / population).toInt()
}

data class DashboardFilterState(
    val districtId: Int = 0,
    val blockId: Int = 0,
    val periodKey: String = DashboardViewModel.PERIOD_ALL,
)

// data class PositiveNegativeCount(
//     val positive: Int = 0,
//     val negative: Int = 0,
// ) {
//     val total: Int get() = positive + negative
// }

// data class TbPositiveNegativeBreakdown(
//     val total: PositiveNegativeCount = PositiveNegativeCount(),
//     val male: PositiveNegativeCount = PositiveNegativeCount(),
//     val female: PositiveNegativeCount = PositiveNegativeCount(),
//     val children: PositiveNegativeCount = PositiveNegativeCount(),
//     val others: PositiveNegativeCount = PositiveNegativeCount(),
// )

// private enum class PositiveNegativeGroup {
//     TOTAL,
//     MALE,
//     FEMALE,
//     CHILDREN,
//     OTHERS
// }

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val benDao: BenDao,
    private val tbDao: TBDao,
    private val preferenceDao: PreferenceDao,
    private val database: InAppDb,
    @ApplicationContext context: Context,
) : ViewModel() {

    // Last numbers per filter, shown at once while they are recomputed. Aggregates only.
    private val lastCounts = context.getSharedPreferences("dashboard_counts", Context.MODE_PRIVATE)

    companion object {
        const val PERIOD_TODAY = "today"
        const val PERIOD_YESTERDAY = "yesterday"
        const val PERIOD_WEEK = "week"
        const val PERIOD_MONTH = "month"
        const val PERIOD_ALL = "all"
        const val PERIOD_MONTH_PREFIX = "month_"

        fun monthPeriodKey(month: Int): String = "$PERIOD_MONTH_PREFIX$month"

        // A full pass over all tiles is minutes of work at 1M; refresh at most once a minute.
        private const val REFRESH_MS = 60_000L
        private val DASHBOARD_TABLES = arrayOf(
            "BENEFICIARY", "HOUSEHOLD", "TB_SCREENING", "TB_SUSPECTED", "TB_DIAGNOSTICS",
            "TB_CONFIRMED_TREATMENT", "BEN_VITALS", "t_form_response", "t_question_response"
        )
    }

    private val _filters = MutableLiveData(DashboardFilterState())
    val filters: LiveData<DashboardFilterState> get() = _filters

    val villageList: List<LocationEntity>
        get() = preferenceDao.getLoggedInUser()?.villages.orEmpty()

    fun villageDisplayName(village: LocationEntity): String {
        val villageName = village.name.substringBefore("(").trim()
        val localized = when (preferenceDao.getCurrentLanguage()) {
            Languages.HINDI -> village.nameHindi
            Languages.ASSAMESE -> village.nameAssamese
            else -> villageName
        }
        return localized?.takeIf { it.isNotBlank() } ?: villageName
    }

    fun selectedVillageName(): String? {
        val village = preferenceDao.getLocationRecord()?.village ?: return null
        return villageDisplayName(village)
    }

    val districtList: List<LocationEntity>
        get() = preferenceDao.getLoggedInUser()?.district?.let { listOf(it) }.orEmpty()

    val blockList: List<LocationEntity>
        get() = preferenceDao.getLoggedInUser()?.block?.let { listOf(it) }.orEmpty()

    val periodKeys: List<String> = listOf(
        PERIOD_ALL,
        PERIOD_TODAY,
        PERIOD_YESTERDAY,
        PERIOD_WEEK,
        PERIOD_MONTH,
    ) + (Calendar.JANUARY..Calendar.DECEMBER).map { monthPeriodKey(it) }

    // Dashboard data
    private val _tbScreening = MutableLiveData(TbGenderBreakdown())
    val tbScreening: LiveData<TbGenderBreakdown> get() = _tbScreening

    private val _presumptiveTb = MutableLiveData(TbGenderBreakdown())
    val presumptiveTb: LiveData<TbGenderBreakdown> get() = _presumptiveTb

    private val _pastHistoryTb = MutableLiveData(TbGenderBreakdown())
    val pastHistoryTb: LiveData<TbGenderBreakdown> get() = _pastHistoryTb

    private val _antiTbDrugs = MutableLiveData(TbGenderBreakdown())
    val antiTbDrugs: LiveData<TbGenderBreakdown> get() = _antiTbDrugs

    // private val _tbSuspected = MutableLiveData(TbGenderBreakdown())
    // val tbSuspected: LiveData<TbGenderBreakdown> get() = _tbSuspected

    private val _tbConfirmed = MutableLiveData(TbGenderBreakdown())
    val tbConfirmed: LiveData<TbGenderBreakdown> get() = _tbConfirmed

    private val _digitalChestXray = MutableLiveData(TbGenderBreakdown())
    val digitalChestXray: LiveData<TbGenderBreakdown> get() = _digitalChestXray

    private val _sputumCollection = MutableLiveData(TbGenderBreakdown())
    val sputumCollection: LiveData<TbGenderBreakdown> get() = _sputumCollection

    private val _trueNat = MutableLiveData(TbGenderBreakdown())
    val trueNat: LiveData<TbGenderBreakdown> get() = _trueNat

    private val _rif = MutableLiveData(TbGenderBreakdown())
    val rif: LiveData<TbGenderBreakdown> get() = _rif

    private val _liquidCulture = MutableLiveData(TbGenderBreakdown())
    val liquidCulture: LiveData<TbGenderBreakdown> get() = _liquidCulture

    private val _hwcReferral = MutableLiveData(TbGenderBreakdown())
    val hwcReferral: LiveData<TbGenderBreakdown> get() = _hwcReferral

    private val _nikshayCount = MutableLiveData(TbGenderBreakdown())
    val nikshayCount: LiveData<TbGenderBreakdown> get() = _nikshayCount

    private val _abhaCount = MutableLiveData(TbGenderBreakdown())
    val abhaCount: LiveData<TbGenderBreakdown> get() = _abhaCount

    private val _tpt = MutableLiveData(TptDashboardCounts())
    val tpt: LiveData<TptDashboardCounts> get() = _tpt

    private val _coverage = MutableLiveData(CoverageStats())
    val coverage: LiveData<CoverageStats> get() = _coverage

    private var collectJobs = mutableListOf<Job>()

    /**
     * True only while the dashboard page is RESUMED (the visible ViewPager2 page).
     * ViewPager2 keeps the off-screen page STARTED, so LiveData observers alone would keep
     * ~70 Room COUNT queries re-running on every write while the user is elsewhere. When the
     * page is hidden the queries are cancelled; the last values stay on screen and are
     * refreshed as soon as the page becomes visible again.
     */
    private val dashboardVisible = MutableStateFlow(false)

    fun setDashboardVisible(visible: Boolean) {
        dashboardVisible.value = visible
    }

    private var loadedVillageId: Int? = null

    fun refreshCurrentVillage() {
        if (loadedVillageId != preferenceDao.getLocationRecord()?.village?.id) {
            loadDashboardData()
        }
    }

    init {
        loadDashboardData()
    }

    fun applyFilters(state: DashboardFilterState) {
        _filters.value = state
        loadDashboardData()
    }

    private fun idsForVillage(village: LocationEntity): List<Int> {
        val parsed = Regex("\\((\\d+)\\)").find(village.name)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return listOfNotNull(village.id.takeIf { it != 0 }, parsed).distinct().ifEmpty { listOf(village.id) }
    }

    private fun getTimeRange(): Pair<Long, Long> {
        val period = _filters.value?.periodKey ?: PERIOD_ALL
        val cal = Calendar.getInstance()

        fun startOfDay(calendar: Calendar): Long {
            calendar.set(Calendar.HOUR_OF_DAY, 0)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar.timeInMillis
        }

        fun endOfDay(calendar: Calendar): Long {
            calendar.set(Calendar.HOUR_OF_DAY, 23)
            calendar.set(Calendar.MINUTE, 59)
            calendar.set(Calendar.SECOND, 59)
            calendar.set(Calendar.MILLISECOND, 999)
            return calendar.timeInMillis
        }

        val range = when (period) {
            PERIOD_TODAY -> {
                val start = startOfDay(cal)
                val end = endOfDay(cal)
                Pair(start, end)
            }
            PERIOD_YESTERDAY -> {
                cal.add(Calendar.DAY_OF_MONTH, -1)
                val start = startOfDay(cal)
                val end = endOfDay(cal)
                Pair(start, end)
            }
            PERIOD_WEEK -> {
                cal.firstDayOfWeek = Calendar.MONDAY
                cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                if (cal.timeInMillis > System.currentTimeMillis()) {
                    cal.add(Calendar.WEEK_OF_YEAR, -1)
                }
                val start = startOfDay(cal)
                val endCal = Calendar.getInstance()
                Pair(start, endOfDay(endCal))
            }
            PERIOD_MONTH -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                val start = startOfDay(cal)
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                Pair(start, endOfDay(cal))
            }
            else -> {
                if (!period.startsWith(PERIOD_MONTH_PREFIX)) return Pair(0L, 0L)
                val month = period.removePrefix(PERIOD_MONTH_PREFIX).toIntOrNull()
                if (month == null || month !in Calendar.JANUARY..Calendar.DECEMBER) {
                    Pair(0L, 0L)
                } else {
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.MONTH, month)
                    val start = startOfDay(cal)
                    cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                    Pair(start, endOfDay(cal))
                }
            }
        }
        return range
    }



    private fun loadDashboardData() {
        // Cancel previous collectors
        collectJobs.forEach { it.cancel() }
        collectJobs.clear()

        val (startTime, endTime) = getTimeRange()
        val selectedVillage = preferenceDao.getLocationRecord()?.village
        val previousVillageId = loadedVillageId
        loadedVillageId = selectedVillage?.id
        if (selectedVillage == null) {
            clearDashboardCounts()
            return
        }
        val selectedVillageId = selectedVillage.id
        val villageName = selectedVillage.name.substringBefore("(").trim()
        val villageIds = idsForVillage(selectedVillage)
            .filter { it != 0 }.ifEmpty { listOf(-1) }
        val assignedVillageIds = if (villageIds.size == 1) {
            listOf(villageIds.first(), villageIds.first())
        } else {
            villageIds
        }
        // Match the home Total Population card, which uses the service village ID.
        val populationVillageId = selectedVillageId.takeIf { it != 0 } ?: -1
        val populationIds = listOf(populationVillageId, populationVillageId)
        val filterKey = "$startTime:$endTime:$selectedVillageId"

        if (previousVillageId != selectedVillageId) clearUncachedVillageCounts(filterKey)

        // One query per tile, run one after another (coverage first) instead of ~25 at once: at
        // 1M every tile scans all TB records, and together they held every query thread for
        // minutes. Each number is posted and cached as soon as it is ready.
        val steps = listOf(
            coverageStep(filterKey) { benDao.getVillageHeadcount(populationIds).first() },
            sectionStep(filterKey, "screening", _tbScreening) { tbDao.getDashboardTbScreeningBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "presumptive", _presumptiveTb) { tbDao.getDashboardPresumptiveTbBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "confirmed", _tbConfirmed) { benDao.getDashboardTbConfirmedBreakdown(assignedVillageIds, startTime, endTime).first() },
            sectionStep(filterKey, "pastHistory", _pastHistoryTb) { tbDao.getDashboardPastHistoryTbBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "antiTb", _antiTbDrugs) { tbDao.getDashboardAntiTbDrugsBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "xray", _digitalChestXray) { tbDao.getDashboardDigitalChestXRayBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "sputum", _sputumCollection) { tbDao.getDashboardSputumCollectionBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            mtbStep(filterKey, assignedVillageIds, villageName, startTime, endTime),
            sectionStep(filterKey, "liquidCulture", _liquidCulture) { tbDao.getDashboardLiquidCultureBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "hwc", _hwcReferral) { tbDao.getDashboardHwcReferralBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "nikshay", _nikshayCount) { tbDao.getDashboardNikshayBreakdown(assignedVillageIds, villageName, startTime, endTime).first() },
            sectionStep(filterKey, "abha", _abhaCount) { benDao.getDashboardAbhaBreakdown(assignedVillageIds, startTime, endTime).first() },
            tptStep(filterKey) {
                val rows = tbDao.getDashboardTptRows(assignedVillageIds, villageName)
                // Counting can take a while for a large village; keep it off the main thread.
                withContext(Dispatchers.Default) {
                    TptDashboardCalculator.compute(rows, startTime, endTime, System.currentTimeMillis())
                }
            },
        )

        // Re-run only while the page is visible, and at most once per REFRESH_MS after writes:
        // during sync the tables change every few seconds.
        collectJobs += viewModelScope.launch {
            dashboardVisible.collectLatest { visible ->
                if (visible) database.throttledQuery(DASHBOARD_TABLES, REFRESH_MS) { steps.forEach { it() } }.collect {}
            }
        }
    }

    private fun coverageStep(filterKey: String, query: suspend () -> VillageHeadcount): suspend () -> Unit {
        val key = "$filterKey:coverage"
        cached(key, 2)?.let { (population, unscreened) -> _coverage.value = coverageOf(population, unscreened) }
        return {
            val headcount = query()
            _coverage.value = coverageOf(headcount.population, headcount.unscreened)
            save(key, listOf(headcount.population, headcount.unscreened))
        }
    }

    private fun clearUncachedVillageCounts(filterKey: String) {
        if (cached("$filterKey:coverage", 2) == null) _coverage.value = CoverageStats()
        listOf(
            "screening" to _tbScreening,
            "presumptive" to _presumptiveTb,
            "confirmed" to _tbConfirmed,
            "pastHistory" to _pastHistoryTb,
            "antiTb" to _antiTbDrugs,
            "xray" to _digitalChestXray,
            "sputum" to _sputumCollection,
            "trueNat" to _trueNat,
            "rif" to _rif,
            "liquidCulture" to _liquidCulture,
            "hwc" to _hwcReferral,
            "nikshay" to _nikshayCount,
            "abha" to _abhaCount,
        ).forEach { (name, target) ->
            if (cached("$filterKey:$name", 7) == null) target.value = TbGenderBreakdown()
        }
        if (cached("$filterKey:tpt", TptDashboardCounts.CACHE_SIZE) == null) _tpt.value = TptDashboardCounts()
    }

    private fun clearDashboardCounts() {
        _coverage.value = CoverageStats()
        listOf(
            _tbScreening, _presumptiveTb, _tbConfirmed, _pastHistoryTb, _antiTbDrugs,
            _digitalChestXray, _sputumCollection, _trueNat, _rif, _liquidCulture, _hwcReferral,
            _nikshayCount, _abhaCount,
        ).forEach { it.value = TbGenderBreakdown() }
        _tpt.value = TptDashboardCounts()
    }

    private fun coverageOf(population: Int, unscreened: Int) = CoverageStats(
        population = population,
        screened = (population - unscreened).coerceAtLeast(0),
        unscreened = unscreened,
    )

    private fun mtbStep(filterKey: String, ids: List<Int>, village: String, start: Long, end: Long): suspend () -> Unit {
        val mtbKey = "$filterKey:trueNat"
        val rifKey = "$filterKey:rif"
        // Cached totals contain no outcomes. Show zero outcome counts until the actual query completes.
        _trueNat.value = cached(mtbKey, 7)?.let { TbGenderBreakdown(it[0], it[1], it[2], it[3], it[4], it[5], it[6]) }
            ?: TbGenderBreakdown()
        _rif.value = cached(rifKey, 7)?.let { TbGenderBreakdown(it[0], it[1], it[2], it[3], it[4], it[5], it[6]) }
            ?: TbGenderBreakdown()
        return {
            val rows = tbDao.getDashboardMtbOutcomes(ids, village, start, end).first()
            val mtb = genderTotals(rows).copy(mtbClassCounts = rows.mtbClassCounts())
            // RIF is tested only on MTB-positive samples, so the tile counts those rows alone.
            val positives = rows.mtbPositiveOnly()
            val rif = genderTotals(positives).copy(rifClassCounts = positives.rifClassCounts())
            if (_trueNat.value != mtb) _trueNat.value = mtb
            if (_rif.value != rif) _rif.value = rif
            save(mtbKey, with(mtb) { listOf(total, male, female, pregnant, children, others, seniorCitizen) })
            save(rifKey, with(rif) { listOf(total, male, female, pregnant, children, others, seniorCitizen) })
        }
    }

    private fun genderTotals(rows: List<DashboardMtbOutcome>) = TbGenderBreakdown(
        total = rows.sumOf { it.count },
        male = rows.filter { it.gender == "MALE" }.sumOf { it.count },
        female = rows.filter { it.gender == "FEMALE" }.sumOf { it.count },
        pregnant = rows.filter { it.isPregnant }.sumOf { it.count },
        children = rows.filter { it.isChild }.sumOf { it.count },
        others = rows.filter { it.gender != "MALE" && it.gender != "FEMALE" }.sumOf { it.count },
        seniorCitizen = rows.filter { it.isSenior }.sumOf { it.count },
    )

    private fun sectionStep(
        filterKey: String,
        name: String,
        target: MutableLiveData<TbGenderBreakdown>,
        query: suspend () -> DashboardBreakdownCounts,
    ): suspend () -> Unit {
        val key = "$filterKey:$name"
        cached(key, 7)?.let { target.value = TbGenderBreakdown(it[0], it[1], it[2], it[3], it[4], it[5], it[6]) }
        return {
            val c = query()
            val breakdown = TbGenderBreakdown(
                total = c.total, male = c.male, female = c.female, pregnant = c.pregnant,
                children = c.children, others = c.others, seniorCitizen = c.seniorCitizen
            )
            if (target.value != breakdown) target.value = breakdown
            save(key, with(breakdown) { listOf(total, male, female, pregnant, children, others, seniorCitizen) })
        }
    }

    private fun tptStep(filterKey: String, query: suspend () -> TptDashboardCounts): suspend () -> Unit {
        val key = "$filterKey:tpt"
        cached(key, TptDashboardCounts.CACHE_SIZE)?.let { values ->
            TptDashboardCounts.fromCache(values)?.let { _tpt.value = it }
        }
        return {
            val counts = query()
            if (_tpt.value != counts) _tpt.value = counts
            save(key, counts.toCache())
        }
    }

    private fun cached(key: String, size: Int): List<Int>? =
        lastCounts.getString(key, null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == size }

    private fun save(key: String, values: List<Int>) {
        lastCounts.edit().putString(key, values.joinToString(",")).apply()
    }


    // private fun collectPositiveNegativeBreakdown(
    //     target: MutableLiveData<TbPositiveNegativeBreakdown>,
    //     countQuery: (gender: String, isChild: Int, positive: Int) -> Flow<Int>,
    // ) {
    //     collectPositiveNegativeGroup(target, PositiveNegativeGroup.TOTAL, "", 0, countQuery)
    //     collectPositiveNegativeGroup(target, PositiveNegativeGroup.MALE, "MALE", 0, countQuery)
    //     collectPositiveNegativeGroup(target, PositiveNegativeGroup.FEMALE, "FEMALE", 0, countQuery)
    //     collectPositiveNegativeGroup(target, PositiveNegativeGroup.CHILDREN, "", 1, countQuery)
    //     collectPositiveNegativeGroup(target, PositiveNegativeGroup.OTHERS, "OTHERS", 0, countQuery)
    // }

    // private fun collectPositiveNegativeGroup(
    //     target: MutableLiveData<TbPositiveNegativeBreakdown>,
    //     group: PositiveNegativeGroup,
    //     gender: String,
    //     isChild: Int,
    //     countQuery: (gender: String, isChild: Int, positive: Int) -> Flow<Int>,
    // ) {
    //     collectJobs += viewModelScope.launch {
    //         countQuery(gender, isChild, 1).collect { count ->
    //             val current = target.value ?: TbPositiveNegativeBreakdown()
    //             target.value = current.updateGroup(group) { it.copy(positive = count) }
    //         }
    //     }
    //     collectJobs += viewModelScope.launch {
    //         countQuery(gender, isChild, 0).collect { count ->
    //             val current = target.value ?: TbPositiveNegativeBreakdown()
    //             target.value = current.updateGroup(group) { it.copy(negative = count) }
    //         }
    //     }
    // }

    // private fun TbPositiveNegativeBreakdown.updateGroup(
    //     group: PositiveNegativeGroup,
    //     update: (PositiveNegativeCount) -> PositiveNegativeCount,
    // ): TbPositiveNegativeBreakdown =
    //     when (group) {
    //         PositiveNegativeGroup.TOTAL -> copy(total = update(total))
    //         PositiveNegativeGroup.MALE -> copy(male = update(male))
    //         PositiveNegativeGroup.FEMALE -> copy(female = update(female))
    //         PositiveNegativeGroup.CHILDREN -> copy(children = update(children))
    //         PositiveNegativeGroup.OTHERS -> copy(others = update(others))
    //     }

}
