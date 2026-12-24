package org.piramalswasthya.stoptb.database.room.dao

import org.piramalswasthya.stoptb.database.room.TbBenSummarySql

/**
 * Pending List: Priority Visits (STOP-921). One rule set, [TAGS_HEAD] + scope + [TAGS_TAIL], gives
 * every beneficiary's open tags; the list, its card count and the card strip all read it.
 *
 * Tags:
 * - HHC: household member of a case on the Confirmed TB list. Open until Contact Follow-Up is
 *   submitted with a TPT decision.
 * - AGE_60: 60th birthday reached. Open until the visit is done.
 * - INDOOR_AIR: the household cooks with firewood, crop residue, cow dung cake or coal ("Other"
 *   does not count). Open until the visit is done.
 *
 * Visit done = TB screening saved and a final X-ray result (NAAT when pregnant). An X-ray the
 * patient refused is done; any other reason is not, unlike TB_BEN_SUMMARY.xrayOpen.
 *
 * Aliases: p = BEN_BASIC_CACHE, h = HOUSEHOLD, s = TB_BEN_SUMMARY, d = latest TB_DIAGNOSTICS row.
 */
object PriorityVisitSql {

    /** Values of :priorityCategory; '' lists every tag. */
    const val CATEGORY_HHC = "HHC"
    const val CATEGORY_AGE_60 = "AGE_60"
    const val CATEGORY_INDOOR_AIR = "INDOOR_AIR"

    /** HouseholdAmenities.fuelUsedId: 1-based position in nhhr_fuel_cooking_array. */
    private const val SMOKE_FUEL_IDS = "(1, 2, 3, 4)"

    // Calendar birthdays: days / 365 would reach 60 about two weeks early.
    private const val DOB = "p.dob / 1000, 'unixepoch', 'localtime'"
    private const val AGE_60_PLUS = "(date(" + DOB + ", '+60 years') <= date('now', 'localtime'))"
    private const val UNDER_5 = "(date(" + DOB + ", '+5 years') > date('now', 'localtime'))"

    private const val CONFIRMED_HOUSEHOLDS = "(SELECT ix.hhId FROM BEN_BASIC_CACHE ix" +
        " WHERE ix.benId IN " + TbCaseSql.CONFIRMED_BEN_IDS +
        " AND ix.hhId > 0 AND ix.isNonHH = 0 AND ix.isDeactivate = 0 AND ix.isDeath = 0)"

    /** Submitted Contact Follow-Up with "Recommend for TPT" or "TPT not recommended" (ClinicalScreeningStatus). */
    private const val TPT_DECIDED = "(SELECT r.beneficiaryId FROM t_form_response r" +
        " JOIN t_section_response sr ON sr.formResponseId = r.responseId" +
        " JOIN t_question_response qr ON qr.sectionResponseId = sr.sectionResponseId" +
        " JOIN t_section_question sq ON sq.questionId = qr.questionId" +
        " JOIN t_question_option qo ON qo.optionId = qr.optionId" +
        " WHERE r.isHistorySnapshot = 0 AND r.status IN ('SUBMITTED', 'COMPLETE', 'COMPLETED')" +
        " AND sq.questionUuid = 'CFU_CLINICAL_SCREENING_STATUS'" +
        " AND UPPER(qo.optionValue) IN ('TPT_ELIGIBLE', 'RECOMMEND_FOR_TPT', 'NO_TREATMENT', 'TPT_NOT_RECOMMENDED'))"

    private const val LATEST_D = "(SELECT id FROM TB_DIAGNOSTICS WHERE benId = p.benId ORDER BY id DESC LIMIT 1)"
    private const val PREGNANT = "(IFNULL(p.reproductiveStatusId, 0) = 1 OR IFNULL(s.pregVitals, 0) = 1)"

    private const val XRAY_RESULT_D = "UPPER(TRIM(IFNULL(d.chestXRayResult, '')))"
    private const val NAAT_RESULT_D = "UPPER(TRIM(IFNULL(d.naatResult, '')))"
    private const val XRAY_RESULT_TS = "UPPER(TRIM(IFNULL(t.chestXRayResult, '')))"
    private const val NAAT_RESULT_TS = "UPPER(TRIM(IFNULL(t.naatResult, '')))"

