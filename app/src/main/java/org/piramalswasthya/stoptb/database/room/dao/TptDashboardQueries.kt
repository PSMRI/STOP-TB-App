package org.piramalswasthya.stoptb.database.room.dao

import androidx.room.Query
import org.piramalswasthya.stoptb.model.TptDashboardRow

/**
 * Raw rows behind the dashboard TPT tile, for beneficiaries in the selected village:
 * - CFU:   submitted Contact Follow Up clinical screening answer (value = optionValue, date = CFU_FOLLOW_UP_DATE)
 * - START: submitted Start TPT (date = TFU_START_DATE)
 * - VISIT: each TPT follow-up visit, live or history copy (value = TFU_OUTCOME_STATUS, date = TFU_VISIT_DATE)
 * TptDashboardCalculator turns them into counts. Starts from the village's beneficiaries and follows
 * index lookups, so the cost grows with the village, not the whole tablet (at 1M: ~40 ms for a
 * 5k village, ~0.3 s for 100k, desktop sqlite). CROSS JOIN keeps that order. Part of [TBDao].
 */
interface TptDashboardQueries {

    @Query("""
        SELECT b.beneficiaryId AS beneficiaryId, b.gender AS gender, b.dob AS dob, 'CFU' AS kind,
               qo.optionValue AS value,
               (SELECT qd.answerText FROM t_section_response sd
                    JOIN t_question_response qd ON qd.sectionResponseId = sd.sectionResponseId
                    JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                    WHERE sd.formResponseId = r.responseId AND sqd.questionUuid = 'CFU_FOLLOW_UP_DATE' LIMIT 1) AS dateText,
               r.createdAt AS createdAt, r.responseId AS responseId
        FROM BENEFICIARY b
        CROSS JOIN t_form_response r ON r.beneficiaryId = b.beneficiaryId
        CROSS JOIN t_form_version v ON v.versionId = r.formVersionId
        CROSS JOIN t_dynamic_form f ON f.formId = v.formId
        CROSS JOIN t_section_response sr ON sr.formResponseId = r.responseId
        CROSS JOIN t_question_response qr ON qr.sectionResponseId = sr.sectionResponseId
        CROSS JOIN t_section_question sq ON sq.questionId = qr.questionId
        CROSS JOIN t_question_option qo ON qo.optionId = qr.optionId
        WHERE IFNULL(b.isDeactivate, 0) = 0
        AND (b.loc_village_id IN (:assignedVillageIds) AND (:villageName = '' OR b.loc_village_name = :villageName OR b.loc_village_name LIKE REPLACE(REPLACE(REPLACE(:villageName, CHAR(92), CHAR(92) || CHAR(92)), '%', CHAR(92) || '%'), '_', CHAR(92) || '_') || ' (%' ESCAPE CHAR(92) OR b.loc_village_name LIKE REPLACE(REPLACE(REPLACE(:villageName, CHAR(92), CHAR(92) || CHAR(92)), '%', CHAR(92) || '%'), '_', CHAR(92) || '_') || '(%' ESCAPE CHAR(92)))
          AND f.formType = 'CONTACT_FOLLOW_UP' AND sq.questionUuid = 'CFU_CLINICAL_SCREENING_STATUS'
          AND r.isHistorySnapshot = 0 AND r.status IN ('SUBMITTED', 'COMPLETE', 'COMPLETED')

        UNION ALL

        SELECT b.beneficiaryId, b.gender, b.dob,
               CASE fs.sectionPhase WHEN 'PRE_SUBMIT' THEN 'START' ELSE 'VISIT' END,
               CASE WHEN fs.sectionPhase = 'POST_SUBMIT' THEN
                   (SELECT qo2.optionValue FROM t_question_response qd
                        JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                        JOIN t_question_option qo2 ON qo2.optionId = qd.optionId
                        WHERE qd.sectionResponseId = sr.sectionResponseId AND sqd.questionUuid = 'TFU_OUTCOME_STATUS' LIMIT 1)
               END,
               (SELECT qd.answerText FROM t_question_response qd
                    JOIN t_section_question sqd ON sqd.questionId = qd.questionId
                    WHERE qd.sectionResponseId = sr.sectionResponseId
                      AND sqd.questionUuid = CASE fs.sectionPhase WHEN 'PRE_SUBMIT' THEN 'TFU_START_DATE' ELSE 'TFU_VISIT_DATE' END
                    LIMIT 1),
               r.createdAt, r.responseId
        FROM BENEFICIARY b
        CROSS JOIN t_form_response r ON r.beneficiaryId = b.beneficiaryId
        CROSS JOIN t_form_version v ON v.versionId = r.formVersionId
        CROSS JOIN t_dynamic_form f ON f.formId = v.formId
        CROSS JOIN t_section_response sr ON sr.formResponseId = r.responseId
        CROSS JOIN t_form_section fs ON fs.sectionId = sr.sectionId
        WHERE IFNULL(b.isDeactivate, 0) = 0
        AND (b.loc_village_id IN (:assignedVillageIds) AND (:villageName = '' OR b.loc_village_name = :villageName OR b.loc_village_name LIKE REPLACE(REPLACE(REPLACE(:villageName, CHAR(92), CHAR(92) || CHAR(92)), '%', CHAR(92) || '%'), '_', CHAR(92) || '_') || ' (%' ESCAPE CHAR(92) OR b.loc_village_name LIKE REPLACE(REPLACE(REPLACE(:villageName, CHAR(92), CHAR(92) || CHAR(92)), '%', CHAR(92) || '%'), '_', CHAR(92) || '_') || '(%' ESCAPE CHAR(92)))
          AND f.formType = 'TPT_FOLLOW_UP'
          AND ((fs.sectionPhase = 'PRE_SUBMIT' AND r.isHistorySnapshot = 0 AND r.status IN ('SUBMITTED', 'COMPLETE', 'COMPLETED'))
            OR (fs.sectionPhase = 'POST_SUBMIT' AND (r.isHistorySnapshot = 1 OR r.status IN ('COMPLETE', 'COMPLETED'))))
    """)
    suspend fun getDashboardTptRows(assignedVillageIds: List<Int>, villageName: String): List<TptDashboardRow>
}
