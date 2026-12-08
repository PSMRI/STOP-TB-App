package org.piramalswasthya.stoptb.repositories.tb

import org.piramalswasthya.stoptb.network.CampDeviceConfigDto
import org.piramalswasthya.stoptb.network.CampDeviceConfigUpdateRequest

/** Where the hub took today's device modes from: set today on this hub, the state's default, or the hub's env vars. */
enum class CampConfigSource { CAMP, STATE, ENV }

data class CampDeviceModes(val xrayIntegrated: Boolean, val truenatIntegrated: Boolean)

/** The camp hub's X-ray / TrueNat device setup for today. */
data class CampDeviceConfig(
    val modes: CampDeviceModes,
    val source: CampConfigSource,
    val version: Int,
    val updatedBy: String?,
    val updatedAtMs: Long?,
    val stateName: String?,
    val stateDefault: CampDeviceModes?,
    val configDate: String?,
) {
    fun toUpdateRequest(newModes: CampDeviceModes) = CampDeviceConfigUpdateRequest(
        xrayMode = modeToWire(newModes.xrayIntegrated),
        truenatMode = modeToWire(newModes.truenatIntegrated),
        // The hub expects 0 unless today's values were set on this hub.
        version = if (source == CampConfigSource.CAMP) version else 0,
    )

    companion object {
        const val MODE_INTEGRATED = "INTEGRATED"
        const val MODE_MANUAL = "MANUAL"

        fun modeToWire(integrated: Boolean) = if (integrated) MODE_INTEGRATED else MODE_MANUAL

        /** null for an unknown mode, so a bad answer is never shown as a real setting. */
        fun modeFromWire(mode: String?): Boolean? = when (mode?.trim()?.uppercase()) {
            MODE_INTEGRATED -> true
            MODE_MANUAL -> false
            else -> null
        }

        /** null when the hub's answer lacks a valid mode. */
        fun fromDto(dto: CampDeviceConfigDto?): CampDeviceConfig? {
            dto ?: return null
            val xray = modeFromWire(dto.xrayMode) ?: return null
            val truenat = modeFromWire(dto.truenatMode) ?: return null
            val stateDefault = dto.stateDefault?.let { defaults ->
                val defaultXray = modeFromWire(defaults.xrayMode)
                val defaultTruenat = modeFromWire(defaults.truenatMode)
                if (defaultXray != null && defaultTruenat != null) CampDeviceModes(defaultXray, defaultTruenat) else null
            }
            val source = CampConfigSource.entries.firstOrNull { it.name.equals(dto.source?.trim(), ignoreCase = true) }
                ?: CampConfigSource.ENV
            return CampDeviceConfig(
                modes = CampDeviceModes(xray, truenat),
                source = source,
                version = dto.version ?: 0,
                updatedBy = dto.updatedBy?.takeIf { it.isNotBlank() },
                updatedAtMs = dto.updatedDate,
                stateName = dto.stateName?.takeIf { it.isNotBlank() },
                stateDefault = stateDefault,
                configDate = dto.configDate,
            )
        }
    }
}

/** Result of reading or saving the camp device setup. */
sealed class CampConfigResult {
    data class Loaded(val config: CampDeviceConfig) : CampConfigResult()

    /** Another tablet saved first; [current] is the hub's config now. */
    data class Conflict(val current: CampDeviceConfig?) : CampConfigResult()

    /** The hub has no camp set up (503). */
    object NotConfigured : CampConfigResult()

    /** The user's role may not change the setup (403). */
    object NotAllowed : CampConfigResult()

    /** No answer, or an answer the app can't use. */
    data class Unavailable(val reason: String?) : CampConfigResult()
}
