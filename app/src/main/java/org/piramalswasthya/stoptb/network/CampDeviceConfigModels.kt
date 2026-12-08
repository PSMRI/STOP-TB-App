package org.piramalswasthya.stoptb.network

import com.squareup.moshi.JsonClass

/** Hub answer to GET/PUT flw-api/diagnostic/camp/config. Also the 409 body (current config). */
@JsonClass(generateAdapter = true)
data class CampDeviceConfigResponse(
    val success: Boolean? = null,
    val message: String? = null,
    val data: CampDeviceConfigDto? = null
)

@JsonClass(generateAdapter = true)
data class CampDeviceConfigDto(
    val xrayMode: String? = null,
    val truenatMode: String? = null,
    val source: String? = null,
    val version: Int? = null,
    val updatedBy: String? = null,
    val updatedDate: Long? = null,
    val stateName: String? = null,
    val stateDefault: CampDeviceModesDto? = null,
    val configDate: String? = null
)

@JsonClass(generateAdapter = true)
data class CampDeviceModesDto(
    val xrayMode: String? = null,
    val truenatMode: String? = null
)

@JsonClass(generateAdapter = true)
data class CampDeviceConfigUpdateRequest(
    val xrayMode: String,
    val truenatMode: String,
    val version: Int
)
