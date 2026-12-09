package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.CampDeviceConfigResponse
import org.piramalswasthya.stoptb.network.CampDeviceConfigUpdateRequest
import org.piramalswasthya.stoptb.network.CampDeviceModesDto
import org.piramalswasthya.stoptb.network.CampGovernmentStatesResponse
import retrofit2.Response

/** Camp device config: mapping of fake hub answers (shapes from the backend contract) and the daily gate. */
class CampDeviceConfigRepoTest {

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val pref = mock(PreferenceDao::class.java)
    private val api = mock(AmritApiService::class.java)
    private val repo = CampDeviceConfigRepo(pref, api, moshi)

    private fun parse(json: String) = moshi.adapter(CampDeviceConfigResponse::class.java).fromJson(json)

    private val manualXrayIntegratedTrueNat = CampDeviceModes(xrayIntegrated = false, truenatIntegrated = true)

    @Test
    fun `contract GET answer maps to modes`() {
        val json = """{"success": true, "message": "Camp setup fetched successfully",
            "data": { "xray": "MANUAL", "truenat": "INTEGRATED" }}"""
        assertEquals(CampConfigResult.Loaded(manualXrayIntegratedTrueNat), repo.mapResponse(200, parse(json), null))
    }

    @Test
    fun `unwrapped answer is read too`() {
        val result = repo.mapResponse(200, parse("""{"xray": "MANUAL", "truenat": "INTEGRATED"}"""), null)
        assertEquals(CampConfigResult.Loaded(manualXrayIntegratedTrueNat), result)
    }

    @Test
    fun `wrapped answer and any case are read too`() {
        val json = """{"success": true, "message": "OK", "data": {"xray": "manual", "truenat": " Integrated "}}"""
        assertEquals(CampConfigResult.Loaded(manualXrayIntegratedTrueNat), repo.mapResponse(200, parse(json), null))
    }

    @Test
    fun `unknown or missing mode is not shown as a setting`() {
        assertTrue(repo.mapResponse(200, parse("""{"xray": "EMRLITE", "truenat": "MANUAL"}"""), null) is CampConfigResult.Unavailable)
        assertTrue(repo.mapResponse(200, parse("""{"xray": "MANUAL"}"""), null) is CampConfigResult.Unavailable)
        assertTrue(repo.mapResponse(200, null, null) is CampConfigResult.Unavailable)
    }

    @Test
    fun `success false in a 200 is not a config`() {
        assertTrue(repo.mapResponse(200, parse("""{"success": false, "message": "nope"}"""), null) is CampConfigResult.Unavailable)
    }

    @Test
    fun `400 is a refusal, 409 means no camp hub, 500 and others are unavailable`() {
        assertEquals(
            CampConfigResult.Rejected("No vendor configured for xray"),
            repo.mapResponse(400, null, """{"success": false, "message": "No vendor configured for xray"}""")
        )
        assertEquals(CampConfigResult.Rejected(null), repo.mapResponse(400, null, "not json"))
        assertEquals(CampConfigResult.NotConfigured, repo.mapResponse(409, null, null))
        assertEquals(CampConfigResult.Unavailable("Redis unreachable"), repo.mapResponse(500, null, """{"message": "Redis unreachable"}"""))
        assertEquals(CampConfigResult.Unavailable("HTTP 502"), repo.mapResponse(502, null, null))
    }

    // Exact hub answers from the backend contract.

    @Test
    fun `contract PUT 200 maps to the modes now in effect`() {
        val json = """{"success":true,"message":"Camp setup saved successfully","data":{"xray":"MANUAL","truenat":"INTEGRATED"}}"""
        assertEquals(CampConfigResult.Loaded(manualXrayIntegratedTrueNat), repo.mapResponse(200, parse(json), null))
    }

    @Test
    fun `contract 400 with no vendor is the only one that names the machine`() {
        val xray = """{"success":false,"message":"No X-ray vendor is configured on this hub; X-ray can only be MANUAL","data":null}"""
        val truenat = """{"success":false,"message":"No TrueNat vendor is configured on this hub; TrueNat can only be MANUAL","data":null}"""
        for (json in listOf(xray, truenat)) {
            val result = repo.mapResponse(400, null, json) as CampConfigResult.Rejected
            assertTrue(result.noVendor)
        }
    }

