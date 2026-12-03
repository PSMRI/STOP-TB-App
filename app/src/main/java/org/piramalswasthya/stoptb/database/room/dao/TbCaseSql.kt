package org.piramalswasthya.stoptb.database.room.dao

/**
 * The one definition of "Presumptive TB" and "TB Confirmed", shared by the lists, their home-card
 * counts and the dashboard tiles so the numbers can't disagree.
 *
 * Fragments are plain SQL, spliced into @Query strings. They expect these table aliases:
 * `scr` = TB_SCREENING, `sus` = TB_SUSPECTED, `dx` = TB_DIAGNOSTICS (sus and dx LEFT JOINed).
 *
 * Rules (product, 2026-11-10):
 * - Presumptive: any TB Screening symptom or "Other Details" answer is Yes (the same answers as
 *   TBScreeningDataset.TbScreeningUtils.isPresumptive, including the six later questions), or the chest X-ray is Positive /
 *   TB Presumptive / Abnormal but not TB Presumptive - and the person is not confirmed and not
 *   on treatment.
 * - Confirmed: either confirmed flag, or NAAT/TrueNat positive (MTB Detected), or liquid culture
 *   positive, on the suspected or the diagnostics record. The app sets both flags when MTB is
 *   detected; checking the results too covers records synced from elsewhere.
 */
object TbCaseSql {

    const val SYMPTOMATIC = "(scr.coughMoreThan2Weeks = 1 OR scr.bloodInSputum = 1" +
        " OR scr.feverMoreThan2Weeks = 1 OR scr.riseOfFever = 1 OR scr.lossOfAppetite = 1" +
        " OR scr.lossOfWeight = 1 OR scr.nightSweats = 1 OR scr.historyOfTb = 1" +
        " OR scr.takingAntiTBDrugs = 1 OR scr.familySufferingFromTB = 1" +
        " OR scr.chestPain = 1 OR scr.shortnessOfBreath = 1 OR scr.fatigue = 1 OR scr.otherSymptoms = 1" +
        " OR scr.failureToGainWeightInChildren = 1 OR scr.decreasedActivityOrPlayfulnessInChildren = 1)"

    private const val PRESUMPTIVE_XRAY_VALUES = "('POSITIVE', 'TB PRESUMPTIVE', 'ABNORMAL BUT NOT TB PRESUMPTIVE')"

    const val XRAY_PRESUMPTIVE = "(UPPER(IFNULL(sus.chestXRayResult, '')) IN " + PRESUMPTIVE_XRAY_VALUES +
        " OR UPPER(IFNULL(dx.chestXRayResult, '')) IN " + PRESUMPTIVE_XRAY_VALUES + ")"

    internal const val POSITIVE_NAAT_VALUES = "('POSITIVE', 'MTB DETECTED', 'TB POSITIVE')"

    /** [POSITIVE_NAAT_VALUES] for Kotlin checks (upper case); a unit test keeps the two equal. */
    val POSITIVE_NAAT_RESULTS: Set<String> = setOf("POSITIVE", "MTB DETECTED", "TB POSITIVE")

    /**
     * Confirmed through the suspected record (its own visit date applies on the dashboard): a flag
     * or a positive lab result. The app's forms set both flags from the NAAT result, but a record
     * synced from elsewhere can carry only the result, as on the diagnostics record.
     */
    const val SUSPECTED_CONFIRMED = "(IFNULL(sus.isConfirmed, 0) = 1 OR IFNULL(sus.isTBConfirmed, 0) = 1" +
        " OR UPPER(IFNULL(sus.naatResult, '')) IN " + POSITIVE_NAAT_VALUES +
        " OR UPPER(IFNULL(sus.liquidCultureResult, '')) = 'POSITIVE')"

    /** Confirmed through the diagnostics record: a flag or a positive lab result. */
    const val DIAGNOSTICS_CONFIRMED = "(IFNULL(dx.isConfirmed, 0) = 1 OR IFNULL(dx.isTBConfirmed, 0) = 1" +
        " OR UPPER(IFNULL(dx.naatResult, '')) IN " + POSITIVE_NAAT_VALUES +
        " OR UPPER(IFNULL(dx.liquidCultureResult, '')) = 'POSITIVE')"

    const val CONFIRMED = "(" + SUSPECTED_CONFIRMED + " OR " + DIAGNOSTICS_CONFIRMED + ")"

    /**
     * benIds that are [CONFIRMED], as a subquery for `benId IN (...)`. Same set as joining both
     * tables and testing [CONFIRMED] (confirmed through either table), but it starts from the few
     * confirmed rows instead of testing every beneficiary of the village: 100K device DB, host
     * 0.28-0.80 s -> 0.016 s for the Confirmed list.
     */
    const val CONFIRMED_BEN_IDS = "(SELECT sus.benId FROM TB_SUSPECTED sus WHERE " + SUSPECTED_CONFIRMED +
        " UNION SELECT dx.benId FROM TB_DIAGNOSTICS dx WHERE " + DIAGNOSTICS_CONFIRMED + ")"

    /**
     * "Not confirmed" is decided per beneficiary ([CONFIRMED_BEN_IDS]), not per joined row: a
     * beneficiary can have several suspected / diagnostics rows, and an older unconfirmed row
     * must not keep someone in Presumptive who is confirmed through a newer one (they would be in
     * both lists). benId is NOT NULL in both tables, so NOT IN is safe.
     */
    const val PRESUMPTIVE = "((" + SYMPTOMATIC + " OR " + XRAY_PRESUMPTIVE + ")" +
        " AND scr.benId NOT IN " + CONFIRMED_BEN_IDS +
        " AND NOT EXISTS (SELECT 1 FROM TB_CONFIRMED_TREATMENT tc WHERE tc.benId = scr.benId))"
}
