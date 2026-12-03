package org.piramalswasthya.stoptb.database.room.dao

import androidx.room.Query
import org.piramalswasthya.stoptb.model.TptDashboardRow

/**
 * Raw rows behind the dashboard TPT tile, for beneficiaries in the selected village:
 * - CFU:   submitted Contact Follow Up clinical screening answer (value = optionValue, date = CFU_FOLLOW_UP_DATE)
 * - START: submitted Start TPT (date = TFU_START_DATE)
 * - VISIT: each TPT follow-up visit, live or history copy (value = TFU_OUTCOME_STATUS, date = TFU_VISIT_DATE)
 * TptDashboardCalculator turns them into counts. Only contacts have these forms, so the set stays small
 * at 1M beneficiaries. CROSS JOIN keeps that order (form/question first, then id lookups); without it
 * SQLite scans every form answer and starts from the village's beneficiaries. Part of [TBDao].
 */
interface TptDashboardQueries {

    @Query("""
        SELECT x.beneficiaryId AS beneficiaryId, b.gender AS gender, b.dob AS dob, x.kind AS kind,
               x.value AS value, x.dateText AS dateText, x.createdAt AS createdAt, x.responseId AS responseId
        FROM (
            SELECT r.beneficiaryId AS beneficiaryId, 'CFU' AS kind, qo.optionValue AS value,
                (SELECT qd.answerText FROM t_section_response sd
                    JOIN t_question_response qd ON qd.sectionResponseId = sd.sectionResponseId
                    JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                    WHERE sd.formResponseId = r.responseId AND sqd.questionUuid = 'CFU_FOLLOW_UP_DATE' LIMIT 1) AS dateText,
                r.createdAt AS createdAt, r.responseId AS responseId
            FROM t_section_question sq
            CROSS JOIN t_question_response qr ON qr.questionId = sq.questionId
            CROSS JOIN t_question_option qo ON qo.optionId = qr.optionId
            CROSS JOIN t_section_response sr ON sr.sectionResponseId = qr.sectionResponseId
            CROSS JOIN t_form_response r ON r.responseId = sr.formResponseId
            WHERE sq.questionUuid = 'CFU_CLINICAL_SCREENING_STATUS'
              AND r.isHistorySnapshot = 0 AND r.status IN ('SUBMITTED', 'COMPLETE', 'COMPLETED')

            UNION ALL

            SELECT r.beneficiaryId, 'START', NULL,
                (SELECT qd.answerText FROM t_question_response qd
                    JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                    WHERE qd.sectionResponseId = sr.sectionResponseId AND sqd.questionUuid = 'TFU_START_DATE' LIMIT 1),
                r.createdAt, r.responseId
            FROM t_dynamic_form f
            CROSS JOIN t_form_version v ON v.formId = f.formId
            CROSS JOIN t_form_response r ON r.formVersionId = v.versionId
            CROSS JOIN t_section_response sr ON sr.formResponseId = r.responseId
            CROSS JOIN t_form_section fs ON fs.sectionId = sr.sectionId
            WHERE f.formType = 'TPT_FOLLOW_UP' AND fs.sectionPhase = 'PRE_SUBMIT'
              AND r.isHistorySnapshot = 0 AND r.status IN ('SUBMITTED', 'COMPLETE', 'COMPLETED')

            UNION ALL

            SELECT r.beneficiaryId, 'VISIT',
                (SELECT qo2.optionValue FROM t_question_response qd
                    JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                    JOIN t_question_option qo2 ON qo2.optionId = qd.optionId
                    WHERE qd.sectionResponseId = sr.sectionResponseId AND sqd.questionUuid = 'TFU_OUTCOME_STATUS' LIMIT 1),
                (SELECT qd.answerText FROM t_question_response qd
                    JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                    WHERE qd.sectionResponseId = sr.sectionResponseId AND sqd.questionUuid = 'TFU_VISIT_DATE' LIMIT 1),
                r.createdAt, r.responseId
            FROM t_dynamic_form f
            CROSS JOIN t_form_version v ON v.formId = f.formId
            CROSS JOIN t_form_response r ON r.formVersionId = v.versionId
            CROSS JOIN t_section_response sr ON sr.formResponseId = r.responseId
            CROSS JOIN t_form_section fs ON fs.sectionId = sr.sectionId
            WHERE f.formType = 'TPT_FOLLOW_UP' AND fs.sectionPhase = 'POST_SUBMIT'
              AND (r.isHistorySnapshot = 1 OR r.status IN ('COMPLETE', 'COMPLETED'))
        ) x
        CROSS JOIN BENEFICIARY b ON b.beneficiaryId = x.beneficiaryId
        WHERE IFNULL(b.isDeactivate, 0) = 0
        AND (b.loc_village_id IN (:assignedVillageIds) AND (:villageName = '' OR b.loc_village_name = :villageName OR b.loc_village_name LIKE REPLACE(REPLACE(REPLACE(:villageName, CHAR(92), CHAR(92) || CHAR(92)), '%', CHAR(92) || '%'), '_', CHAR(92) || '_') || ' (%' ESCAPE CHAR(92) OR b.loc_village_name LIKE REPLACE(REPLACE(REPLACE(:villageName, CHAR(92), CHAR(92) || CHAR(92)), '%', CHAR(92) || '%'), '_', CHAR(92) || '_') || '(%' ESCAPE CHAR(92)))
    """)
    suspend fun getDashboardTptRows(assignedVillageIds: List<Int>, villageName: String): List<TptDashboardRow>
}