    @Test
    fun `contract 400 for app or session faults is a plain save failure`() {
        listOf(
            """{"success":false,"message":"Send xrayMode and/or truenatMode (INTEGRATED or MANUAL)","data":null}""",
            """{"success":false,"message":"xrayMode must be INTEGRATED or MANUAL, got 'FOO'","data":null}""",
            """{"success":false,"message":"Missing required header: 'JwtToken'","data":null}""",
            """{"success":false,"message":"Malformed JSON request body","data":null}""",
        ).forEach { json ->
            val result = repo.mapResponse(400, null, json) as CampConfigResult.Rejected
            assertFalse(json, result.noVendor)
        }
        assertFalse(CampConfigResult.Rejected(null).noVendor)
    }

    @Test
    fun `contract 409 and 500`() {
        assertEquals(
            CampConfigResult.NotConfigured,
            repo.mapResponse(409, null, """{"success":false,"message":"Camp Setup can only be saved on a camp hub (stoptb.van.id is not set)","data":null}""")
        )
        assertEquals(
            CampConfigResult.Unavailable("Unable to connect to Redis"),
            repo.mapResponse(500, null, """{"success":false,"message":"Unable to connect to Redis","data":null}""")
        )
    }

    @Test
    fun `contract government states 200`() = runBlocking {
        val body = moshi.adapter(CampGovernmentStatesResponse::class.java)
            .fromJson("""{"success":true,"message":"Government states fetched successfully","data":{"xray":["Rajasthan","Odisha"],"truenat":["Punjab"]}}""")
        `when`(api.getCampGovernmentStates()).thenReturn(Response.success(body))
        val states = repo.loadGovernmentStates()!!
        assertEquals(CampDeviceModes(xrayIntegrated = false, truenatIntegrated = true), states.defaultFor("Odisha"))
        assertEquals(CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false), states.defaultFor("Punjab"))
    }

    @Test
    fun `PUT sends only the changed device`() {
        val current = CampDeviceModes(xrayIntegrated = true, truenatIntegrated = true)
        assertEquals(
            CampDeviceConfigUpdateRequest(xrayMode = "MANUAL", truenatMode = null),
            current.updateRequestFor(CampDeviceModes(xrayIntegrated = false, truenatIntegrated = true))
        )
        assertEquals(
            CampDeviceConfigUpdateRequest(xrayMode = "MANUAL", truenatMode = "MANUAL"),
            current.updateRequestFor(CampDeviceModes(xrayIntegrated = false, truenatIntegrated = false))
        )
    }

    @Test
    fun `PUT body leaves the unchanged device out of the JSON`() {
        val json = moshi.adapter(CampDeviceConfigUpdateRequest::class.java)
            .toJson(CampDeviceConfigUpdateRequest(truenatMode = "INTEGRATED"))
        assertEquals("""{"truenatMode":"INTEGRATED"}""", json)
    }

    @Test
    fun `saved answer is returned and cached`() = runBlocking {
        `when`(pref.getCampHubUrl()).thenReturn("http://10.0.0.2:8080/")
        val current = CampDeviceModes(xrayIntegrated = true, truenatIntegrated = true)
        `when`(api.updateCampDeviceConfig(CampDeviceConfigUpdateRequest(xrayMode = "MANUAL")))
            .thenReturn(Response.success(parse("""{"success": true, "message": "Camp setup saved", "data": {"xray": "MANUAL", "truenat": "INTEGRATED"}}""")))
        val result = repo.saveConfig(current, manualXrayIntegratedTrueNat)
        assertEquals(CampConfigResult.Loaded(manualXrayIntegratedTrueNat), result)
    }

    @Test
    fun `400 from the hub on save is a refusal`() = runBlocking {
        val current = CampDeviceModes(xrayIntegrated = false, truenatIntegrated = false)
        `when`(api.updateCampDeviceConfig(CampDeviceConfigUpdateRequest(xrayMode = "INTEGRATED")))
            .thenReturn(Response.error(400, """{"message":"No vendor"}""".toResponseBody("application/json".toMediaType())))
        val result = repo.saveConfig(current, CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false))
        assertEquals(CampConfigResult.Rejected("No vendor"), result)
    }

    @Test
    fun `network failure reads as unavailable`() = runBlocking {
        `when`(api.getCampDeviceConfig()).thenThrow(RuntimeException("timeout"))
        assertTrue(repo.loadConfig() is CampConfigResult.Unavailable)
    }

    @Test
    fun `government states give the state default, case and spaces ignored`() = runBlocking {
        val body = moshi.adapter(CampGovernmentStatesResponse::class.java)
            .fromJson("""{"success": true, "message": "Government states fetched successfully",
                "data": {"xray": ["Rajasthan", "Odisha"], "truenat": ["Punjab"]}}""")
        `when`(api.getCampGovernmentStates()).thenReturn(Response.success(body))
        val states = repo.loadGovernmentStates()!!
        assertEquals(CampDeviceModes(xrayIntegrated = false, truenatIntegrated = true), states.defaultFor(" rajasthan "))
        assertEquals(CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false), states.defaultFor("PUNJAB"))
        assertEquals(CampDeviceModes(xrayIntegrated = true, truenatIntegrated = true), states.defaultFor("Assam"))
        assertNull(states.defaultFor(null))
        assertNull(states.defaultFor("  "))
    }

    @Test
    fun `unwrapped government states are read too`() = runBlocking {
        val body = moshi.adapter(CampGovernmentStatesResponse::class.java)
            .fromJson("""{"xray": ["Odisha"], "truenat": []}""")
        `when`(api.getCampGovernmentStates()).thenReturn(Response.success(body))
        assertEquals(CampDeviceModes(xrayIntegrated = false, truenatIntegrated = true), repo.loadGovernmentStates()!!.defaultFor("Odisha"))
    }

    @Test
    fun `success false gives no default`() = runBlocking {
        val body = moshi.adapter(CampGovernmentStatesResponse::class.java)
            .fromJson("""{"success": false, "message": "error", "data": {"xray": ["Odisha"], "truenat": []}}""")
        `when`(api.getCampGovernmentStates()).thenReturn(Response.success(body))
        assertNull(repo.loadGovernmentStates())
    }

    @Test
    fun `failed government states call gives no default`() = runBlocking {
        `when`(api.getCampGovernmentStates()).thenThrow(RuntimeException("timeout"))
        assertNull(repo.loadGovernmentStates())
    }

    @Test
    fun `government states error answer gives no default`() = runBlocking {
        `when`(api.getCampGovernmentStates())
            .thenReturn(Response.error(500, "".toResponseBody("application/json".toMediaType())))
        assertNull(repo.loadGovernmentStates())
    }

    @Test
    fun `cache written by an older build is still read`() {
        `when`(pref.getCampHubUrl()).thenReturn("http://10.0.0.2:8080/")
        `when`(pref.getCampDeviceConfigHub()).thenReturn("http://10.0.0.2:8080/")
        `when`(pref.getCampDeviceConfigJson()).thenReturn("""{"xrayMode":"MANUAL","truenatMode":"INTEGRATED","source":"CAMP","version":3}""")
        `when`(pref.getCampDeviceConfigSeenAt()).thenReturn(5L)
        assertEquals(manualXrayIntegratedTrueNat to 5L, repo.cachedConfig())
    }

    @Test
    fun `cache round trip`() {
        val json = moshi.adapter(CampDeviceModesDto::class.java).toJson(manualXrayIntegratedTrueNat.toDto())
        assertEquals(manualXrayIntegratedTrueNat, CampDeviceModes.fromDto(moshi.adapter(CampDeviceModesDto::class.java).fromJson(json)))
    }

    @Test
    fun `confirmation is per day and per user`() {
        val day1 = 1796710500000L // 2026-12-08 UTC
        val key = CampDeviceConfigRepo.confirmationKey(42, day1)
        `when`(pref.campSetupConfirmed).thenReturn(key)
        assertTrue(repo.isConfirmedToday(42, day1))
        assertFalse(repo.isConfirmedToday(43, day1))
        assertFalse(repo.isConfirmedToday(42, day1 + 24 * 60 * 60 * 1000L))
    }

    @Test
    fun `nothing confirmed yet`() {
        `when`(pref.campSetupConfirmed).thenReturn(null)
        assertFalse(repo.isConfirmedToday(42))
    }

    @Test
    fun `cache from another hub is ignored`() {
        `when`(pref.getCampDeviceConfigHub()).thenReturn("http://10.0.0.2:8080/")
        `when`(pref.getCampHubUrl()).thenReturn("http://10.0.0.9:8080/")
        assertNull(repo.cachedConfig())
    }
}
