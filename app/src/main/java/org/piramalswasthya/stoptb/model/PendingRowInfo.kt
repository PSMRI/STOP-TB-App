package org.piramalswasthya.stoptb.model

/** Strip data of one card on a Pending list. */
sealed interface PendingRow {
    val benId: Long
}

/** What the Pending List strip shows on one card (see PendingRowSql). Dates are 0 when unknown. */
data class PendingRowInfo(
    override val benId: Long,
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
) : PendingRow

/** Open tags of one Priority Visits card (see PriorityVisitSql). */
data class PriorityVisitRow(
    override val benId: Long,
    val hhc: Boolean,
    val age60: Boolean,
    val indoorAir: Boolean,
    /** Why the X-ray was not done (stored English text, several joined with '|'); null when done or no reason. */
    val xrayReason: String?,
    /** The last X-ray (NAAT when pregnant) was invalid. */
    val testInvalid: Boolean,
) : PendingRow
