package org.piramalswasthya.stoptb.ui.home_activity.vital_screen

/** Input rules for the optional SpO2 (STOP-1035) and Haemoglobin (STOP-1036) fields. */
object  VitalInputRules {

    private val HAEMOGLOBIN_TYPING = Regex("\\d{0,2}(\\.\\d?)?")

    /** Empty is valid: the field is optional. */
    fun isSpo2Valid(text: String?): Boolean {
        val value = text?.trim().orEmpty()
        return value.isEmpty() || value.toIntOrNull()?.let { it in 50..100 } == true
    }

    /** Empty is valid: the field is optional. */
    fun isHaemoglobinValid(text: String?): Boolean {
        val value = text?.trim().orEmpty()
        return value.isEmpty() ||
            (isHaemoglobinTypingAllowed(value) && value.toDoubleOrNull()?.let { it in 2.0..20.0 } == true)
    }

    /** What may stand in the field while typing: up to two digits and one decimal place. */
    fun isHaemoglobinTypingAllowed(text: String): Boolean = HAEMOGLOBIN_TYPING.matches(text)

    /** Below 90% the nurse is told to refer immediately. */
    fun needsLowOxygenAlert(spo2Text: String?): Boolean =
        spo2Text?.trim()?.toIntOrNull()?.let { it < 90 } == true
}
