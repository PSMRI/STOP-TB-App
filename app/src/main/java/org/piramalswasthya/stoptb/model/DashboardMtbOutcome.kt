package org.piramalswasthya.stoptb.model

/** An aggregate of completed tests with the same results and demographic flags. */
data class DashboardMtbOutcome(
    val gender: String,
    val isChild: Boolean,
    val isSenior: Boolean,
    val isPregnant: Boolean,
    val mtbResult: String?,
    val xrayResult: String?,
    val rifResult: String?,
    val count: Int
) {
    // Matches the six MTB labels on the dashboard. Unknown results stay unclassified.
    fun category(): Int? {
        val mtb = MtbResult.fromResultText(mtbResult)
            ?: MtbResult.entries.firstOrNull { it.wireValue.equals(mtbResult?.trim(), true) }
        val xray = ChestXrayResult.fromResultText(xrayResult)
            ?: ChestXrayResult.entries.firstOrNull { it.wireValue.equals(xrayResult?.trim(), true) }
        return when (mtb) {
            MtbResult.TB_POSITIVE -> 0
            MtbResult.INVALID_ERROR -> 2
            MtbResult.TB_NEGATIVE -> when (xray) {
                ChestXrayResult.NORMAL -> 3
                ChestXrayResult.ABNORMAL_NOT_PRESUMPTIVE -> 4
                ChestXrayResult.TB_PRESUMPTIVE -> 5
                else -> 1
            }
            null -> null
        }
    }

    // Matches the four RIF labels. RIF is only counted for MTB-positive results; a pending or unknown RIF result stays unclassified.
    fun rifCategory(): Int? {
        if (category() != 0) return null
        val rif = RifResult.fromResultText(rifResult)
            ?: RifResult.entries.firstOrNull { it.wireValue.equals(rifResult?.trim(), true) }
        return when (rif) {
            RifResult.DR_TB -> 0
            RifResult.NON_DR_TB -> 1
            RifResult.INDETERMINATE -> 2
            RifResult.INVALID_ERROR -> 3
            null -> null
        }
    }
}

/** The rows the RIF tile counts: MTB-positive results only. */
fun List<DashboardMtbOutcome>.mtbPositiveOnly(): List<DashboardMtbOutcome> = filter { it.category() == 0 }

/** Rows can belong to both a gender and an age group; never allocate outcomes by a ratio. */
fun List<DashboardMtbOutcome>.mtbClassCounts(): Map<Int, List<Int>> = classCounts(6) { it.category() }

fun List<DashboardMtbOutcome>.rifClassCounts(): Map<Int, List<Int>> = classCounts(4) { it.rifCategory() }

private fun List<DashboardMtbOutcome>.classCounts(size: Int, categoryOf: (DashboardMtbOutcome) -> Int?): Map<Int, List<Int>> {
    val groups = listOf(0, 1, 3, 4, 5).associateWith { MutableList(size) { 0 } }
    for (row in this) {
        val category = categoryOf(row) ?: continue
        val genderKey = when (row.gender.uppercase()) { "MALE" -> 0; "FEMALE" -> 1; else -> 5 }
        groups.getValue(genderKey)[category] += row.count
        if (row.isChild) groups.getValue(3)[category] += row.count
        if (row.isSenior) groups.getValue(4)[category] += row.count
    }
    return groups
}
