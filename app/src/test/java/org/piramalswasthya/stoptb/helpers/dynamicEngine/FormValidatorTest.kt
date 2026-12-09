package org.piramalswasthya.stoptb.helpers.dynamicEngine

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.helpers.dynamicEngine.FormValidator.CONTACT_TRACING_RULES
import org.piramalswasthya.stoptb.helpers.dynamicEngine.FormValidator.COUNSELLING_RULES
import org.piramalswasthya.stoptb.model.dynamicEntity.CounsellingQuestionDto
import org.piramalswasthya.stoptb.model.dynamicEntity.CounsellingValidationDto
import java.text.SimpleDateFormat
import java.util.Locale

class FormValidatorTest {

    private val today = SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.ENGLISH).parse("15-06-2025 14:30")!!
    private val now = { today }

    private fun rule(type: String, param: String) = CounsellingValidationDto(
        validationType = type, validationParam = param, errorMessage = "$type failed"
    )

    private fun ct(answer: String, vararg rules: CounsellingValidationDto, answerOf: (String) -> String? = { null }) =
        FormValidator.ruleError(answer, rules.toList(), CONTACT_TRACING_RULES, answerOf, now)

    private fun counselling(answer: String, vararg rules: CounsellingValidationDto) =
        FormValidator.ruleError(answer, rules.toList(), COUNSELLING_RULES, now = now)

    private fun question(uuid: String, visible: Boolean = true) = CounsellingQuestionDto(
        questionId = 1, questionUuid = uuid, questionText = uuid, questionType = "TEXT",
        isMandatory = false, displayOrder = 1, visible = visible
    )

    // --- shared rules ---

    @Test
    fun `MAX_LENGTH fails only above the limit, for both forms`() {
        assertThat(ct("abcd", rule("MAX_LENGTH", "3"))).isEqualTo("MAX_LENGTH failed")
        assertThat(ct("abc", rule("MAX_LENGTH", "3"))).isNull()
        assertThat(counselling("abcd", rule("MAX_LENGTH", "3"))).isEqualTo("MAX_LENGTH failed")
        assertThat(ct("abcd", rule("MAX_LENGTH", "x"))).isNull()
    }

    @Test
    fun `REGEX must match the whole answer and an invalid pattern is ignored`() {
        assertThat(ct("12a", rule("REGEX", "\\d+"))).isEqualTo("REGEX failed")
        assertThat(counselling("123", rule("REGEX", "\\d+"))).isNull()
        assertThat(counselling("123", rule("REGEX", "[unclosed"))).isNull()
    }

    @Test
    fun `the first failing rule wins`() {
        val error = ct("abcd", rule("NUMERIC_ONLY", ""), rule("MAX_LENGTH", "2"))
        assertThat(error).isEqualTo("NUMERIC_ONLY failed")
    }

    // --- rules each form supports ---

    @Test
    fun `rules a form does not support are ignored`() {
        // Contact Tracing ignores MIN_DATE; Counselling ignores NUMERIC_ONLY, RANGE and the rest.
        assertThat(ct("01-01-2000", rule("MIN_DATE", "TODAY"))).isNull()
        assertThat(counselling("abc", rule("NUMERIC_ONLY", ""))).isNull()
        assertThat(counselling("99", rule("RANGE", "1-10"))).isNull()
        assertThat(counselling("ab", rule("EXACT_LENGTH", "5"))).isNull()
    }

    @Test
    fun `contact tracing EXACT_LENGTH, RANGE and NUMERIC_ONLY`() {
        assertThat(ct("1234", rule("EXACT_LENGTH", "5"))).isEqualTo("EXACT_LENGTH failed")
        assertThat(ct("12345", rule("EXACT_LENGTH", "5"))).isNull()
        assertThat(ct("11", rule("RANGE", "1-10"))).isEqualTo("RANGE failed")
        assertThat(ct("abc", rule("RANGE", "1-10"))).isEqualTo("RANGE failed")
        assertThat(ct("10", rule("RANGE", "1-10"))).isNull()
        assertThat(ct("1.5", rule("NUMERIC_ONLY", ""))).isEqualTo("NUMERIC_ONLY failed")
        assertThat(ct("15", rule("NUMERIC_ONLY", ""))).isNull()
    }

    @Test
    fun `contact tracing MIN_MAX_WORDS counts words`() {
        assertThat(ct("one two", rule("MIN_MAX_WORDS", "3-5"))).isEqualTo("MIN_MAX_WORDS failed")
        assertThat(ct("  one two three ", rule("MIN_MAX_WORDS", "3-5"))).isNull()
    }

    @Test
    fun `contact tracing DATE_NOT_BEFORE against today, a fixed date and another answer`() {
        assertThat(ct("14-06-2025", rule("DATE_NOT_BEFORE", "TODAY"))).isEqualTo("DATE_NOT_BEFORE failed")
        assertThat(ct("15-06-2025", rule("DATE_NOT_BEFORE", "TODAY"))).isNull()
        assertThat(ct("31-12-2024", rule("DATE_NOT_BEFORE", "2025-01-01"))).isEqualTo("DATE_NOT_BEFORE failed")
        val otherAnswer = { uuid: String -> if (uuid == "START") "10-06-2025" else null }
        assertThat(ct("09-06-2025", rule("DATE_NOT_BEFORE", "START"), answerOf = otherAnswer)).isEqualTo("DATE_NOT_BEFORE failed")
        assertThat(ct("09-06-2025", rule("DATE_NOT_BEFORE", "MISSING"), answerOf = otherAnswer)).isNull()
        assertThat(ct("not a date", rule("DATE_NOT_BEFORE", "TODAY"))).isNull()
    }

    @Test
    fun `counselling MIN_DATE and MAX_DATE against start of today or a fixed date`() {
        assertThat(counselling("14-06-2025", rule("MIN_DATE", "TODAY"))).isEqualTo("MIN_DATE failed")
        assertThat(counselling("15-06-2025", rule("MIN_DATE", "TODAY"))).isNull()
        // Start of today: today's date itself is after it.
        assertThat(counselling("15-06-2025", rule("MAX_DATE", "TODAY"))).isNull()
        assertThat(counselling("16-06-2025", rule("MAX_DATE", "TODAY"))).isEqualTo("MAX_DATE failed")
        assertThat(counselling("02-01-2025", rule("MAX_DATE", "2025-01-01"))).isEqualTo("MAX_DATE failed")
        assertThat(counselling("not a date", rule("MIN_DATE", "TODAY"))).isNull()
    }

    @Test
    fun `no validations means no error`() {
        assertThat(FormValidator.ruleError("x", null, CONTACT_TRACING_RULES)).isNull()
    }

    // --- section loop ---

    @Test
    fun `validateQuestions sets and clears errors on visible questions only`() {
        val failing = question("A")
        val passing = question("B").also { it.errorMessage = "old error" }
        val hidden = question("C", visible = false).also { it.errorMessage = "kept" }

        val valid = FormValidator.validateQuestions(listOf(failing, passing, hidden)) { q ->
            if (q.questionUuid == "A") "required" else null
        }

        assertThat(valid).isFalse()
        assertThat(failing.errorMessage).isEqualTo("required")
        assertThat(passing.errorMessage).isNull()
        assertThat(hidden.errorMessage).isEqualTo("kept")
    }

    @Test
    fun `validateQuestions is valid when nothing fails`() {
        assertThat(FormValidator.validateQuestions(listOf(question("A"))) { null }).isTrue()
    }
}
