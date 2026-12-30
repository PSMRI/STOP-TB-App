package org.piramalswasthya.stoptb.ui.home_activity.vital_screen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VitalInputRulesTest {

    @Test
    fun emptyFieldsAreValidAndShowNoAlert() {
        for (text in listOf(null, "", "  ")) {
            assertTrue(VitalInputRules.isSpo2Valid(text))
            assertTrue(VitalInputRules.isHaemoglobinValid(text))
            assertFalse(VitalInputRules.needsLowOxygenAlert(text))
        }
    }

    @Test
    fun spo2AcceptsWholeNumbersFrom50To100() {
        listOf("50", "89", "95", "100").forEach { assertTrue(it, VitalInputRules.isSpo2Valid(it)) }
        listOf("0", "49", "101", "95.5", "abc").forEach { assertFalse(it, VitalInputRules.isSpo2Valid(it)) }
    }

    @Test
    fun lowOxygenAlertShowsOnlyBelow90() {
        listOf("50", "89").forEach { assertTrue(it, VitalInputRules.needsLowOxygenAlert(it)) }
        listOf("90", "94", "100").forEach { assertFalse(it, VitalInputRules.needsLowOxygenAlert(it)) }
    }

    @Test
    fun haemoglobinAcceptsOneDecimalFrom2To20() {
        listOf("2", "2.0", "9.5", "10", "20", "20.0").forEach { assertTrue(it, VitalInputRules.isHaemoglobinValid(it)) }
        listOf("1.9", "20.1", "0", "99", "9.55", ".", "abc").forEach { assertFalse(it, VitalInputRules.isHaemoglobinValid(it)) }
    }

    @Test
    fun haemoglobinTypingStopsAtOneDecimalPlace() {
        listOf("", "1", "12", "12.", "12.5").forEach { assertTrue(it, VitalInputRules.isHaemoglobinTypingAllowed(it)) }
        listOf("12.55", "123", "1.2.", "-1", "a").forEach { assertFalse(it, VitalInputRules.isHaemoglobinTypingAllowed(it)) }
    }
}
