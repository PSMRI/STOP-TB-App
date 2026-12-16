package org.piramalswasthya.stoptb.database.room.dao

import org.piramalswasthya.stoptb.database.room.TbBenSummarySql

/**
 * Pending List strip data for the loaded rows only: dates from TB_BEN_SUMMARY, reasons and the
 * Invalid tag from the latest TB_DIAGNOSTICS row when it holds that test, else TB_SUSPECTED.
 */
object PendingRowSql {

    private const val LATEST_D = "(SELECT id FROM TB_DIAGNOSTICS WHERE benId = s.beneficiaryId ORDER BY id DESC LIMIT 1)"
    private const val LATEST_TS = "(SELECT id FROM TB_SUSPECTED WHERE benId = s.beneficiaryId ORDER BY id DESC LIMIT 1)"
    // Same per-test precedence as the summary's xrayOpen / tnOpen.
    private const val XRAY_RESULT = "UPPER(TRIM(IFNULL(CASE WHEN " + TbBenSummarySql.XRAY_IN_D +
        " THEN d.chestXRayResult ELSE ts.chestXRayResult END, '')))"
    private const val NAAT_RESULT = "UPPER(TRIM(IFNULL(CASE WHEN " + TbBenSummarySql.NAAT_IN_D +
        " THEN d.naatResult ELSE ts.naatResult END, '')))"

    private const val TB_PRESUMPTIVE = "('POSITIVE', 'TB PRESUMPTIVE')"
    private const val ABNORMAL_NOT_PRESUMPTIVE = "('ABNORMAL BUT NOT TB PRESUMPTIVE')"

    /**
     * X-ray result that sent the beneficiary to NAAT: the latest result when it is one of
     * PRESUMPTIVE_XRAY, else any earlier result (the list itself takes any record).
     */
    private const val XRAY_TB_PRESUMPTIVE =
        "(CASE WHEN " + XRAY_RESULT + " IN " + TbBenSummarySql.PRESUMPTIVE_XRAY + " THEN " + XRAY_RESULT + " IN " + TB_PRESUMPTIVE +
            " ELSE (EXISTS (SELECT 1 FROM TB_SUSPECTED t1 WHERE t1.benId = s.beneficiaryId" +
            " AND UPPER(IFNULL(t1.chestXRayResult, '')) IN " + TB_PRESUMPTIVE + ")" +
            " OR EXISTS (SELECT 1 FROM TB_DIAGNOSTICS t2 WHERE t2.benId = s.beneficiaryId" +
            " AND UPPER(IFNULL(t2.chestXRayResult, '')) IN " + TB_PRESUMPTIVE + ")) END)"
    private const val XRAY_ABNORMAL =
        "(CASE WHEN " + XRAY_RESULT + " IN " + TbBenSummarySql.PRESUMPTIVE_XRAY + " THEN " + XRAY_RESULT + " IN " + ABNORMAL_NOT_PRESUMPTIVE +
            " ELSE (EXISTS (SELECT 1 FROM TB_SUSPECTED t1 WHERE t1.benId = s.beneficiaryId" +
            " AND UPPER(IFNULL(t1.chestXRayResult, '')) IN " + ABNORMAL_NOT_PRESUMPTIVE + ")" +
            " OR EXISTS (SELECT 1 FROM TB_DIAGNOSTICS t2 WHERE t2.benId = s.beneficiaryId" +
            " AND UPPER(IFNULL(t2.chestXRayResult, '')) IN " + ABNORMAL_NOT_PRESUMPTIVE + ")) END)"

    const val ROWS_IN = "SELECT s.beneficiaryId AS benId, s.xrayRef, s.tnRef," +
        " (s.benPreg = 1 OR s.pregVitals = 1) AS pregnant," +
        " " + XRAY_TB_PRESUMPTIVE + " AS xrayPresumptive," +
        " " + XRAY_ABNORMAL + " AS xrayAbnormal," +
        " EXISTS (SELECT 1 FROM TB_SCREENING t3 WHERE t3.benId = s.beneficiaryId AND (t3.coughMoreThan2Weeks = 1" +
        " OR t3.bloodInSputum = 1 OR t3.feverMoreThan2Weeks = 1 OR t3.riseOfFever = 1 OR t3.lossOfAppetite = 1" +
        " OR t3.lossOfWeight = 1 OR t3.nightSweats = 1 OR UPPER(IFNULL(t3.asymptomatic, '')) = 'NO')) AS symptomatic," +
        " (" + XRAY_RESULT + " IN " + TbBenSummarySql.XRAY_INVALID + ") AS xrayInvalid," +
        " (" + NAAT_RESULT + " IN " + TbBenSummarySql.NAAT_INVALID + ") AS naatInvalid" +
        " FROM TB_BEN_SUMMARY s" +
        " LEFT JOIN TB_DIAGNOSTICS d ON d.id = " + LATEST_D +
        " LEFT JOIN TB_SUSPECTED ts ON ts.id = " + LATEST_TS +
        " WHERE s.beneficiaryId IN (:benIds)"
}
