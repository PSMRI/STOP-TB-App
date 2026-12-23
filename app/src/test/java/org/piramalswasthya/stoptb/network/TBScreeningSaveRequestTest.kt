package org.piramalswasthya.stoptb.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.model.TBScreeningCache

class TBScreeningSaveRequestTest {

    // Same Moshi setup as AppModule.provideMoshiInstance.
    private val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        .adapter(TBScreeningSaveRequest::class.java)

    private fun requestFor(cache: TBScreeningCache) =
        TBScreeningSaveRequest.from(cache, beneficiaryRegID = 9064978, providerServiceMapID = 1738, createdBy = "nurse1")

    @Test
    fun `re-send carries the stored visitCode as a whole number`() {
        val json = adapter.toJson(requestFor(TBScreeningCache(benId = 1, visitCode = 10000100001234)))

        assertTrue(json, json.contains("\"visitCode\":10000100001234"))
        assertTrue(json, json.contains("\"fromTBMJA\":true"))
    }

    @Test
    fun `first save sends fromTBMJA without a visitCode`() {
        val json = adapter.toJson(requestFor(TBScreeningCache(benId = 1)))

        assertTrue(json, json.contains("\"fromTBMJA\":true"))
        assertFalse(json, json.contains("visitCode"))
    }

    @Test
    fun `sends the selected EPTB symptoms as a list`() {
        val json = adapter.toJson(requestFor(TBScreeningCache(benId = 1, otherSymptoms = true,
            eptbSymptoms = listOf("Swelling in the neck", "Other"), otherSymptomsDetails = "Skin lesion")))

        assertTrue(json, json.contains("\"eptbSymptoms\":[\"Swelling in the neck\",\"Other\"]"))
        // "Other EPTB Symptoms" text goes in the existing field.
        assertTrue(json, json.contains("\"otherSymptomsDetails\":\"Skin lesion\""))
    }

    @Test
    fun `leaves EPTB symptoms out when none are selected`() {
        assertFalse(adapter.toJson(requestFor(TBScreeningCache(benId = 1))).contains("eptbSymptoms"))
        assertFalse(adapter.toJson(requestFor(TBScreeningCache(benId = 1, eptbSymptoms = emptyList())))
            .contains("eptbSymptoms"))
    }

    @Test
    fun `sends the treatment completion duration when history of TB is yes`() {
        val json = adapter.toJson(requestFor(TBScreeningCache(benId = 1, historyOfTb = true,
            tbTreatmentCompletionDuration = 6, tbTreatmentCompletionDurationUnit = "Months")))

        assertTrue(json, json.contains("\"tbTreatmentCompletionDuration\":6"))
        assertTrue(json, json.contains("\"tbTreatmentCompletionDurationUnit\":\"Months\""))
    }

    @Test
    fun `leaves the treatment completion duration out when history of TB is not yes`() {
        val withNo = adapter.toJson(requestFor(TBScreeningCache(benId = 1, historyOfTb = false,
            tbTreatmentCompletionDuration = 6, tbTreatmentCompletionDurationUnit = "Months")))
        val unanswered = adapter.toJson(requestFor(TBScreeningCache(benId = 1)))

        listOf(withNo, unanswered).forEach { json ->
            assertFalse(json, json.contains("tbTreatmentCompletionDuration"))
        }
    }

    @Test
    fun `re-send keeps the original visit date`() {
        val firstVisit = 1789324200000L
        val request = requestFor(TBScreeningCache(benId = 1, visitDate = firstVisit, visitCode = 10000100001234))

        assertEquals(firstVisit, request.visitDate)
        assertEquals(10000100001234L, request.visitCode)
    }
}
