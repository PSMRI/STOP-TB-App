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
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.CampDeviceConfigDto
import org.piramalswasthya.stoptb.network.CampDeviceConfigResponse
import org.piramalswasthya.stoptb.network.CampDeviceModesDto
import retrofit2.Response

/** Camp device config: mapping of fake hub answers (shapes from the backend contract) and the daily gate. */
class CampDeviceConfigRepoTest {

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val pref = mock(PreferenceDao::class.java)
    private val api = mock(AmritApiService::class.java)
    private val repo = CampDeviceConfigRepo(pref, api, mock(TBDao::class.java), moshi)

    private val getJson = """
        {"success": true, "message": "OK", "data": {
          "xrayMode": "MANUAL", "truenatMode": "MANUAL", "source": "CAMP", "version": 3,
          "updatedBy": "ravi.registrar", "updatedDate": 1796710500000, "stateName": "Karnataka",
          "stateDefault": {"xrayMode": "INTEGRATED", "truenatMode": "MANUAL"}, "configDate": "2026-12-08"}}
    """.trimIndent()

    private fun parse(json: String) = moshi.adapter(CampDeviceConfigResponse::class.java).fromJson(json)

    @Test
    fun `contract GET answer maps to config`() {
        val result = repo.mapResponse(200, parse(getJson), null) as CampConfigResult.Loaded
        val config = result.config
        assertEquals(CampDeviceModes(xrayIntegrated = false, truenatIntegrated = false), config.modes)
        assertEquals(CampConfigSource.CAMP, config.source)
        assertEquals(3, config.version)
        assertEquals("ravi.registrar", config.updatedBy)
        assertEquals(1796710500000L, config.updatedAtMs)
        assertEquals("Karnataka", config.stateName)
        assertEquals(CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false), config.stateDefault)
    }

    @Test
    fun `state default is optional until the hub sends it`() {
        val json = """{"success": true, "data": {"xrayMode": "INTEGRATED", "truenatMode": "MANUAL",
            "source": "ENV", "version": 0, "updatedBy": null, "updatedDate": null, "stateName": null,
            "stateDefault": null, "configDate": "2026-12-08"}}"""
        val config = (repo.mapResponse(200, parse(json), null) as CampConfigResult.Loaded).config
        assertEquals(CampConfigSource.ENV, config.source)
        assertNull(config.stateDefault)
        assertNull(config.updatedBy)
    }

    @Test
    fun `unknown mode is not shown as a setting`() {
        val body = CampDeviceConfigResponse(true, null, CampDeviceConfigDto(xrayMode = "EMRLITE", truenatMode = "MANUAL", source = "STATE"))
        assertTrue(repo.mapResponse(200, body, null) is CampConfigResult.Unavailable)
    }

    @Test
    fun `half a state default is dropped and unknown source reads as hub default`() {
        val config = CampDeviceConfig.fromDto(
            CampDeviceConfigDto(xrayMode = "integrated", truenatMode = " manual ", source = "SOMETHING",
                stateDefault = CampDeviceModesDto(xrayMode = "INTEGRATED", truenatMode = null))
        )!!
        assertEquals(CampDeviceModes(true, false), config.modes)
        assertEquals(CampConfigSource.ENV, config.source)
        assertNull(config.stateDefault)
    }

    @Test
    fun `success false in a 200 is not a config`() {
        assertTrue(repo.mapResponse(200, CampDeviceConfigResponse(false, "nope", null), null) is CampConfigResult.Unavailable)
    }

    @Test
    fun `409 carries the current config`() {
        val conflict = repo.mapResponse(409, null, getJson) as CampConfigResult.Conflict
        assertEquals(3, conflict.current?.version)
        assertNull((repo.mapResponse(409, null, "not json") as CampConfigResult.Conflict).current)
    }

    @Test
    fun `403 503 and other errors`() {
        assertEquals(CampConfigResult.NotAllowed, repo.mapResponse(403, null, null))
        assertEquals(CampConfigResult.NotConfigured, repo.mapResponse(503, null, """{"success":false,"message":"Camp not configured"}"""))
        assertEquals("Bad mode", (repo.mapResponse(400, null, """{"success":false,"message":"Bad mode"}""") as CampConfigResult.Unavailable).reason)
        assertEquals("HTTP 500", (repo.mapResponse(500, null, null) as CampConfigResult.Unavailable).reason)
    }

    @Test
    fun `PUT sends the read version only for a camp value`() {
        val camp = CampDeviceConfig.fromDto(parse(getJson)!!.data)!!
        val request = camp.toUpdateRequest(CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false))
        assertEquals("INTEGRATED", request.xrayMode)
        assertEquals("MANUAL", request.truenatMode)
        assertEquals(3, request.version)
        assertEquals(0, camp.copy(source = CampConfigSource.STATE, version = 7).toUpdateRequest(camp.modes).version)
    }

    @Test
    fun `409 from the hub on save is returned as a conflict`() = runBlocking {
        `when`(pref.getCampHubUrl()).thenReturn("http://10.0.0.2:8080/")
        val camp = CampDeviceConfig.fromDto(parse(getJson)!!.data)!!
        val request = camp.toUpdateRequest(CampDeviceModes(true, true))
        `when`(api.updateCampDeviceConfig(request))
            .thenReturn(Response.error(409, getJson.toResponseBody("application/json".toMediaType())))
        val result = repo.saveConfig(camp, CampDeviceModes(true, true))
        assertTrue(result is CampConfigResult.Conflict)
        assertEquals(camp, (result as CampConfigResult.Conflict).current)
    }

    @Test
    fun `network failure reads as unavailable`() = runBlocking {
        `when`(api.getCampDeviceConfig()).thenThrow(RuntimeException("timeout"))
        assertTrue(repo.loadConfig() is CampConfigResult.Unavailable)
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
