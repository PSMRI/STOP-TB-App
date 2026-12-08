package org.piramalswasthya.stoptb.network

import com.squareup.moshi.JsonClass

/**
 * One re-review / re-test request: the `data` of a `cxrAssessment` item in the changes feed
 * (flw-api/stoptb/sync/changes). A beneficiary can have more than one (an X-ray and a NAAT),
 * so [retestRequestId] identifies the request, not the beneficiary. The app reads only the
 * fields below; the rest of the payload (name, doctor, outcome...) is ignored.
 */
@JsonClass(generateAdapter = true)
data class RetestRequestDto(
    val retestRequestId: Long? = null,
    val beneficiaryId: Long? = null,
    val testType: String? = null,
    val orderType: String? = null,
    val requestedAt: String? = null
)
