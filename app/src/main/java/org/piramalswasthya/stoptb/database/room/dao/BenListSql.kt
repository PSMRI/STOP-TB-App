package org.piramalswasthya.stoptb.database.room.dao

/**
 * Pieces of the beneficiary list queries in [BenSearchQueries] (All Beneficiaries and the lists
 * opened from the home, Referral and TPT cards). Each list has its own query built from these,
 * so every list's membership and order can be read in one place.
 *
 * Unqualified columns are BEN_BASIC_CACHE columns.
 */
object BenListSql {

    /** Beneficiaries of the selected village(s), deactivated ones excluded. */
    const val FROM_VILLAGES = "SELECT * FROM BEN_BASIC_CACHE WHERE villageId IN (:villageIds) AND isDeactivate = 0"

    /**
     * Filter chips and the search box. The search uses the BEN_SEARCH_FTS index: every typed
     * word must match the start of a word in a name, phone, ABHA, ID, RCH, family head, spouse
     * or father field. :query is the raw text ('' = no search), :ftsQuery its FTS form
     * (BenSearchSql.toFtsQuery). :excludeIds leaves out rows already shown above the list
     * (exact matches of a broad search); empty for a plain page.
     */
    const val FILTERS = """
        AND (:filterType = 0
            OR (:filterType = 1 AND abhaId IS NOT NULL)
            OR (:filterType = 2 AND abhaId IS NULL)
            OR (:filterType = 3 AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0)
            OR (:filterType = 4 AND gender = 'Female' AND isDeath = 0
                AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49
                AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2))
        )
        AND (:query = '' OR benId IN (SELECT rowid FROM BEN_SEARCH_FTS WHERE BEN_SEARCH_FTS MATCH :ftsQuery))
        AND benId NOT IN (:excludeIds)
    """

    /** Living before deceased, then newest registration first. */
    const val DEFAULT_ORDER = """
        ORDER BY CASE
            WHEN isDeath = 0 AND isDeactivate = 0 THEN 0
            WHEN isDeath = 1 AND isDeactivate = 0 THEN 1
            WHEN isDeactivate = 1 THEN 2
            ELSE 3
        END ASC,
        COALESCE(createdDate, regDate, 0) DESC,
        benId DESC
    """

    const val PAGE = " LIMIT :limit OFFSET :offset"

    // List memberships on top of FROM_VILLAGES.
    const val ABHA = " AND abhaId IS NOT NULL"
    const val RCH = " AND rchId IS NOT NULL AND rchId != ''"
    const val AGE_30_PLUS = " AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) >= 30 AND isDeath = 0"
    const val ELIGIBLE_COUPLE = " AND gender = 'Female' AND isDeath = 0" +
        " AND CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) BETWEEN 20 AND 49" +
        " AND (reproductiveStatusId = 1 OR reproductiveStatusId = 2)"
    const val TPT = " AND isDeath = 0 AND " + ReferralListSql.TPT

    /**
     * ATT Beneficiaries (source 12): the latest TB screening answers Yes to
     * "Are you currently taking anti-TB drugs". Same latest-row rule as [VULNERABLE].
     */
    const val ATT_BEN_IDS = "(SELECT ats.benId FROM TB_SCREENING ats" +
        " WHERE ats.id = (SELECT ats2.id FROM TB_SCREENING ats2 WHERE ats2.benId = ats.benId" +
        " ORDER BY ats2.visitDate DESC, ats2.id DESC LIMIT 1)" +
        " AND ats.takingAntiTBDrugs = 1)"
    const val ATT = " AND isDeath = 0 AND benId IN " + ATT_BEN_IDS

