package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.PendingDeviceOrderCounts
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.CampDeviceConfigDto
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
 * Today's camp X-ray / TrueNat device setup, read from and saved to the camp hub
 * (GET/PUT flw-api/diagnostic/camp/config). The last answer is cached in prefs so the
 * village screen can show it while the hub is unreachable.
 */
@Singleton
class CampDeviceConfigRepo @Inject constructor(
    private val preferenceDao: PreferenceDao,
    private val amritApiService: AmritApiService,
    private val tbDao: TBDao,
    moshi: Moshi,
) {
    private val dtoAdapter = moshi.adapter(CampDeviceConfigDto::class.java)
    private val responseAdapter = moshi.adapter(CampDeviceConfigResponse::class.java)

    /** Last setup seen from the current hub, with when it was seen; null if none. */
    fun cachedConfig(): Pair<CampDeviceConfig, Long>? {
        if (preferenceDao.getCampDeviceConfigHub() != preferenceDao.getCampHubUrl()) return null
        val json = preferenceDao.getCampDeviceConfigJson() ?: return null
        val config = runCatching { CampDeviceConfig.fromDto(dtoAdapter.fromJson(json)) }.getOrNull() ?: return null
        return config to preferenceDao.getCampDeviceConfigSeenAt()
    }

    suspend fun loadConfig(): CampConfigResult = callHub { amritApiService.getCampDeviceConfig() }

    suspend fun saveConfig(base: CampDeviceConfig, newModes: CampDeviceModes): CampConfigResult =
        callHub { amritApiService.updateCampDeviceConfig(base.toUpdateRequest(newModes)) }

    suspend fun countPendingDeviceOrders(): PendingDeviceOrderCounts =
        withContext(Dispatchers.IO) { tbDao.countPendingDeviceOrders() }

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
                (result as? CampConfigResult.Loaded)?.let { cache(it.config) }
                (result as? CampConfigResult.Conflict)?.current?.let { cache(it) }
                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Camp device config call failed")
                CampConfigResult.Unavailable(e.message)
            }
        }

    private fun cache(config: CampDeviceConfig) {
        val json = dtoAdapter.toJson(config.toDto())
        preferenceDao.saveCampDeviceConfig(json, System.currentTimeMillis(), preferenceDao.getCampHubUrl())
    }

    /** Maps one hub answer. [errorJson] is the body of a non-2xx answer. */
    fun mapResponse(code: Int, body: CampDeviceConfigResponse?, errorJson: String?): CampConfigResult = when {
        code in 200..299 -> body?.takeIf { it.success != false }?.let { CampDeviceConfig.fromDto(it.data) }
            ?.let { CampConfigResult.Loaded(it) }
            ?: CampConfigResult.Unavailable(body?.message)
        code == 409 -> CampConfigResult.Conflict(parseError(errorJson)?.data?.let { CampDeviceConfig.fromDto(it) })
        code == 403 -> CampConfigResult.NotAllowed
        code == 503 -> CampConfigResult.NotConfigured
        else -> CampConfigResult.Unavailable(parseError(errorJson)?.message ?: "HTTP $code")
    }

    private fun parseError(json: String?): CampDeviceConfigResponse? =
        json?.takeIf { it.isNotBlank() }?.let { runCatching { responseAdapter.fromJson(it) }.getOrNull() }

    companion object {
        private const val HUB_TIMEOUT_MS = 10_000L

        fun confirmationKey(userId: Int, nowMs: Long): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs)) + "|" + userId
    }
}

private fun CampDeviceConfig.toDto() = CampDeviceConfigDto(
    xrayMode = CampDeviceConfig.modeToWire(modes.xrayIntegrated),
    truenatMode = CampDeviceConfig.modeToWire(modes.truenatIntegrated),
    source = source.name,
    version = version,
    updatedBy = updatedBy,
    updatedDate = updatedAtMs,
    stateName = stateName,
    stateDefault = stateDefault?.let {
        CampDeviceModesDto(
            CampDeviceConfig.modeToWire(it.xrayIntegrated),
            CampDeviceConfig.modeToWire(it.truenatIntegrated)
        )
    },
    configDate = configDate,
)