    // The form stores the English text, several reasons joined with '|'. A refusal whose push
    // failed is still to be resent, so it is not done (as on the X-ray list).
    private const val XRAY_REFUSED_D = "(UPPER(IFNULL(d.reasonNotConductedChestXray, '')) LIKE '%PATIENT REFUSED%'" +
        " OR (UPPER(IFNULL(d.reasonForDenialChestXray, '')) LIKE '%PATIENT REFUSED%'" +
        " AND UPPER(TRIM(IFNULL(d.xrayOrderStatus, ''))) != 'FAILED'))"

    // Same per-test precedence as TB_BEN_SUMMARY: the latest diagnostics row when it holds the test, else TB_SUSPECTED.
    private const val XRAY_DONE = "(CASE WHEN " + TbBenSummarySql.XRAY_IN_D +
        " THEN ((" + XRAY_RESULT_D + " != '' AND " + XRAY_RESULT_D + " NOT IN " + TbBenSummarySql.XRAY_INVALID + ") OR " + XRAY_REFUSED_D + ")" +
        " ELSE EXISTS (SELECT 1 FROM TB_SUSPECTED t WHERE t.benId = p.benId" +
        " AND ((" + XRAY_RESULT_TS + " != '' AND " + XRAY_RESULT_TS + " NOT IN " + TbBenSummarySql.XRAY_INVALID + ")" +
        " OR UPPER(IFNULL(t.reasonForRefusalXray, '')) LIKE '%PATIENT REFUSED%')) END)"
    private const val NAAT_DONE = "(CASE WHEN " + TbBenSummarySql.NAAT_IN_D +
        " THEN (" + NAAT_RESULT_D + " != '' AND " + NAAT_RESULT_D + " NOT IN " + TbBenSummarySql.NAAT_INVALID + ")" +
        " ELSE EXISTS (SELECT 1 FROM TB_SUSPECTED t WHERE t.benId = p.benId" +
        " AND " + NAAT_RESULT_TS + " != '' AND " + NAAT_RESULT_TS + " NOT IN " + TbBenSummarySql.NAAT_INVALID + ") END)"
    private const val TEST_DONE = "(CASE WHEN " + PREGNANT + " THEN " + NAAT_DONE + " ELSE " + XRAY_DONE + " END)"
    private const val VISIT_OPEN = "NOT (IFNULL(s.hasScreening, 0) = 1 AND " + TEST_DONE + ")"

    /** Why the X-ray was not done, or NULL; :benIds-sized reads only (the strip). */
    private const val XRAY_REASON = "(CASE WHEN " + PREGNANT + " OR " + XRAY_DONE + " THEN NULL" +
        " WHEN " + TbBenSummarySql.XRAY_IN_D + " THEN (CASE WHEN " + XRAY_RESULT_D + " != '' THEN NULL ELSE COALESCE(" +
        "NULLIF(TRIM(d.reasonNotConductedChestXray), '') || IFNULL(' (' || NULLIF(TRIM(d.reasonNotConductedChestXrayOther), '') || ')', '')," +
        " NULLIF(TRIM(d.reasonForDenialChestXray), '') || IFNULL(' (' || NULLIF(TRIM(d.reasonForDenialChestXrayOther), '') || ')', '')) END)" +
        " ELSE (SELECT NULLIF(TRIM(t.reasonForRefusalXray), '') FROM TB_SUSPECTED t WHERE t.benId = p.benId ORDER BY t.id DESC LIMIT 1) END)"

    /** The test that closes the visit came back invalid and has to be repeated. */
    private const val TEST_INVALID = "(CASE WHEN " + PREGNANT + " THEN (NOT " + NAAT_DONE + " AND (CASE WHEN " + TbBenSummarySql.NAAT_IN_D +
        " THEN " + NAAT_RESULT_D + " IN " + TbBenSummarySql.NAAT_INVALID +
        " ELSE EXISTS (SELECT 1 FROM TB_SUSPECTED t WHERE t.benId = p.benId AND " + NAAT_RESULT_TS + " IN " + TbBenSummarySql.NAAT_INVALID + ") END))" +
        " ELSE (NOT " + XRAY_DONE + " AND (CASE WHEN " + TbBenSummarySql.XRAY_IN_D +
        " THEN " + XRAY_RESULT_D + " IN " + TbBenSummarySql.XRAY_INVALID +
        " ELSE EXISTS (SELECT 1 FROM TB_SUSPECTED t WHERE t.benId = p.benId AND " + XRAY_RESULT_TS + " IN " + TbBenSummarySql.XRAY_INVALID + ") END)) END)"