    /**
     * Vulnerable Population / TPT-eligible groups. :vulnerabilityCode '' = all, 'TRIBAL' = tribal
     * only, else a CommonConstants.RISK_FACTOR_CODES code on the latest screening (stored by
     * StringListConverter as "CODE_A|||CODE_B").
     */
    const val VULNERABLE = """
        AND isDeath = 0 AND benId IN (
            SELECT vb.beneficiaryId FROM BENEFICIARY vb
            WHERE :vulnerabilityCode IN ('', 'TRIBAL')
              AND (
                vb.residentialAreaId IN (1, 2)
                OR REPLACE(UPPER(TRIM(IFNULL(vb.residentialArea, ''))), '-', ' ') IN ('TRIBAL NPVTG', 'TRIBAL PVTG')
              )
            UNION
            SELECT vs.benId FROM TB_SCREENING vs
            WHERE :vulnerabilityCode != 'TRIBAL'
              AND vs.id = (
                SELECT vs2.id FROM TB_SCREENING vs2
                WHERE vs2.benId = vs.benId
                ORDER BY vs2.visitDate DESC, vs2.id DESC
                LIMIT 1
              )
              AND (
                (:vulnerabilityCode = '' AND REPLACE(REPLACE(REPLACE(
                    '|||' || IFNULL(vs.keyPopulationRiskFactors, '') || '|||',
                    '|||OTHER|||', '|||'), '|||NOT_APPLICABLE|||', '|||'), '|||', '') != '')
                OR (:vulnerabilityCode != '' AND
                    ('|||' || IFNULL(vs.keyPopulationRiskFactors, '') || '|||') LIKE '%|||' || :vulnerabilityCode || '|||%')
              )
        )
    """

    /**
     * Referral lists read from TB_BEN_SUMMARY in its index order and stop after a page; every
     * member is alive and active, so the default order reduces to the stored key.
     */
    private const val FROM_SUMMARY_HEAD = "SELECT BEN_BASIC_CACHE.* FROM TB_BEN_SUMMARY s INDEXED BY "
    private const val FROM_SUMMARY_TAIL = " CROSS JOIN BEN_BASIC_CACHE ON BEN_BASIC_CACHE.benId = s.beneficiaryId" +
        " WHERE villageId IN (:villageIds) AND isDeactivate = 0 AND isDeath = 0"
    private const val BY_REGISTRATION = " ORDER BY s.genKey DESC, s.beneficiaryId DESC"

    /**
     * The same rows and order as the referral lists below, starting from the search matches
     * instead of walking the list's TB_BEN_SUMMARY index: a narrow search over a long list
     * otherwise reads the whole list to find a few rows (seconds at 1M). Used only when the
     * search index has few matches (RecordsRepo.searchBenPagedSource).
     */
    private const val FROM_MATCHES = "SELECT BEN_BASIC_CACHE.* FROM BEN_BASIC_CACHE" +
        " JOIN TB_BEN_SUMMARY s ON s.beneficiaryId = BEN_BASIC_CACHE.benId" +
        " WHERE villageId IN (:villageIds) AND isDeactivate = 0 AND isDeath = 0"

    const val HWC_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_hwc" + FROM_SUMMARY_TAIL + " AND s.hwc = 1" +
        FILTERS + BY_REGISTRATION + PAGE

    const val LIQUID_CULTURE_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_lc" + FROM_SUMMARY_TAIL + " AND s.lc = 1" +
        FILTERS + BY_REGISTRATION + PAGE

    /** Same rule as ClinicalAssessmentSql.MATCHING_BEN_IDS. */
    private const val CLINICAL_ASSESSMENT_WHERE =
        " AND s.caCand = 1 AND (s.caFixed = 1 OR (s.caD0 = 1 AND (s.caSym = 1 OR reproductiveStatusId = 1)" +
        " AND (reproductiveStatusId = 1 OR CAST((strftime('%s','now') - dob/1000)/60/60/24/365 AS INTEGER) < 14" +
        " OR s.caElig = 1)))"

    const val CLINICAL_ASSESSMENT_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_ca" + FROM_SUMMARY_TAIL +
        CLINICAL_ASSESSMENT_WHERE + FILTERS + BY_REGISTRATION + PAGE

