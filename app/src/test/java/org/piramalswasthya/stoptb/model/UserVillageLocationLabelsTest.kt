package org.piramalswasthya.stoptb.model

import com.google.gson.Gson
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserVillageLocationLabelsTest {

    private val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        .adapter(UserNetworkResponse::class.java)

    private fun parse(villageDetailsJson: String?): UserDetailsInResponse {
        val villageDetailsField = villageDetailsJson?.let { json -> ""","villageDetails":$json""" }.orEmpty()
        val responseJson = """
            {"success":true,"message":null,"data":{"userId":2516,"name":"Test User","userName":"testuser",
            "stateId":8,"stateName":"Chattisgarh","serviceProviderId":13,"roleId":139,"roleName":"Counsellor",
            "providerServiceMapId":1728,"blockId":377,"blockName":"Balod",
            "villageId":"57151,59615","villageName":"Borid (57151),Bullu Tola (59615)"$villageDetailsField}}
        """.trimIndent()
        return adapter.fromJson(responseJson)!!.data
    }

    @Test
    fun responseWithoutVillageDetailsHasNoLabels() {
        val user = parse(villageDetailsJson = null).toUser("password")
        assertTrue(user.villageLocationLabels.orEmpty().isEmpty())
    }

    @Test
    fun joinsTuAndFacilityPerVillage() {
        val user = parse(
            """[{"villageId":57151,"villageName":"Borid","tuName":"Balod","facilityName":"Payal Medical Store"},
                {"villageId":"59615","villageName":"Bullu Tola","tuName":" Balod ","facilityName":"AAM SC BARHI"}]"""
        ).toUser("password")
        assertEquals(
            mapOf(57151 to "Balod / Payal Medical Store", 59615 to "Balod / AAM SC BARHI"),
            user.villageLocationLabels
        )
    }

    @Test
    fun keepsTheNameThatIsPresentAndDropsVillagesWithNeither() {
        val labels = parse(
            """[{"villageId":57151,"tuName":"Balod","facilityName":null},
                {"villageId":59615,"tuName":"","facilityName":"AAM SC BARHI"},
                {"villageId":65947,"tuName":null,"facilityName":"  "},
                {"villageId":null,"tuName":"Balod","facilityName":"AAM SC BARHI"}]"""
        ).villageLocationLabels()
        assertEquals(mapOf(57151 to "Balod", 59615 to "AAM SC BARHI"), labels)
    }

    @Test
    fun labelsSurviveTheSavedUserJson() {
        // The logged-in User is kept in SharedPreferences as Gson JSON, where map keys become strings.
        val user = parse("""[{"villageId":57151,"tuName":"Balod","facilityName":"Payal Medical Store"}]""")
            .toUser("password")
        val restored = Gson().fromJson(Gson().toJson(user), User::class.java)
        assertEquals("Balod / Payal Medical Store", restored.villageLocationLabels?.get(57151))
    }

    @Test
    fun userSavedBeforeThisFieldReadsAsNoLabels() {
        val user = parse(villageDetailsJson = null).toUser("password")
        val oldJson = Gson().toJsonTree(user).asJsonObject.apply { remove("villageLocationLabels") }.toString()
        assertNull(Gson().fromJson(oldJson, User::class.java).villageLocationLabels)
    }
}
