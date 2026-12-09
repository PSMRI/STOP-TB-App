package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.CampDeviceConfigResponse
import org.piramalswasthya.stoptb.network.CampDeviceModesDto
import retrofit2.Response
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The camp hub's X-ray / TrueNat device setup (GET/PUT flw-api/diagnostic/camp/config) and the
 * states that run Government machines (GET flw-api/diagnostic/camp/governmentStates). The last
 * setup is cached in prefs so the village screen can show it while the hub is unreachable.
 */
@Singleton
class CampDeviceConfigRepo @Inject constructor(
    private val preferenceDao: PreferenceDao,
    private val amritApiService: AmritApiService,
    moshi: Moshi,
) {
    private val modesAdapter = moshi.adapter(CampDeviceModesDto::class.java)
    private val responseAdapter = moshi.adapter(CampDeviceConfigResponse::class.java)

    /** Last setup seen from the current hub, with when it was seen; null if none. */
    fun cachedConfig(): Pair<CampDeviceModes, Long>? {
        if (preferenceDao.getCampDeviceConfigHub() != preferenceDao.getCampHubUrl()) return null
        val json = preferenceDao.getCampDeviceConfigJson() ?: return null
        val modes = runCatching { CampDeviceModes.fromDto(modesAdapter.fromJson(json)) }.getOrNull() ?: return null
        return modes to preferenceDao.getCampDeviceConfigSeenAt()
    }

    suspend fun loadConfig(): CampConfigResult = callHub { amritApiService.getCampDeviceConfig() }

    /** Sends only the devices that differ from [current]. */
    suspend fun saveConfig(current: CampDeviceModes, selected: CampDeviceModes): CampConfigResult =
        callHub { amritApiService.updateCampDeviceConfig(current.updateRequestFor(selected)) }

    /** null when the hub can't be asked; the screen then shows no state default. */
    suspend fun loadGovernmentStates(): GovernmentStates? = withContext(Dispatchers.IO) {
        try {
            val response = withTimeoutOrNull(HUB_TIMEOUT_MS) { amritApiService.getCampGovernmentStates() }
            response?.takeIf { it.isSuccessful }?.body()?.takeIf { it.success != false }
                ?.let { GovernmentStates.fromDto(it.states()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Government states call failed")
            null
        }
    }

    fun isConfirmedToday(userId: Int, nowMs: Long = System.currentTimeMillis()): Boolean =
        preferenceDao.campSetupConfirmed == confirmationKey(userId, nowMs)

    fun markConfirmedToday(userId: Int, nowMs: Long = System.currentTimeMillis()) {
        preferenceDao.campSetupConfirmed = confirmationKey(userId, nowMs)
    }

    private suspend fun callHub(call: suspend () -> Response<CampDeviceConfigResponse>): CampConfigResult =
        withContext(Dispatchers.IO) {
            try {
                val response = withTimeoutOrNull(HUB_TIMEOUT_MS) { call() }
                    ?: return@withContext CampConfigResult.Unavailable(null)
                val result = mapResponse(response.code(), response.body(), response.errorBody()?.string())
                (result as? CampConfigResult.Loaded)?.let { cache(it.modes) }
                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Camp device config call failed")
                CampConfigResult.Unavailable(e.message)
            }
        }

    private fun cache(modes: CampDeviceModes) {
        preferenceDao.saveCampDeviceConfig(
            modesAdapter.toJson(modes.toDto()), System.currentTimeMillis(), preferenceDao.getCampHubUrl()
        )
    }

    /** Maps one hub answer. [errorJson] is the body of a non-2xx answer. */
    fun mapResponse(code: Int, body: CampDeviceConfigResponse?, errorJson: String?): CampConfigResult = when {
        code in 200..299 -> body?.takeIf { it.success != false }?.let { CampDeviceModes.fromDto(it.modes()) }
            ?.let { CampConfigResult.Loaded(it) }
            ?: CampConfigResult.Unavailable(body?.errorText())
        code == 400 -> CampConfigResult.Rejected(parseError(errorJson)?.errorText())
        code == 409 -> CampConfigResult.NotConfigured
        else -> CampConfigResult.Unavailable(parseError(errorJson)?.errorText() ?: "HTTP $code")
    }

    private fun parseError(json: String?): CampDeviceConfigResponse? =
        json?.takeIf { it.isNotBlank() }?.let { runCatching { responseAdapter.fromJson(it) }.getOrNull() }

    companion object {
        private const val HUB_TIMEOUT_MS = 10_000L

        fun confirmationKey(userId: Int, nowMs: Long): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs)) + "|" + userId
    }
}