    private const val XRAY_WHERE = " AND s.xrayList = 1 AND s.pregVitals = 0 AND reproductiveStatusId != 1"
    private const val XRAY_ORDER = " ORDER BY s.xrayTier ASC, s.xrayKey DESC, s.beneficiaryId DESC"
    private const val TRUENAT_WHERE =
        " AND (s.tnOther = 1 OR ((reproductiveStatusId = 1 OR s.pregVitals = 1) AND s.hasScreening = 1))"
    private const val TRUENAT_ORDER = " ORDER BY s.tnTier ASC, s.tnKey DESC, s.beneficiaryId DESC"

    /** Failed / manual entry first (oldest visit first), then in flight, no order, completed, closed. */
    const val XRAY_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_xray" + FROM_SUMMARY_TAIL + XRAY_WHERE + FILTERS + XRAY_ORDER + PAGE

    const val TRUENAT_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_tn" + FROM_SUMMARY_TAIL + TRUENAT_WHERE + FILTERS + TRUENAT_ORDER + PAGE

    const val HWC_MATCHES_PAGE = FROM_MATCHES + " AND s.hwc = 1" + FILTERS + BY_REGISTRATION + PAGE
    const val LIQUID_CULTURE_MATCHES_PAGE = FROM_MATCHES + " AND s.lc = 1" + FILTERS + BY_REGISTRATION + PAGE
    const val XRAY_MATCHES_PAGE = FROM_MATCHES + XRAY_WHERE + FILTERS + XRAY_ORDER + PAGE
    const val TRUENAT_MATCHES_PAGE = FROM_MATCHES + TRUENAT_WHERE + FILTERS + TRUENAT_ORDER + PAGE
    const val CLINICAL_ASSESSMENT_MATCHES_PAGE = FROM_MATCHES + CLINICAL_ASSESSMENT_WHERE + FILTERS + BY_REGISTRATION + PAGE

    /** Pending List X-ray / NAAT: the source 6 / 7 rules with the test still to do, oldest referral first. */
    private const val PENDING_XRAY_ORDER = " ORDER BY s.xrayRef ASC, s.beneficiaryId ASC"
    private const val PENDING_NAAT_ORDER = " ORDER BY s.tnRef ASC, s.beneficiaryId ASC"

    const val PENDING_XRAY_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_xray_pend" + FROM_SUMMARY_TAIL + " AND s.xrayPend = 1" +
        FILTERS + PENDING_XRAY_ORDER + PAGE
    const val PENDING_NAAT_PAGE = FROM_SUMMARY_HEAD + "ind_tbsum_tn_pend" + FROM_SUMMARY_TAIL + " AND s.tnPend = 1" +
        FILTERS + PENDING_NAAT_ORDER + PAGE
    const val PENDING_XRAY_MATCHES_PAGE = FROM_MATCHES + " AND s.xrayPend = 1" + FILTERS + PENDING_XRAY_ORDER + PAGE
    const val PENDING_NAAT_MATCHES_PAGE = FROM_MATCHES + " AND s.tnPend = 1" + FILTERS + PENDING_NAAT_ORDER + PAGE

    // Newest first: the same index read backwards, no extra sort.
    private const val PENDING_XRAY_ORDER_NEWEST = " ORDER BY s.xrayRef DESC, s.beneficiaryId DESC"
    private const val PENDING_NAAT_ORDER_NEWEST = " ORDER BY s.tnRef DESC, s.beneficiaryId DESC"
    const val PENDING_XRAY_PAGE_NEWEST = FROM_SUMMARY_HEAD + "ind_tbsum_xray_pend" + FROM_SUMMARY_TAIL + " AND s.xrayPend = 1" +
        FILTERS + PENDING_XRAY_ORDER_NEWEST + PAGE
    const val PENDING_NAAT_PAGE_NEWEST = FROM_SUMMARY_HEAD + "ind_tbsum_tn_pend" + FROM_SUMMARY_TAIL + " AND s.tnPend = 1" +
        FILTERS + PENDING_NAAT_ORDER_NEWEST + PAGE
    const val PENDING_XRAY_MATCHES_PAGE_NEWEST = FROM_MATCHES + " AND s.xrayPend = 1" + FILTERS + PENDING_XRAY_ORDER_NEWEST + PAGE
    const val PENDING_NAAT_MATCHES_PAGE_NEWEST = FROM_MATCHES + " AND s.tnPend = 1" + FILTERS + PENDING_NAAT_ORDER_NEWEST + PAGE

