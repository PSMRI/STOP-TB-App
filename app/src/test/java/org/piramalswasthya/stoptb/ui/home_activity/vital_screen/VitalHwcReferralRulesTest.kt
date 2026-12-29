package org.piramalswasthya.stoptb.ui.home_activity.vital_screen

import org.junit.Assert.assertEquals
import org.junit.Test

class VitalHwcReferralRulesTest {

    private fun triggers(pulse: Int? = null, spo2: Int? = null, haemoglobin: Double? = null) =
        VitalHwcReferralRules.getReferralTriggers(
            temperature = null,
            pulse = pulse,
            systolic = null,
            diastolic = null,
            rbs = null,
            spo2 = spo2,
            haemoglobin = haemoglobin,
            presentExaminationFindings = emptyList()
        )

    @Test
    fun emptyValuesCauseNoReferral() {
        assertEquals(emptyList<String>(), triggers())
    }

    @Test
    fun spo2Below95IsReferred() {
        assertEquals(listOf("Low SpO2: 94%"), triggers(spo2 = 94))
        assertEquals(listOf("Low SpO2: 89%"), triggers(spo2 = 89))
        assertEquals(emptyList<String>(), triggers(spo2 = 95))
        assertEquals(emptyList<String>(), triggers(spo2 = 100))
    }

    @Test
    fun haemoglobinOf10OrLowerIsReferred() {
        assertEquals(listOf("Low Haemoglobin: 10 g/dL"), triggers(haemoglobin = 10.0))
        assertEquals(listOf("Low Haemoglobin: 9.5 g/dL"), triggers(haemoglobin = 9.5))
        assertEquals(emptyList<String>(), triggers(haemoglobin = 10.1))
        assertEquals(emptyList<String>(), triggers(haemoglobin = 20.0))
    }

    @Test
    fun normalValuesKeepAReferralFromAnotherVital() {
        assertEquals(listOf("High Pulse: 120 BPM"), triggers(pulse = 120, spo2 = 98, haemoglobin = 13.0))
    }
}
