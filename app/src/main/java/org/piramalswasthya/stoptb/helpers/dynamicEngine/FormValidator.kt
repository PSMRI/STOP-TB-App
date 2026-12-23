package org.piramalswasthya.stoptb.helpers.dynamicEngine

import org.piramalswasthya.stoptb.model.dynamicEntity.CounsellingQuestionDto
import org.piramalswasthya.stoptb.model.dynamicEntity.CounsellingValidationDto
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Answer validation shared by the Contact Tracing and Counselling forms.
 *
 * Each form keeps its own "required" / "mandatory if" check and passes the rule types it
 * supports ([CONTACT_TRACING_RULES], [COUNSELLING_RULES]); a rule type a form does not list is
 * ignored for that form, as before. Each rule works exactly as it did in the form that had it.
 */
object FormValidator {

    // Rule types the Contact Tracing form checks.
    val CONTACT_TRACING_RULES = setOf(
        "MAX_LENGTH", "EXACT_LENGTH", "RANGE", "NUMERIC_ONLY", "REGEX", "MIN_MAX_WORDS", "DATE_NOT_BEFORE"
    )

    // Rule types the Counselling form checks.
    val COUNSELLING_RULES = setOf("MAX_LENGTH", "REGEX", "MIN_DATE", "MAX_DATE")

    /**
     * Sets each visible question's errorMessage from [errorOf] (null clears it). Returns true
     * when none has an error.
     */
    fun validateQuestions(
        questions: List<CounsellingQuestionDto>,
        errorOf: (CounsellingQuestionDto) -> String?,
    ): Boolean {
        var allValid = true
        questions.filter { it.visible }.forEach { q ->
            q.errorMessage = errorOf(q)
            if (q.errorMessage != null) allValid = false
        }
        return allValid
    }

    /**
     * The error message of the first of [validations] (in order) that [answer] fails, among the
     * [rules] the form supports; null when it passes them all. [answerOf] gives another
     * question's answer by its uuid (DATE_NOT_BEFORE). [now] is the current time.
     */
    fun ruleError(
        answer: String,
        validations: List<CounsellingValidationDto>?,
        rules: Set<String>,
        answerOf: (questionUuid: String) -> String? = { null },
        now: () -> Date = { Date() },
    ): String? {
        validations?.forEach { v ->
            if (v.validationType !in rules) return@forEach
            val failed = when (v.validationType) {
                "MAX_LENGTH" -> {
                    val max = v.validationParam.toIntOrNull()
                    max != null && answer.length > max
                }
                "EXACT_LENGTH" -> {
                    val len = v.validationParam.toIntOrNull()
                    len != null && answer.length != len
                }
                "RANGE" -> {
                    val parts = v.validationParam.split("-")
                    val min = parts.getOrNull(0)?.toIntOrNull()
                    val max = parts.getOrNull(1)?.toIntOrNull()
                    val num = answer.toIntOrNull()
                    num == null || (min != null && num < min) || (max != null && num > max)
                }
                "NUMERIC_ONLY" -> answer.toIntOrNull() == null
                "REGEX" -> try {
                    !v.validationParam.toRegex().matches(answer)
                } catch (e: Exception) {
                    false // Ignore invalid regex pattern
                }
                "MIN_MAX_WORDS" -> {
                    val parts = v.validationParam.split("-")
                    val min = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    val max = parts.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
                    val wordCount = answer.trim().split(Regex("\\s+")).size
                    wordCount < min || wordCount > max
                }
                "DATE_NOT_BEFORE" -> isBeforeDateBound(answer, v.validationParam, answerOf, now)
                "MIN_DATE", "MAX_DATE" -> isOutsideDateLimit(answer, v.validationType, v.validationParam, now)
                else -> false
            }
            if (failed) return v.errorMessage
        }
        return null
    }

    /** Contact Tracing's DATE_NOT_BEFORE: dd-MM-yyyy answer before TODAY, a yyyy-MM-dd date or another answer. */
    private fun isBeforeDateBound(
        answer: String,
        param: String,
        answerOf: (String) -> String?,
        now: () -> Date,
    ): Boolean {
        val boundDateStr = when {
            param.equals("TODAY", true) ->
                SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(now())
            param.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) ->
                try {
                    SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).parse(param)
                        ?.let { SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).format(it) }
                } catch (_: Exception) {
                    null
                }
            else -> answerOf(param) // reference to another question's answer
        } ?: return false
        return try {
            val fmt = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
            val bound = fmt.parse(boundDateStr)
            val actual = fmt.parse(answer)
            bound != null && actual != null && actual.before(bound)
        } catch (_: Exception) {
            false
        }
    }

    /** Counselling's MIN_DATE / MAX_DATE: dd-MM-yyyy answer against start of TODAY or a yyyy-MM-dd date. */
    private fun isOutsideDateLimit(answer: String, type: String, param: String, now: () -> Date): Boolean = try {
        val dateVal = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).parse(answer)
        if (dateVal == null) {
            false
        } else {
            val targetDate: Date? = if (param.equals("TODAY", ignoreCase = true)) {
                Calendar.getInstance().apply {
                    time = now()
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.time
            } else {
                SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).parse(param)
            }
            when {
                targetDate == null -> false
                type == "MIN_DATE" -> dateVal.before(targetDate)
                else -> dateVal.after(targetDate)
            }
        }
    } catch (e: Exception) {
        false // ignore date parse issues
    }
}
