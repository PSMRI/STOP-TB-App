package org.piramalswasthya.stoptb.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormElementSubmitMinimumTest {

    private fun picker(value: String?, minToSubmit: Long? = null) = FormElement(
        id = 1,
        inputType = InputType.NUMBER_PICKER,
        title = "Members",
        required = true,
        value = value,
        min = 0,
        max = 99,
        minToSubmit = minToSubmit
    )

    @Test
    fun withoutALimit_noValueIsBelowIt() {
        assertFalse(picker("0").isBelowSubmitMinimum())
        assertFalse(picker("-5").isBelowSubmitMinimum())
        assertFalse(picker(null).isBelowSubmitMinimum())
    }

    @Test
    fun valueUnderTheLimit_isBelow() {
        assertTrue(picker("0", minToSubmit = 1).isBelowSubmitMinimum())
        assertTrue(picker("3", minToSubmit = 4).isBelowSubmitMinimum())
    }

    @Test
    fun valueEqualToTheLimit_isNotBelow() {
        assertFalse(picker("1", minToSubmit = 1).isBelowSubmitMinimum())
        assertFalse(picker("4", minToSubmit = 4).isBelowSubmitMinimum())
    }

    @Test
    fun valueOverTheLimit_isNotBelow() {
        assertFalse(picker("2", minToSubmit = 1).isBelowSubmitMinimum())
        assertFalse(picker("99", minToSubmit = 4).isBelowSubmitMinimum())
    }

    // An empty field is reported by the required check, not by this one.
    @Test
    fun missingOrNonNumericValue_isNotBelow() {
        assertFalse(picker(null, minToSubmit = 1).isBelowSubmitMinimum())
        assertFalse(picker("", minToSubmit = 1).isBelowSubmitMinimum())
        assertFalse(picker("abc", minToSubmit = 1).isBelowSubmitMinimum())
    }
}
