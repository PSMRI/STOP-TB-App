package org.piramalswasthya.stoptb.model

import com.google.gson.Gson
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserVillageAssignmentsTest {

    private val adapter = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        .adapter(UserNetworkResponse::class.java)

    // TU and facility lists shaped like getUserDetail: comma-separated ids and names in the same order.
    private fun parse(villageDetailsJson: String?): UserDetailsInResponse {
        val villageDetailsField = villageDetailsJson?.let { json -> ""","villageDetails":$json""" }.orEmpty()
        val responseJson = """
            {"success":true,"message":null,"data":{"userId":2516,"name":"Test User","userName":"testuser",
            "stateId":8,"stateName":"Chattisgarh","serviceProviderId":13,"roleId":139,"roleName":"Counsellor",
            "providerServiceMapId":1728,"blockId":377,"blockName":"Balod",
            "villageId":"57151,59615,44223","villageName":"Borid (57151),Bullu Tola (59615),Bhalu Konha (44223)",
            "tuId":"377,380","tuName":"Balod,Gunderdehi",
            "healthFacilityId":"10352,132900,52030,132600,132601,132700",
            "healthFacilityName":"UMEED HEALTHCARE,Payal Medical Store,AAM PHC Sirsida,Laxmi Medical Stores,Laxmi Medical stores,SAGAR HOSPITAL"
            $villageDetailsField}}
        """.trimIndent()
        return adapter.fromJson(responseJson)!!.data
    }

    @Test
    fun responseWithoutVillageDetailsHasNoAssignments() {
        val user = parse(villageDetailsJson = null).toUser("password")
        assertTrue(user.villageAssignments.orEmpty().isEmpty())
    }

    @Test
    fun matchesEachVillageToItsOwnTuAndFacilityIds() {
        val user = parse(
            """[{"villageId":57151,"tuName":"Balod","facilityName":"Payal Medical Store"},
                {"villageId":44223,"tuName":"Gunderdehi","facilityName":"AAM PHC Sirsida"}]"""
        ).toUser("password")
        assertEquals(
            mapOf(
                57151 to VillageAssignment(tuId = 377, healthFacilityId = 132900),
                44223 to VillageAssignment(tuId = 380, healthFacilityId = 52030)
            ),
            user.villageAssignments
        )
    }

    @Test
    fun matchesNamesIgnoringCaseAndSpacesWhenThereIsNoExactMatch() {
        val user = parse("""[{"villageId":59615,"tuName":" balod ","facilityName":"sagar hospital"}]""")
            .toUser("password")
        assertEquals(VillageAssignment(tuId = 377, healthFacilityId = 132700), user.villageAssignments?.get(59615))
    }

    @Test
    fun exactNameWinsOverOneThatDiffersOnlyInCase() {
        val user = parse("""[{"villageId":59615,"tuName":"Balod","facilityName":"Laxmi Medical stores"}]""")
            .toUser("password")
        assertEquals(132601, user.villageAssignments?.get(59615)?.healthFacilityId)
    }

    @Test
    fun ambiguousOrUnknownNameIsLeftOutAndTheOtherPartIsKept() {
        val user = parse(
            """[{"villageId":57151,"tuName":"Balod","facilityName":"LAXMI MEDICAL STORES"},
                {"villageId":59615,"tuName":"Unknown TU","facilityName":"Payal Medical Store"},
                {"villageId":44223,"tuName":"Unknown TU","facilityName":"Unknown Facility"}]"""
        ).toUser("password")
        assertEquals(
            mapOf(
                57151 to VillageAssignment(tuId = 377, healthFacilityId = null),
                59615 to VillageAssignment(tuId = null, healthFacilityId = 132900)
            ),
            user.villageAssignments
        )
    }

    @Test
    fun assignmentsSurviveTheSavedUserJson() {
        // The logged-in User is kept in SharedPreferences as Gson JSON, where map keys become strings.
        val user = parse("""[{"villageId":57151,"tuName":"Balod","facilityName":"Payal Medical Store"}]""")
            .toUser("password")
        val restored = Gson().fromJson(Gson().toJson(user), User::class.java)
        assertEquals(VillageAssignment(tuId = 377, healthFacilityId = 132900), restored.villageAssignments?.get(57151))
    }

    @Test
    fun userSavedBeforeThisFieldReadsAsNoAssignments() {
        val user = parse(villageDetailsJson = null).toUser("password")
        val oldJson = Gson().toJsonTree(user).asJsonObject.apply { remove("villageAssignments") }.toString()
        assertNull(Gson().fromJson(oldJson, User::class.java).villageAssignments)
    }
}
