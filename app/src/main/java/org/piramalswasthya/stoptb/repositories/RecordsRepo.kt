package org.piramalswasthya.stoptb.repositories

import androidx.paging.Pager
import org.piramalswasthya.stoptb.configuration.PendingList
import androidx.paging.PagingConfig
import androidx.paging.PagingSource
import androidx.paging.map
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ActivityRetainedScoped
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.piramalswasthya.stoptb.model.BenBasicCache
import org.piramalswasthya.stoptb.database.room.BenSearchSql
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.paging.NoCountPagingSource
import org.piramalswasthya.stoptb.database.room.paging.RankedSearchPages
import org.piramalswasthya.stoptb.database.room.dao.DataMissingBenInfoDao
import org.piramalswasthya.stoptb.database.room.dao.HouseholdDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.BenBasicDomain
import org.piramalswasthya.stoptb.model.BenWithTbScreeningCache
import org.piramalswasthya.stoptb.model.BenWithTbSuspectedCache
import org.piramalswasthya.stoptb.model.HouseholdBasicCache
import org.piramalswasthya.stoptb.helpers.searchRank
import org.piramalswasthya.stoptb.utils.HelperUtil
import kotlinx.coroutines.flow.distinctUntilChanged
import timber.log.Timber
import javax.inject.Inject

