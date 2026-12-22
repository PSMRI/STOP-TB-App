package org.piramalswasthya.stoptb.configuration

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EptbSymptomsTest {

    @Test
    fun `has the nine options from the ticket in order`() {
        assertThat(EptbSymptoms.VALUES).containsExactly(
            "Swelling in the neck",
            "Joint pain",
            "Backache",
            "Headache",
            "Confusion",
            "Blood in urine",
            "Abdominal pain",
            "Constipation",
            "Other"
        ).inOrder()
    }

    // --- screening saved before STOP-925 ---

    @Test
    fun `others yes with no eptb symptoms is a pre-STOP-925 screening`() {
        assertThat(EptbSymptoms.isPreEptbScreening(true, null)).isTrue()
        assertThat(EptbSymptoms.isPreEptbScreening(true, emptyList())).isTrue()
    }

    @Test
    fun `others yes with eptb symptoms is not a pre-STOP-925 screening`() {
        assertThat(EptbSymptoms.isPreEptbScreening(true, listOf("Backache"))).isFalse()
    }

    @Test
    fun `others no or unanswered is not a pre-STOP-925 screening`() {
        assertThat(EptbSymptoms.isPreEptbScreening(false, null)).isFalse()
        assertThat(EptbSymptoms.isPreEptbScreening(null, null)).isFalse()
    }

    // --- form selection <-> saved values ---

    @Test
    fun `several selected options are all saved in option order`() {
        assertThat(EptbSymptoms.fromSelection("5|0"))
            .containsExactly("Swelling in the neck", "Blood in urine").inOrder()
    }

    @Test
    fun `all nine options can be selected`() {
        assertThat(EptbSymptoms.fromSelection("0|1|2|3|4|5|6|7|8")).isEqualTo(EptbSymptoms.VALUES)
    }

    @Test
    fun `no selection saves null`() {
        assertThat(EptbSymptoms.fromSelection(null)).isNull()
        assertThat(EptbSymptoms.fromSelection("")).isNull()
    }

    @Test
    fun `unknown indexes are ignored`() {
        assertThat(EptbSymptoms.fromSelection("1|9|x")).containsExactly("Joint pain")
        assertThat(EptbSymptoms.fromSelection("9")).isNull()
    }

    @Test
    fun `saved values reopen as the same selection`() {
        val saved = listOf("Blood in urine", "Swelling in the neck")
        assertThat(EptbSymptoms.toSelection(saved)).isEqualTo("0|5")
        assertThat(EptbSymptoms.fromSelection(EptbSymptoms.toSelection(saved)))
            .containsExactly("Swelling in the neck", "Blood in urine").inOrder()
    }

    @Test
    fun `saved values match regardless of case and spaces`() {
        assertThat(EptbSymptoms.toSelection(listOf(" headACHE "))).isEqualTo("3")
    }

    @Test
    fun `unknown or missing saved values give no selection`() {
        assertThat(EptbSymptoms.toSelection(listOf("Chest pain"))).isNull()
        assertThat(EptbSymptoms.toSelection(emptyList())).isNull()
        assertThat(EptbSymptoms.toSelection(null)).isNull()
    }

    // --- "Other" shows "Other EPTB Symptoms" ---

    @Test
    fun `Other in the selection is detected`() {
        assertThat(EptbSymptoms.hasOther("8")).isTrue()
        assertThat(EptbSymptoms.hasOther("0|8")).isTrue()
    }

    @Test
    fun `no Other in the selection`() {
        assertThat(EptbSymptoms.hasOther("0|5")).isFalse()
        assertThat(EptbSymptoms.hasOther(null)).isFalse()
        assertThat(EptbSymptoms.hasOther("")).isFalse()
    }

    // --- General OPD pre-selection ---

    @Test
    fun `OPD gets the screening's EPTB symptoms when Others = Yes`() {
        assertThat(EptbSymptoms.opdChiefComplaints(true, listOf("Blood in urine", "Headache")))
            .containsExactly("Blood in urine", "Headache").inOrder()
    }

    @Test
    fun `Other becomes the Others chief complaint`() {
        assertThat(EptbSymptoms.opdChiefComplaints(true, listOf("Backache", "Other")))
            .containsExactly("Backache", "Others").inOrder()
    }

    @Test
    fun `OPD gets nothing when Others is not Yes`() {
        assertThat(EptbSymptoms.opdChiefComplaints(false, listOf("Blood in urine"))).isNull()
        assertThat(EptbSymptoms.opdChiefComplaints(null, listOf("Blood in urine"))).isNull()
    }

    @Test
    fun `OPD gets nothing when no EPTB symptom was chosen`() {
        assertThat(EptbSymptoms.opdChiefComplaints(true, null)).isNull()
        assertThat(EptbSymptoms.opdChiefComplaints(true, emptyList())).isNull()
    }

    @Test
    fun `OPD gets the exact chief complaint names, without unknown or repeated values`() {
        assertThat(EptbSymptoms.opdChiefComplaints(true, listOf(" blood IN urine", "Chest pain", "Blood in urine")))
            .containsExactly("Blood in urine")
    }

    // --- pull ---

    private val existing = listOf("Blood in urine")

    @Test
    fun `server value replaces the one on the device`() {
        assertThat(EptbSymptoms.fromServer(true, listOf("Headache"), true, existing))
            .containsExactly("Headache")
    }

    @Test
    fun `server sending null or empty clears it`() {
        assertThat(EptbSymptoms.fromServer(true, null, true, existing)).isNull()
        assertThat(EptbSymptoms.fromServer(true, emptyList(), true, existing)).isNull()
    }

    @Test
    fun `server without the field keeps the value on the device`() {
        assertThat(EptbSymptoms.fromServer(false, null, true, existing)).isEqualTo(existing)
        assertThat(EptbSymptoms.fromServer(false, null, null, existing)).isEqualTo(existing)
    }

    @Test
    fun `server without the field but Others = No clears it`() {
        assertThat(EptbSymptoms.fromServer(false, null, false, existing)).isNull()
    }
}
