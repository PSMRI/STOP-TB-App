package org.piramalswasthya.stoptb.configuration

/**
 * EPTB symptoms asked in TB Screening when "Others" = Yes (STOP-925). Multi-select, mandatory when
 * shown. Choosing [OTHER] shows the "Other EPTB Symptoms" text box.
 *
 * [VALUES] are what is stored and sent to the server, always in English. The form shows the
 * translated labels from R.array.eptb_symptoms_array, which lists the same options in this order.
 */
object EptbSymptoms {

    /** The option that shows "Other EPTB Symptoms" (stored in otherSymptomsDetails). */
    const val OTHER = "Other"

    val VALUES = listOf(
        "Swelling in the neck",
        "Joint pain",
        "Backache",
        "Headache",
        "Confusion",
        "Blood in urine",
        "Abdominal pain",
        "Constipation",
        OTHER
    )

    /**
     * General OPD chief complaint for each option. "Other" is "Others" there; Headache and Abdominal
     * pain already were chief complaints. All of them must be in BundledChiefComplaints.
     */
    private val OPD_CHIEF_COMPLAINT = mapOf(OTHER to "Others")

    /** True when the form's "0|8" selection includes [OTHER]. */
    fun hasOther(selection: String?): Boolean =
        fromSelection(selection)?.contains(OTHER) == true

    /** Others = Yes with no EPTB symptoms: only possible for a screening saved before STOP-925. */
    fun isPreEptbScreening(otherSymptoms: Boolean?, eptbSymptoms: List<String>?): Boolean =
        otherSymptoms == true && eptbSymptoms.isNullOrEmpty()

    /** Saved values (from the DB or server) to the form's "0|3" selection; unknown values are left out. */
    fun toSelection(saved: List<String>?): String? =
        saved.orEmpty()
            .mapNotNull { value -> VALUES.indexOfFirst { it.equals(value.trim(), ignoreCase = true) }.takeIf { it >= 0 } }
            .distinct().sorted()
            .takeIf { it.isNotEmpty() }
            ?.joinToString("|")

    /** The form's "0|3" selection to the English values saved to the DB (and later sent to the server), in option order. */
    fun fromSelection(selection: String?): List<String>? =
        selection?.split("|")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.distinct()?.sorted()
            ?.mapNotNull { VALUES.getOrNull(it) }
            ?.takeIf { it.isNotEmpty() }

    /**
     * Chief complaints to pre-select on a new General OPD form: the EPTB symptoms chosen in the
     * beneficiary's TB Screening, when Others = Yes, as their chief complaint names (see
     * [OPD_CHIEF_COMPLAINT]). Null when there is nothing to pre-select.
     */
    fun opdChiefComplaints(otherSymptoms: Boolean?, eptbSymptoms: List<String>?): List<String>? {
        if (otherSymptoms != true) return null
        return eptbSymptoms.orEmpty()
            .mapNotNull { value -> VALUES.firstOrNull { it.equals(value.trim(), ignoreCase = true) } }
            .map { OPD_CHIEF_COMPLAINT[it] ?: it }
            .distinct()
            .takeIf { it.isNotEmpty() }
    }

    /**
     * The value to keep when a screening is pulled from the server; same rule as otherSymptomsDetails.
     * A server that sends the field decides it. One that does not (older server) keeps the value on the
     * device, unless it says Others = No, which means no EPTB symptoms.
     */
    fun fromServer(
        hasField: Boolean,
        serverValue: List<String>?,
        serverOtherSymptoms: Boolean?,
        existing: List<String>?
    ): List<String>? = when {
        hasField -> serverValue?.takeIf { it.isNotEmpty() }
        serverOtherSymptoms == false -> null
        else -> existing
    }
}
