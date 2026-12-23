package org.piramalswasthya.stoptb.configuration

/**
 * "History of TB" in TB Screening (STOP-904): the time since TB treatment completion, asked when
 * History of TB = Yes, and the TB Care alert shown in the status banner.
 *
 * [UNITS] are what is stored and sent to the server, always in English. The form shows the
 * translated labels from R.array.tb_treatment_completion_unit_array, in the same order.
 */
object TbHistory {

    const val MONTHS = "Months"
    const val YEARS = "Years"
    val UNITS = listOf(MONTHS, YEARS)

    /** Allowed treatment completion duration, for Months and Years alike. */
    const val MIN_DURATION = 1
    const val MAX_DURATION = 99

    /** Value the status banner shows instead of Asymptomatic / Symptomatic; never saved. */
    const val TB_CARE_STATUS = "TB_CARE"

    /** TB Care alert: shown when any one of the three answers is Yes. */
    fun isTbCare(historyOfTb: Boolean?, takingAntiTbDrugs: Boolean?, familySufferingFromTb: Boolean?): Boolean =
        historyOfTb == true || takingAntiTbDrugs == true || familySufferingFromTb == true

    /** The duration to save: null when History of TB is not Yes or the number is out of range. */
    fun durationToSave(historyOfTb: Boolean?, duration: String?): Int? =
        if (historyOfTb == true) duration?.trim()?.toIntOrNull()?.takeIf { it in MIN_DURATION..MAX_DURATION }
        else null

    /** The unit to save, from the selected option's position: null when History of TB is not Yes. */
    fun unitToSave(historyOfTb: Boolean?, selectedIndex: Int): String? =
        if (historyOfTb == true) UNITS.getOrNull(selectedIndex) else null

    /** Position of a saved or pulled unit in [UNITS] ("month", "Years" ...), or -1 if unknown. */
    fun unitIndex(unit: String?): Int {
        val value = unit?.trim()?.lowercase() ?: return -1
        return when {
            value.startsWith("month") -> UNITS.indexOf(MONTHS)
            value.startsWith("year") -> UNITS.indexOf(YEARS)
            else -> -1
        }
    }

    /**
     * The value to keep when a screening is pulled; same rule as otherSymptomsDetails. A server
     * that sends the field decides it. One that does not (older server) keeps the value on the
     * device, unless it says History of TB = No, which means there is no duration.
     */
    fun <T> fromServer(hasField: Boolean, serverValue: T?, serverHistoryOfTb: Boolean?, existing: T?): T? = when {
        hasField -> serverValue
        serverHistoryOfTb == false -> null
        else -> existing
    }
}