    /**
     * Pending List Symptomatic: anthropometry filled (BenDao.isAnthropometryFilled) and no TB
     * screening saved. Name A-Z. Read per village: there is no name index, so a page sorts the
     * village's matching rows (16 ms at 10k on a Mac, 0.5 s with 1M in one village).
     */
    private const val SYMPTOMATIC_WHERE = " AND isDeath = 0" +
        " AND NOT EXISTS (SELECT 1 FROM TB_SCREENING sx WHERE sx.benId = BEN_BASIC_CACHE.benId)" +
        " AND EXISTS (SELECT 1 FROM BENEFICIARY ax WHERE ax.beneficiaryId = BEN_BASIC_CACHE.benId" +
        " AND (height IS NOT NULL OR weight IS NOT NULL OR bmi IS NOT NULL OR temperature IS NOT NULL)" +
        " AND NOT " + ANTHROPOMETRY_BMI_OUT_OF_RANGE + ")"
    private const val NAME_ORDER = " ORDER BY benName COLLATE NOCASE ASC, benSurname COLLATE NOCASE ASC, benId ASC"

    const val PENDING_SYMPTOMATIC_PAGE = FROM_VILLAGES + SYMPTOMATIC_WHERE + FILTERS + NAME_ORDER + PAGE

    /**
     * Pending List DR-TB: beneficiaries whose latest NAAT Rif result is Rif Resistance Detected.
     * The latest diagnostics row decides when it holds a Rif result; otherwise its DR-TB flag or
     * the latest TB_SUSPECTED DR-TB flag (older saves) counts. Few rows, so the list reads them by
     * ID (1M: under 15 ms a page, the card count adds about 10 ms).
     * Known limit: a row listed by a flag alone has no Rif result, so View Result shows none.
     * A new MTB order clears the Rif result and flags, so the person leaves until a new result.
     */
    const val DR_TB_BEN_IDS = "(SELECT d.benId FROM TB_DIAGNOSTICS d" +
        " WHERE d.id = (SELECT MAX(d3.id) FROM TB_DIAGNOSTICS d3 WHERE d3.benId = d.benId)" +
        " AND (CASE WHEN TRIM(IFNULL(d.trueNatRifResult, '')) != ''" +
        " THEN UPPER(TRIM(d.trueNatRifResult)) IN ('DR TB', 'DR_TB', 'RIF RESISTANCE DETECTED')" +
        " ELSE IFNULL(d.isDrTbConfirmed, 0) = 1 END)" +
        " UNION SELECT ts.benId FROM TB_SUSPECTED ts WHERE IFNULL(ts.isDRTBConfirmed, 0) = 1" +
        " AND ts.id = (SELECT MAX(t3.id) FROM TB_SUSPECTED t3 WHERE t3.benId = ts.benId)" +
        " AND NOT EXISTS (SELECT 1 FROM TB_DIAGNOSTICS d4 WHERE d4.benId = ts.benId" +
        " AND d4.id = (SELECT MAX(d5.id) FROM TB_DIAGNOSTICS d5 WHERE d5.benId = ts.benId)" +
        " AND TRIM(IFNULL(d4.trueNatRifResult, '')) != ''))"

    const val PENDING_DR_TB_PAGE = FROM_VILLAGES + " AND isDeath = 0 AND benId IN " + DR_TB_BEN_IDS +
        FILTERS + NAME_ORDER + PAGE

    /** How many beneficiaries the search index matches, counting no further than :cap. */
    const val SEARCH_MATCH_COUNT =
        "SELECT COUNT(*) FROM (SELECT rowid FROM BEN_SEARCH_FTS WHERE BEN_SEARCH_FTS MATCH :ftsQuery LIMIT :cap)"
}