@ActivityRetainedScoped
class RecordsRepo @Inject constructor(
    @ApplicationContext private val context: Context,
    private val householdDao: HouseholdDao,
    private val benDao: BenDao,
    private val missingBenInfoDao: DataMissingBenInfoDao,
    private val  preferenceDao: PreferenceDao,
    private val database: InAppDb,
    private val villageCountsRepo: VillageCountsRepo,
) {
//    private val selectedVillage = preferenceDao.getLocationRecord()?.village?.id ?: 0
    private val selectedVillage get() = preferenceDao.getLocationRecord()?.village?.id ?: 0

    private val allVillageIds: List<Int>
        get() = preferenceDao.getLoggedInUser()?.villages
            ?.map { it.id }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(selectedVillage)

    init {
        Timber.d("RecordsRepo INIT: selectedVillage = $selectedVillage, locationRecord = ${preferenceDao.getLocationRecord()}")
    }

    private val localizedResources = HelperUtil.getLocalizedResources(context, preferenceDao.getCurrentLanguage())

    val hhList get() = householdDao.getAllHouseholdWithNumMembers(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }
    val hhListCount get() = householdDao.getAllHouseholdsCount(selectedVillage)
    val doorLockList get() = householdDao.getDoorLockHouseholds(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }
    val doorLockListCount get() = householdDao.getDoorLockHouseholdsCount(selectedVillage)

    // PR 6: All Household paged, searched and sorted in SQL. doorLocked: the door-locked list.
    fun householdsPaged(query: String, doorLocked: Boolean = false) =
        Pager(tbListPagingConfig) {
            rankedSearchSource(query, "HOUSEHOLD", "BENEFICIARY", rankOf = { row: HouseholdBasicCache ->
                val family = row.household.family
                searchRank(query, family?.familyHeadName, family?.familyName, row.household.householdId, family?.familyHeadPhoneNo?.toString())
            },
                idOf = { row -> row.household.householdId },
                exactFirst = RankedSearchPages.ExactFirst(
                    matches = { householdDao.getHouseholdExactMatches(selectedVillage, doorLocked, query.trim(), EXACT_MATCH_CAP) },
                    rest = { shown, limit, offset -> householdDao.getHouseholdsWithNumMembersPage(selectedVillage, doorLocked, query, limit, offset, shown) },
                ),
            ) { limit, offset -> householdDao.getHouseholdsWithNumMembersPage(selectedVillage, doorLocked, query, limit, offset) }
        }
            .flow.map { page -> page.map { row -> row.asBasicDomainModel() } }

    val hhListforAsha get() = householdDao.getAllHouseholdForAshaFamilyMembers(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }

    val childCountsByBen: Flow<Map<Long, Int>> get() =
        benDao.getChildCountsForAllBen(selectedVillage)
            .map { list -> list.associate { it.benId to it.childCount } }

    val householdMemberCounts: Flow<Map<Long, Int>> get() =
        benDao.getHouseholdMemberCounts(selectedVillage)
            .map { list -> list.associate { it.hhId to it.memberCount } }

    val householdHeadNames: Flow<Map<Long, String>> get() =
        benDao.getHouseholdHeadNames(selectedVillage)
            .map { list -> list.associate { it.hhId to it.fullName } }

    // For the rows a list has loaded (LoadedRowBadges ids): same values, without reading the
    // whole village.
    fun childCountsFor(benIds: Set<Long>): Flow<Map<Long, Int>> =
        benDao.getChildCountsForBens(selectedVillage, benIds.toList())
            .map { list -> list.associate { it.benId to it.childCount } }

    fun householdMemberCountsFor(benIds: Set<Long>): Flow<Map<Long, Int>> =
        benDao.getHouseholdMemberCountsForBens(selectedVillage, benIds.toList())
            .map { list -> list.associate { it.hhId to it.memberCount } }

    fun householdHeadNamesFor(benIds: Set<Long>): Flow<Map<Long, String>> =
        benDao.getHouseholdHeadNamesForBens(selectedVillage, benIds.toList())
            .map { list -> list.associate { it.hhId to it.fullName } }

    fun isAnthropometryFilled(benId: Long): Flow<Boolean> =
        benDao.isAnthropometryFilled(benId).distinctUntilChanged()

    /** Sources whose list touches no TB table: 0 All, 1 ABHA, 2 RCH, 3 age 30+, 4 eligible couple. */
    private val sourcesWithoutTbPredicates = setOf(0, 1, 2, 3, 4)

    /** Pending X-ray / NAAT lists: searched like the referral lists they come from. */
    private val PENDING_TEST_SOURCES = setOf(PendingList.NAAT.source, PendingList.CHEST_XRAY.source)

    /**
     * One page of the beneficiary list for [source] (BenSearchQueries has a query per list).
     * vulnerabilityCode only applies to source 11 (Vulnerable Population): "" = All, "TRIBAL",
     * or a risk-factor code; and to Priority Visits, where it is the category: "" = All or a
     * PriorityVisitSql.CATEGORY_* value. A search that has no words to look for lists everyone.
     */
    private suspend fun benListPage(
        source: Int, villageIds: List<Int>, filterType: Int, query: String, vulnerabilityCode: String, limit: Int, offset: Int,
        excludeIds: List<Long> = emptyList(), newestFirst: Boolean = false,
    ): List<BenBasicCache> {
        val fts = BenSearchSql.toFtsQuery(query)
        val q = if (fts.isEmpty()) "" else query
        return when (source) {
            1 -> benDao.abhaBenPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            2 -> benDao.rchBenPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            3 -> benDao.age30PlusPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            4 -> benDao.eligibleCouplePage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            5 -> benDao.hwcReferralPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            6 -> benDao.xrayReferralPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            7 -> benDao.trueNatReferralPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            8 -> benDao.liquidCultureReferralPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            9 -> benDao.tptPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            10 -> benDao.clinicalAssessmentPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            11 -> benDao.vulnerablePopulationPage(villageIds, filterType, q, fts, vulnerabilityCode, limit, offset, excludeIds)
            12 -> benDao.attBenPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            PendingList.NAAT.source ->
                if (newestFirst) benDao.pendingNaatPageNewest(villageIds, filterType, q, fts, limit, offset, excludeIds)
                else benDao.pendingNaatPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            PendingList.CHEST_XRAY.source ->
                if (newestFirst) benDao.pendingXrayPageNewest(villageIds, filterType, q, fts, limit, offset, excludeIds)
                else benDao.pendingXrayPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            PendingList.SYMPTOMATIC.source -> benDao.pendingSymptomaticPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            PendingList.DR_TB.source -> benDao.pendingDrTbPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
            PendingList.PRIORITY_VISITS.source ->
                benDao.priorityVisitsPage(villageIds, filterType, q, fts, vulnerabilityCode, limit, offset, excludeIds)
            else -> benDao.allBenPage(villageIds, filterType, q, fts, limit, offset, excludeIds)
        }
    }

    /**
     * The exact matches (whole word of the name, or the full ID or mobile) of a broad search on
     * list [source], in the list's own rules and order. Read from the search index, so the cost
     * follows the matches, not the list; at most [EXACT_MATCH_CAP], the rest stay in the list. Null when
     * the query has no words.
     */
    private suspend fun benListExactMatches(
        source: Int, villageIds: List<Int>, filterType: Int, query: String, vulnerabilityCode: String,
        newestFirst: Boolean = false,
    ): List<BenBasicCache>? {
        val exact = exactSearchFts(query) ?: return null
        val limit = EXACT_MATCH_CAP
        return when (source) {
            1 -> benDao.abhaBenPage(villageIds, filterType, query, exact, limit, 0)
            2 -> benDao.rchBenPage(villageIds, filterType, query, exact, limit, 0)
            3 -> benDao.age30PlusPage(villageIds, filterType, query, exact, limit, 0)
            4 -> benDao.eligibleCouplePage(villageIds, filterType, query, exact, limit, 0)
            5 -> benDao.hwcReferralMatchesPage(villageIds, filterType, query, exact, limit, 0)
            6 -> benDao.xrayReferralMatchesPage(villageIds, filterType, query, exact, limit, 0)
            7 -> benDao.trueNatReferralMatchesPage(villageIds, filterType, query, exact, limit, 0)
            8 -> benDao.liquidCultureReferralMatchesPage(villageIds, filterType, query, exact, limit, 0)
            9 -> benDao.tptPage(villageIds, filterType, query, exact, limit, 0)
            10 -> benDao.clinicalAssessmentMatchesPage(villageIds, filterType, query, exact, limit, 0)
            11 -> benDao.vulnerablePopulationPage(villageIds, filterType, query, exact, vulnerabilityCode, limit, 0)
            12 -> benDao.attBenPage(villageIds, filterType, query, exact, limit, 0)
            PendingList.NAAT.source ->
                if (newestFirst) benDao.pendingNaatMatchesPageNewest(villageIds, filterType, query, exact, limit, 0)
                else benDao.pendingNaatMatchesPage(villageIds, filterType, query, exact, limit, 0)
            PendingList.CHEST_XRAY.source ->
                if (newestFirst) benDao.pendingXrayMatchesPageNewest(villageIds, filterType, query, exact, limit, 0)
                else benDao.pendingXrayMatchesPage(villageIds, filterType, query, exact, limit, 0)
            PendingList.SYMPTOMATIC.source -> benDao.pendingSymptomaticPage(villageIds, filterType, query, exact, limit, 0)
            PendingList.DR_TB.source -> benDao.pendingDrTbPage(villageIds, filterType, query, exact, limit, 0)
            PendingList.PRIORITY_VISITS.source ->
                benDao.priorityVisitsPage(villageIds, filterType, query, exact, vulnerabilityCode, limit, 0)
            else -> benDao.allBenPage(villageIds, filterType, query, exact, limit, 0)
        }
    }

    /**
     * [BenSearchSql.toExactFtsQuery] of [query], or null when it has no words. Not capped on the
     * whole index: a common name has many matches across villages but few in one list, and each
     * list query reads at most [EXACT_MATCH_CAP] of them (1M: under 15 ms).
     */
    private fun exactSearchFts(query: String): String? =
        BenSearchSql.toExactFtsQuery(query).ifEmpty { null }

    fun searchBenPagedSource(
        query: String,
        filterType: Int,
        source: Int,
        expandToBlock: Boolean = false,
        vulnerabilityCode: String = "",
        // Pending X-ray / NAAT only: newest referral first instead of oldest.
        newestFirst: Boolean = false,
    ): PagingSource<Int, BenBasicCache> {
        val villageIds = if (expandToBlock) allVillageIds else listOf(selectedVillage)
        // Lists without a TB rule don't name a TB table, so TB writes during sync don't reload them.
        val tables = if (source in sourcesWithoutTbPredicates) {
            arrayOf(BEN_VIEW, BenSearchSql.TABLE)
        } else {
            val tbTables = arrayOf(BEN_VIEW, BenSearchSql.TABLE, "BENEFICIARY", "BEN_VITALS", "TB_SUSPECTED", "TB_DIAGNOSTICS", "TB_SCREENING", "TB_BEN_SUMMARY")
            // Priority Visits also depends on the household's fuel and the Contact Follow-Up decision.
            if (source == PendingList.PRIORITY_VISITS.source) {
                tbTables + arrayOf("HOUSEHOLD", "t_form_response", "t_question_response", "t_section_question", "t_question_option")
            } else tbTables
        }
        val narrowMatches: (suspend () -> List<BenBasicCache>?)? =
            if (source in 5..8 || source in PENDING_TEST_SOURCES) ({ referralSearchMatches(source, villageIds, filterType, query, newestFirst) }) else null
        // Pending X-ray / NAAT: own-name matches, then those matched by a relative's name; each in the chosen
        // date order (the matches come in date order and the sort is stable).
        if (source in PENDING_TEST_SOURCES) {
            return rankedSearchSource(
                query, *tables,
                rankOf = { row: BenBasicCache -> if (BenSearchSql.matchesOwnName(query, row.benName, row.benSurname)) 0 else 1 },
                smallMatchSet = narrowMatches,
                idOf = { row -> row.benId },
                exactFirst = RankedSearchPages.ExactFirst(
                    matches = { pendingOwnNameMatches(source, villageIds, filterType, query, newestFirst) },
                    rest = { shown, limit, offset ->
                        benListPage(source, villageIds, filterType, query, vulnerabilityCode, limit, offset, shown, newestFirst)
                    },
                ),
            ) { limit, offset ->
                benListPage(source, villageIds, filterType, query, vulnerabilityCode, limit, offset, newestFirst = newestFirst)
            }
        }
        return rankedSearchSource(
            query, *tables,
            rankOf = { row: BenBasicCache -> benRank(query, row) },
            smallMatchSet = narrowMatches,
            idOf = { row -> row.benId },
            exactFirst = RankedSearchPages.ExactFirst(
                matches = { benListExactMatches(source, villageIds, filterType, query, vulnerabilityCode, newestFirst) },
                rest = { shown, limit, offset ->
                    benListPage(source, villageIds, filterType, query, vulnerabilityCode, limit, offset, shown, newestFirst)
                },
            ),
        ) { limit, offset ->
            benListPage(source, villageIds, filterType, query, vulnerabilityCode, limit, offset, newestFirst = newestFirst)
        }
    }

    /**
     * Every match of a narrow search on referral list [source] (5-8, and the Pending X-ray / NAAT lists), read from the search
     * matches instead of the list's index walk, which reads the whole list to find a few rows
     * (6 s on the tablet at 1M). Null when the search index has more than
     * [REFERRAL_SEARCH_MATCH_CAP] matches: the list then pages in its own order as before.
     */
    private suspend fun referralSearchMatches(
        source: Int, villageIds: List<Int>, filterType: Int, query: String, newestFirst: Boolean = false,
    ): List<BenBasicCache>? {
        val fts = BenSearchSql.toFtsQuery(query)
        if (fts.isEmpty() || benDao.countSearchMatches(fts, REFERRAL_SEARCH_MATCH_CAP + 1) > REFERRAL_SEARCH_MATCH_CAP) return null
        val limit = REFERRAL_SEARCH_MATCH_CAP
        return when (source) {
            5 -> benDao.hwcReferralMatchesPage(villageIds, filterType, query, fts, limit, 0)
            6 -> benDao.xrayReferralMatchesPage(villageIds, filterType, query, fts, limit, 0)
            7 -> benDao.trueNatReferralMatchesPage(villageIds, filterType, query, fts, limit, 0)
            PendingList.NAAT.source ->
                if (newestFirst) benDao.pendingNaatMatchesPageNewest(villageIds, filterType, query, fts, limit, 0)
                else benDao.pendingNaatMatchesPage(villageIds, filterType, query, fts, limit, 0)
            PendingList.CHEST_XRAY.source ->
                if (newestFirst) benDao.pendingXrayMatchesPageNewest(villageIds, filterType, query, fts, limit, 0)
                else benDao.pendingXrayMatchesPage(villageIds, filterType, query, fts, limit, 0)
            else -> benDao.liquidCultureReferralMatchesPage(villageIds, filterType, query, fts, limit, 0)
        }
    }

    /**
     * A broad search on Pending X-ray / NAAT: the first [EXACT_MATCH_CAP] rows of the list whose own
     * name matches, in the chosen date order, shown before the rest. Read through the list's date index
     * (stops at the cap; 1M: under 0.5 s), not capped on the whole search index, where a common name
     * has far more matches than any one list. Null for a number.
     */
    private suspend fun pendingOwnNameMatches(
        source: Int, villageIds: List<Int>, filterType: Int, query: String, newestFirst: Boolean,
    ): List<BenBasicCache>? {
        val fts = BenSearchSql.toOwnNameFtsQuery(query).ifEmpty { return null }
        val limit = EXACT_MATCH_CAP
        return if (source == PendingList.NAAT.source) {
            if (newestFirst) benDao.pendingNaatPageNewest(villageIds, filterType, query, fts, limit, 0)
            else benDao.pendingNaatPage(villageIds, filterType, query, fts, limit, 0)
        } else {
            if (newestFirst) benDao.pendingXrayPageNewest(villageIds, filterType, query, fts, limit, 0)
            else benDao.pendingXrayPage(villageIds, filterType, query, fts, limit, 0)
        }
    }

    /** The whole list for [source] (CSV export), read through the same query and order as the screen. */
    suspend fun searchBenOnce(
        query: String, filterType: Int, source: Int, expandToBlock: Boolean = false, vulnerabilityCode: String = "",
        newestFirst: Boolean = false,
    ): List<BenBasicDomain> {
        val villageIds = if (expandToBlock) allVillageIds else listOf(selectedVillage)
        val rows = mutableListOf<BenBasicCache>()
        while (true) {
            val page = benListPage(source, villageIds, filterType, query, vulnerabilityCode, CSV_PAGE, rows.size, newestFirst = newestFirst)
            rows += page
            if (page.size < CSV_PAGE) break
        }
        return rows.map { it.asBasicDomainModel() }
    }

    // Home cards: one shared, throttled query for the village (VillageCountsRepo).
    // Tuberculosis / Referrals cards: one shared, cached query per screen (VillageCountsRepo).
    private fun tbCard(pick: (org.piramalswasthya.stoptb.database.room.dao.TbCardCounts) -> Int) =
        villageCountsRepo.tbCards(selectedVillage).map(pick).distinctUntilChanged()

    private fun referralCard(pick: (org.piramalswasthya.stoptb.database.room.dao.ReferralCardCounts) -> Int) =
        villageCountsRepo.referralCards(selectedVillage).map(pick).distinctUntilChanged()

    private fun pendingCard(pick: (org.piramalswasthya.stoptb.database.room.dao.PendingCardCounts) -> Int) =
        villageCountsRepo.pendingCards(selectedVillage).map(pick).distinctUntilChanged()

    val allBenListCount get() = villageCountsRepo.counts(selectedVillage).map { it.allBen }.distinctUntilChanged()
    val allMissingDataBenListCount get() = missingBenInfoDao.getDataCount(selectedVillage)
    val nonHHListCount get() = villageCountsRepo.counts(selectedVillage).map { it.nonHH }.distinctUntilChanged()
    val nonHHList get() = benDao.getNonHHBeneficiaries(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }



    val unscreenedListCount get() = benDao.getUnscreenedCount(selectedVillage)
    // PR 6: paged, searched in SQL, TB-screened beneficiaries excluded in SQL.
    fun unscreenedPaged(query: String) =
        Pager(tbListPagingConfig) {
            rankedSearchSource(
                query, BEN_VIEW, "TB_SCREENING",
                rankOf = { row: BenBasicCache -> benRank(query, row) },
                smallMatchSet = { textSearchIndexMatches(query) { fts, limit -> benDao.getUnscreenedIndexMatches(selectedVillage, fts, query, limit) } },
                rest = { shown, limit, offset -> benDao.getUnscreenedPageExcept(selectedVillage, query, shown, limit, offset) },
                idOf = { row -> row.benId },
                exactFirst = RankedSearchPages.ExactFirst(
                    matches = { exactSearchFts(query)?.let { exact -> benDao.getUnscreenedIndexMatches(selectedVillage, exact, query, EXACT_MATCH_CAP) } },
                    rest = { shown, limit, offset -> benDao.getUnscreenedPageExcept(selectedVillage, query, shown, limit, offset) },
                ),
            ) { limit, offset ->
                benDao.getUnscreenedPage(selectedVillage, query, limit, offset)
            }
        }
            .flow.map { page -> page.map { row -> row.asBasicDomainModel() } }
    val unscreenedNotTbScreenedCount get() = benDao.getUnscreenedNotTbScreenedCount(selectedVillage)



    fun searchNonHH(query: String) = benDao.searchNonHHBeneficiaries(selectedVillage, query)
        .map { list -> list.map { it.asBasicDomainModel() } }

    fun searchNonHHPagedSource(query: String): PagingSource<Int, BenBasicCache> =
        rankedSearchSource(
            query, BEN_VIEW, BenSearchSql.TABLE,
            rankOf = { row: BenBasicCache -> benRank(query, row) },
            idOf = { row -> row.benId },
            exactFirst = RankedSearchPages.ExactFirst(
                matches = { exactSearchFts(query)?.let { exact -> benDao.nonHHExactMatches(selectedVillage, exact, query, EXACT_MATCH_CAP) } },
                rest = { shown, limit, offset -> benDao.searchNonHHBeneficiariesPage(selectedVillage, query, limit, offset, shown) },
            ),
        ) { limit, offset ->
            benDao.searchNonHHBeneficiariesPage(selectedVillage, query, limit, offset)
        }

    val allBenWithoutAbhaList get() = benDao.getAllBenWithoutAbha(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }
    val allBenWithAbhaList get() = benDao.getAllBenWithAbha(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }

    val benWithAbhaListCount get() = benDao.getAllBenWithAbhaCount(selectedVillage)
    val benWithOldAbhaListCount get() = benDao.getAllBenWithOldAbhaCount(selectedVillage)
    val benWithNewAbhaListCount get() = benDao.getAllBenWithNewAbhaCount(selectedVillage)

    val allBenWithRchList get() = benDao.getAllBenWithRch(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }
    val benWithRchListCount get() = benDao.getAllBenWithRchCount(selectedVillage)

    val allBenAboveThirtyList get() = benDao.getAllBenAboveThirty(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }
    val allBenWARAList get() = benDao.getAllBenWARA(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }

    fun getBenList() = benDao.getAllBen(selectedVillage)
        .map { list -> list.map { it.asBasicDomainModel() } }

    fun getBenListCHO() = benDao.getAllBenGender(selectedVillage, "FEMALE")
        .map { list -> list.map { it.asBasicDomainModelCHO() } }

    fun getBenListCount() = benDao.getAllBenGenderCount(selectedVillage, "FEMALE")

    val digitalChestXrayReferralCount get() = referralCard { it.xray }
    val pendingNaatCount get() = pendingCard { it.naat }
    val pendingXrayCount get() = pendingCard { it.xray }
    val pendingSymptomaticCount get() = pendingCard { it.symptomatic }
    val pendingDrTbCount get() = pendingCard { it.drTb }
    val pendingPriorityVisitsCount get() = pendingCard { it.priorityVisits }
    val trueNatReferralCount get() = referralCard { it.trueNat }
    val liquidCultureReferralCount get() = referralCard { it.liquidCulture }
    val hwcReferralCount get() = referralCard { it.hwc }
    val clinicalAssessmentReferralCount get() = referralCard { it.clinical }

    // PR 6: the TB lists page from the database and search in SQL; they used to load (and
    // filter) the whole village with every row's @Relation children on each emission.
    fun tbScreeningPaged(query: String) =
        Pager(tbListPagingConfig) {
            rankedSearchSource(
                query, BEN_VIEW, "TB_SCREENING",
                rankOf = { row: BenWithTbScreeningCache -> benRank(query, row.ben) },
                smallMatchSet = { textSearchIndexMatches(query) { fts, limit -> benDao.getTbScreeningIndexMatches(selectedVillage, fts, query, limit) } },
                rest = { shown, limit, offset -> benDao.getTbScreeningBenPageExcept(selectedVillage, query, shown, limit, offset) },
                idOf = { row -> row.ben.benId },
                exactFirst = RankedSearchPages.ExactFirst(
                    matches = { exactSearchFts(query)?.let { exact -> benDao.getTbScreeningIndexMatches(selectedVillage, exact, query, EXACT_MATCH_CAP) } },
                    rest = { shown, limit, offset -> benDao.getTbScreeningBenPageExcept(selectedVillage, query, shown, limit, offset) },
                ),
            ) { limit, offset ->
                benDao.getTbScreeningBenPage(selectedVillage, query, limit, offset)
            }
        }
            .flow.map { page -> page.map { row -> row.asTbScreeningDomainModel() } }
    val tbScreeningListCount get() = tbCard { it.screened }

    fun tbPresumptivePaged(query: String) =
        Pager(tbListPagingConfig) {
            rankedSearchSource(
                query, *TB_CASE_LIST_TABLES, "TB_SCREENING", "TB_BEN_SUMMARY",
                rankOf = { row: BenWithTbSuspectedCache -> benRank(query, row.ben) },
                smallMatchSet = { textSearchIndexMatches(query) { fts, limit -> benDao.getTbPresumptiveIndexMatches(selectedVillage, fts, query, limit) } },
                rest = { shown, limit, offset -> benDao.getTbPresumptivePageExcept(selectedVillage, query, shown, limit, offset) },
                idOf = { row -> row.ben.benId },
                exactFirst = RankedSearchPages.ExactFirst(
                    matches = { exactSearchFts(query)?.let { exact -> benDao.getTbPresumptiveIndexMatches(selectedVillage, exact, query, EXACT_MATCH_CAP) } },
                    rest = { shown, limit, offset -> benDao.getTbPresumptivePageExcept(selectedVillage, query, shown, limit, offset) },
                ),
            ) { limit, offset ->
                benDao.getTbPresumptivePage(selectedVillage, query, limit, offset)
            }
        }
            .flow.map { page -> page.map { row -> row.asTbSuspectedDomainModel() } }
    // Counted in SQL: was the whole Presumptive list (with @Relation children) loaded just for .size.
    val tbSuspectedListCount get() = tbCard { it.presumptive }

    fun tbConfirmedPaged(query: String) =
        Pager(tbListPagingConfig) {
            rankedSearchSource(query, *TB_CASE_LIST_TABLES, rankOf = { row: BenWithTbSuspectedCache -> benRank(query, row.ben) }) { limit, offset ->
                benDao.getTbConfirmedPage(selectedVillage, query, limit, offset)
            }
        }
            .flow.map { page -> page.map { row -> row.asTbSuspectedDomainModel() } }
    // Counted in SQL: was the whole Confirmed list loaded just for .size.
    val tbConfirmedListCount get() = tbCard { it.confirmed }

    /** ATT Beneficiaries card (source 12 list). */
    val attBeneficiariesListCount get() = tbCard { it.att }

    val benWithAbhaCount get() = benWithAbhaListCount

    suspend fun getBenById(benId: Long): BenBasicDomain? {
        return benDao.getBenById(benId)?.asBasicDomainModel()
    }

    /**
     * A page-at-a-time source over [loadRange] that never counts the whole result (see
     * [NoCountPagingSource]). [tables] are the tables/views the query reads - the ones Room listed
     * for the former @Query PagingSource - so the list still refreshes when any of them changes.
     */
    private fun <T : Any> noCountSource(
        vararg tables: String,
        isLastPage: (rows: List<T>, limit: Int, offset: Int) -> Boolean = { rows, limit, _ -> rows.size < limit },
        loadBefore: (suspend (limit: Int, offset: Int) -> List<T>)? = null,
        loadRange: suspend (limit: Int, offset: Int) -> List<T>,
    ): NoCountPagingSource<T> = NoCountPagingSource(database, arrayOf(*tables), isLastPage, loadBefore, loadRange)

    /** A searched list with the closest matches first; see [RankedSearchPages]. */
    private fun <T : Any> rankedSearchSource(
        query: String,
        vararg tables: String,
        rankOf: (T) -> Int,
        smallMatchSet: (suspend () -> List<T>?)? = null,
        rest: (suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>)? = null,
        idOf: (T) -> Long = { error("idOf is needed with rest or exactFirst") },
        exactFirst: RankedSearchPages.ExactFirst<T>? = null,
        loadRange: suspend (limit: Int, offset: Int) -> List<T>,
    ): NoCountPagingSource<T> {
        if (query.isBlank()) return noCountSource(*tables, loadRange = loadRange)
        val pages = RankedSearchPages(SEARCH_RANK_CAP, rankOf, smallMatchSet, rest, idOf, exactFirst, loadRange)
        return noCountSource(*tables, isLastPage = pages::isLastPage, loadBefore = pages::loadBefore) { limit, offset -> pages.load(limit, offset) }
    }

    /**
     * For the lists whose search matches text anywhere (it reads the whole list, seconds at 1M): the
     * search-index matches of a narrow search, read via [indexMatches], so they show at once; null
     * when the index matches nothing or more than [TEXT_SEARCH_INDEX_CAP] (the list's own search then
     * pages as before). The text search still supplies the remaining matches after them.
     */
    private suspend fun <T> textSearchIndexMatches(query: String, indexMatches: suspend (ftsQuery: String, limit: Int) -> List<T>): List<T>? {
        val fts = BenSearchSql.toFtsQuery(query)
        if (fts.isEmpty()) return null
        val count = benDao.countSearchMatches(fts, TEXT_SEARCH_INDEX_CAP + 1)
        if (count == 0 || count > TEXT_SEARCH_INDEX_CAP) return null
        return indexMatches(fts, TEXT_SEARCH_INDEX_CAP)
    }

    private fun benRank(query: String, ben: BenBasicCache) =
        searchRank(query, ben.benName, ben.benSurname, ben.benId, ben.mobileNo.toString())

    companion object {
        /**
         * Bounded memory for long lists: ~10 pages kept, older ones dropped while scrolling.
         * Placeholders off: the sources do not count the result, so the list grows as it scrolls.
         */
        val tbListPagingConfig = PagingConfig(pageSize = 30, prefetchDistance = 10, initialLoadSize = 60, maxSize = 300, enablePlaceholders = false)

        private const val BEN_VIEW = "BEN_BASIC_CACHE"
        /** Read by the Presumptive / Confirmed rows and their @Relation children. */
        private const val CSV_PAGE = 1_000
        /**
         * Largest search result ranked closest-first. Above it the search is broad and the list keeps
         * its own order; ranking it would mean sorting up to the whole village on every page.
         */
        const val SEARCH_RANK_CAP = 300
        /**
         * Exact matches shown first in a broad search: also their NOT IN list (under SQLite's 999
         * variables). Exact matches past this stay in the list in its own order.
         */
        const val EXACT_MATCH_CAP = 500
        /**
         * Narrow searches on the referral lists are read from the search matches and ranked up to
         * this many matches (the read costs in proportion to the matches, not the list).
         */
        const val REFERRAL_SEARCH_MATCH_CAP = 2_000
        /** Narrow-search rows shown ahead of a text search; also its NOT IN list, so under SQLite's 999 variables. */
        const val TEXT_SEARCH_INDEX_CAP = 500
        private val TB_CASE_LIST_TABLES = arrayOf(BEN_VIEW, "TB_SUSPECTED", "TB_DIAGNOSTICS", "TB_CONFIRMED_TREATMENT", "COUNSELLING_FORM_RESPONSE")
    }
}
