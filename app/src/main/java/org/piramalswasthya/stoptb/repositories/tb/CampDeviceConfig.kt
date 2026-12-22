package org.piramalswasthya.stoptb.repositories.tb

import org.piramalswasthya.stoptb.network.CampDeviceConfigUpdateRequest
import org.piramalswasthya.stoptb.network.CampDeviceModesDto
import org.piramalswasthya.stoptb.network.CampGovernmentStatesDto
import java.util.Locale

/** The camp hub's X-ray / TrueNat setup: integrated machines (true) or Government machines (false). */
data class CampDeviceModes(val xrayIntegrated: Boolean, val truenatIntegrated: Boolean) {

    fun toDto() = CampDeviceModesDto(xray = modeToWire(xrayIntegrated), truenat = modeToWire(truenatIntegrated))

    /** PUT body with only the devices that differ from [this]; the hub keeps the others. */
    fun updateRequestFor(selected: CampDeviceModes) = CampDeviceConfigUpdateRequest(
        xrayMode = modeToWire(selected.xrayIntegrated).takeIf { selected.xrayIntegrated != xrayIntegrated },
        truenatMode = modeToWire(selected.truenatIntegrated).takeIf { selected.truenatIntegrated != truenatIntegrated },
    )

    companion object {
        const val MODE_INTEGRATED = "INTEGRATED"
        const val MODE_MANUAL = "MANUAL"

        fun modeToWire(integrated: Boolean) = if (integrated) MODE_INTEGRATED else MODE_MANUAL

        /** null for an unknown mode, so a bad answer is never shown as a real setting. */
        fun modeFromWire(mode: String?): Boolean? = when (mode?.trim()?.uppercase(Locale.ROOT)) {
            MODE_INTEGRATED -> true
            MODE_MANUAL -> false
            else -> null
        }

        /** null when the answer lacks a valid mode for either device. */
        fun fromDto(dto: CampDeviceModesDto?): CampDeviceModes? {
            dto ?: return null
            val xray = modeFromWire(dto.xray ?: dto.xrayMode) ?: return null
            val truenat = modeFromWire(dto.truenat ?: dto.truenatMode) ?: return null
            return CampDeviceModes(xray, truenat)
        }
    }
}

/** States whose camps run Government machines, per test, as configured on the hub. */
class GovernmentStates private constructor(private val xray: Set<String>, private val truenat: Set<String>) {

    /** Default for a camp in [stateName]: Government where the state is listed, integrated elsewhere. */
    fun defaultFor(stateName: String?): CampDeviceModes? {
        val key = stateName?.let(::normalize)?.takeIf { it.isNotEmpty() } ?: return null
        return CampDeviceModes(xrayIntegrated = key !in xray, truenatIntegrated = key !in truenat)
    }

    companion object {
        fun fromDto(dto: CampGovernmentStatesDto?): GovernmentStates? {
            dto ?: return null
            return GovernmentStates(
                dto.xray.orEmpty().map(::normalize).toSet(),
                dto.truenat.orEmpty().map(::normalize).toSet(),
            )
        }

        private fun normalize(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
    }
}

/** Result of reading or saving the camp device setup. */
sealed class CampConfigResult {
    data class Loaded(val modes: CampDeviceModes) : CampConfigResult()

    /** This server is not a camp hub (409). */
    object NotConfigured : CampConfigResult()

    /** The hub refused the request (400). */
    data class Rejected(val reason: String?) : CampConfigResult() {
        /** Integrated was picked for a test with no machine set up on the hub; other 400s are app or session faults. */
        val noVendor: Boolean get() = reason?.contains("vendor", ignoreCase = true) == true
    }

    /** No answer, or an answer the app can't use. */
    data class Unavailable(val reason: String?) : CampConfigResult()
}
