package org.piramalswasthya.stoptb.network

import com.squareup.moshi.JsonClass

/**
 * Hub answer to GET/PUT flw-api/diagnostic/camp/config:
 * `{"success": true, "message": "...", "data": {"xray": "MANUAL", "truenat": "INTEGRATED"}}`.
 * An answer without the wrapper is read too.
 */
@JsonClass(generateAdapter = true)
data class CampDeviceConfigResponse(
    val success: Boolean? = null,
    val message: String? = null,
    val errorMessage: String? = null,
    val data: CampDeviceModesDto? = null,
    val xray: String? = null,
    val truenat: String? = null,
) {
    fun modes(): CampDeviceModesDto? = data ?: if (xray != null || truenat != null) CampDeviceModesDto(xray, truenat) else null
    fun errorText(): String? = message?.takeIf { it.isNotBlank() } ?: errorMessage?.takeIf { it.isNotBlank() }
}

/** X-ray / TrueNat modes, INTEGRATED or MANUAL. Also the cached form on the tablet. */
@JsonClass(generateAdapter = true)
data class CampDeviceModesDto(
    val xray: String? = null,
    val truenat: String? = null,
    // Field names of the PUT body, accepted as well.
    val xrayMode: String? = null,
    val truenatMode: String? = null,
)

/** PUT body. A device left null is not sent and keeps its mode on the hub. */
@JsonClass(generateAdapter = true)
data class CampDeviceConfigUpdateRequest(
    val xrayMode: String? = null,
    val truenatMode: String? = null,
)

/**
 * Hub answer to GET flw-api/diagnostic/camp/governmentStates:
 * `{"success": true, "message": "...", "data": {"xray": ["Rajasthan", "Odisha"], "truenat": ["Punjab"]}}`.
 * An answer without the wrapper is read too.
 */
@JsonClass(generateAdapter = true)
data class CampGovernmentStatesResponse(
    val success: Boolean? = null,
    val message: String? = null,
    val data: CampGovernmentStatesDto? = null,
    val xray: List<String>? = null,
    val truenat: List<String>? = null,
) {
    fun states(): CampGovernmentStatesDto? =
        data ?: if (xray != null || truenat != null) CampGovernmentStatesDto(xray, truenat) else null
}

@JsonClass(generateAdapter = true)
data class CampGovernmentStatesDto(
    val xray: List<String>? = null,
    val truenat: List<String>? = null,
)