    private const val TAG_COLUMNS = "p.benId AS pvBenId, " + UNDER_5 + " AS under5," +
        " (p.isNonHH = 0 AND p.hhId > 0 AND p.hhId IN " + CONFIRMED_HOUSEHOLDS +
        " AND p.benId NOT IN " + TPT_DECIDED + ") AS hhc," +
        " (" + AGE_60_PLUS + " AND " + VISIT_OPEN + ") AS age60," +
        " (p.isNonHH = 0 AND IFNULL(h.amn_fuelUsedId, 0) IN " + SMOKE_FUEL_IDS + " AND " + VISIT_OPEN + ") AS indoorAir"

    private const val TAG_FROM = " FROM BEN_BASIC_CACHE p" +
        " LEFT JOIN HOUSEHOLD h ON h.householdId = p.hhId" +
        " LEFT JOIN TB_BEN_SUMMARY s ON s.beneficiaryId = p.benId" +
        " LEFT JOIN TB_DIAGNOSTICS d ON d.id = " + LATEST_D +
        " WHERE p.isDeactivate = 0 AND p.isDeath = 0 AND p.benId NOT IN " + TbCaseSql.CONFIRMED_BEN_IDS

    private const val ANY_TAG = " (pv.hhc = 1 OR pv.age60 = 1 OR pv.indoorAir = 1)"

    private const val TAGS_HEAD = "(SELECT " + TAG_COLUMNS + TAG_FROM + " AND "
    private const val TAGS_TAIL = ") pv"

    /** Under-5 household contacts (TPT priority), other contacts, age 60+, indoor air pollution; A-Z inside each. */
    private const val ORDER = " ORDER BY CASE WHEN pv.hhc = 1 AND pv.under5 = 1 THEN 0 WHEN pv.hhc = 1 THEN 1" +
        " WHEN pv.age60 = 1 THEN 2 ELSE 3 END," +
        " benName COLLATE NOCASE ASC, benSurname COLLATE NOCASE ASC, benId ASC"

    const val PAGE = "SELECT BEN_BASIC_CACHE.* FROM " + TAGS_HEAD + "p.villageId IN (:villageIds)" + TAGS_TAIL +
        " JOIN BEN_BASIC_CACHE ON BEN_BASIC_CACHE.benId = pv.pvBenId WHERE" + ANY_TAG +
        " AND (:priorityCategory = ''" +
        " OR (:priorityCategory = '" + CATEGORY_HHC + "' AND pv.hhc = 1)" +
        " OR (:priorityCategory = '" + CATEGORY_AGE_60 + "' AND pv.age60 = 1)" +
        " OR (:priorityCategory = '" + CATEGORY_INDOOR_AIR + "' AND pv.indoorAir = 1))" +
        BenListSql.FILTERS + ORDER + BenListSql.PAGE

    /** Scalar subquery: the list's size for :villageId with no filter or search. */
    const val COUNT = "(SELECT COUNT(*) FROM " + TAGS_HEAD + "p.villageId = :villageId" + TAGS_TAIL + " WHERE" + ANY_TAG + ")"

    /** Strip data for the loaded rows. */
    const val ROWS_IN = "SELECT pv.pvBenId AS benId, pv.hhc AS hhc, pv.age60 AS age60, pv.indoorAir AS indoorAir," +
        " pv.xrayReason AS xrayReason, pv.testInvalid AS testInvalid FROM (SELECT " + TAG_COLUMNS + ", " +
        XRAY_REASON + " AS xrayReason, " + TEST_INVALID + " AS testInvalid" + TAG_FROM +
        " AND p.benId IN (:benIds)) pv"
}
