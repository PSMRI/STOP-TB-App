package org.piramalswasthya.stoptb.model

/** What the Pending List strip shows on one card (see PendingRowSql). Dates are 0 when unknown. */
data class PendingRowInfo(
    val benId: Long,
    val xrayRef: Long,
    val tnRef: Long,
    val pregnant: Boolean,
    /** X-ray Positive / TB Presumptive. */
    val xrayPresumptive: Boolean,
    /** X-ray Abnormal but not TB Presumptive. */
    val xrayAbnormal: Boolean,
    val symptomatic: Boolean,
    val xrayInvalid: Boolean,
    val naatInvalid: Boolean,
)
