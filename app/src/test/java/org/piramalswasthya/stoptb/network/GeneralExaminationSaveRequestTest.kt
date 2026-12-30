package org.piramalswasthya.stoptb.network

import com.squareup.moshi.Moshi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.model.VitalCache

class GeneralExaminationSaveRequestTest {

    private val place = LocationEntity(1, "Place")
    private val user = User(
        userId = 1, name = "Nurse", userName = "nurse", password = "", role = "Nurse", serviceMapId = 5,
        state = place, district = place, block = place, villages = listOf(place)
    )

    private fun json(vital: VitalCache): String =
        GeneralExaminationSaveRequestJsonAdapter(Moshi.Builder().build())
            .toJson(GeneralExaminationSaveRequest.from(vital, user))

    @Test
    fun sendsSpo2AndHaemoglobin() {
        val json = json(VitalCache(benId = 1L, benRegId = 2L, spo2 = 93, haemoglobin = 9.5))
        assertTrue(json, json.contains("\"spo2\":93"))
        assertTrue(json, json.contains("\"haemoglobin\":9.5"))
    }

    @Test
    fun leavesOutValuesThatWereNotEntered() {
        val json = json(VitalCache(benId = 1L, benRegId = 2L))
        assertFalse(json, json.contains("spo2"))
        assertFalse(json, json.contains("haemoglobin"))
    }
}
