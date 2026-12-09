package org.piramalswasthya.stoptb.model

/** One raw row of TptDashboardQueries.getDashboardTptRows. [kind] is CFU, START or VISIT. */
data class TptDashboardRow(
    val beneficiaryId: Long,
    val gender: String?,
    val dob: Long,
    val kind: String,
    val value: String?,
    val dateText: String?,
    val createdAt: Long,
    val responseId: Long,
)
