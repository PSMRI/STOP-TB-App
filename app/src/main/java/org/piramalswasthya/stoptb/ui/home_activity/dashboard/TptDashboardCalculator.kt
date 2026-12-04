package org.piramalswasthya.stoptb.ui.home_activity.dashboard

import org.piramalswasthya.stoptb.model.TptDashboardRow
import org.piramalswasthya.stoptb.ui.contact_tracing.ClinicalScreeningStatus
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/** TPT statuses, in the order of [DashboardClassifications.tpt]. */
enum class TptStatus { ELIGIBLE, INITIATED, ONGOING, COMPLETED, DISCONTINUED, NOT_ELIGIBLE }

/**
 * TPT tile numbers. [byGroup] holds, per demographic group, one count per [TptStatus].
 * Total = contacts assessed for TPT (eligible + not eligible).
 */
data class TptDashboardCounts(
    val breakdown: TbGenderBreakdown = TbGenderBreakdown(),
    val byGroup: Map<TptGroup, List<Int>> = emptyMap(),
) {
    fun toCache(): List<Int> = with(breakdown) {
        listOf(total, male, female, pregnant, children, others, seniorCitizen)
    } + TptGroup.entries.flatMap { group -> byGroup[group] ?: List(TptStatus.entries.size) { 0 } }

    companion object {
        val CACHE_SIZE = 7 + TptGroup.entries.size * TptStatus.entries.size

        fun fromCache(values: List<Int>): TptDashboardCounts? {
            if (values.size != CACHE_SIZE) return null
            val statusCount = TptStatus.entries.size
            return TptDashboardCounts(
                breakdown = TbGenderBreakdown(values[0], values[1], values[2], values[3], values[4], values[5], values[6]),
                byGroup = TptGroup.entries.mapIndexed { index, group ->
                    group to values.subList(7 + index * statusCount, 7 + (index + 1) * statusCount).toList()
                }.toMap(),
            )
        }
    }
}

/** Demographic rows of a dashboard tile that can be expanded into TPT statuses. */
enum class TptGroup { MALE, FEMALE, CHILDREN, SENIOR, TRANSGENDER }

object TptDashboardCalculator {

    private val DISCONTINUED_OUTCOMES = setOf(
        "LOST_TO_FOLLOW_UP", "TPT_DISCONTINUED_TOXICITY", "TREATMENT_FAILURE", "DIED_DURING_TPT"
    )
    private const val COMPLETED_OUTCOME = "COMPLETED"

    /** Statuses of one beneficiary, or empty when not assessed for TPT. */
    fun statusesOf(rows: List<TptDashboardRow>): Set<TptStatus> {
        val screening = latestCfu(rows)?.let { ClinicalScreeningStatus.fromValue(it.value) }
        val visits = rows.filter { it.kind == KIND_VISIT }
        val initiated = visits.isNotEmpty() || rows.any { it.kind == KIND_START }

        val eligible = initiated || screening == ClinicalScreeningStatus.TPT_ELIGIBLE
        if (!eligible) {
            return if (screening == ClinicalScreeningStatus.NO_TREATMENT || screening == ClinicalScreeningStatus.FULL_TREATMENT) {
                setOf(TptStatus.NOT_ELIGIBLE)
            } else emptySet()
        }
        if (!initiated) return setOf(TptStatus.ELIGIBLE)

        val latestOutcome = visits
            .maxWithOrNull(compareBy<TptDashboardRow> { parseDate(it.dateText) ?: Long.MIN_VALUE }.thenBy { it.responseId })
            ?.value?.uppercase(Locale.ENGLISH)
        val stage = when {
            visits.isEmpty() -> null
            latestOutcome == COMPLETED_OUTCOME -> TptStatus.COMPLETED
            latestOutcome in DISCONTINUED_OUTCOMES -> TptStatus.DISCONTINUED
            else -> TptStatus.ONGOING
        }
        return setOfNotNull(TptStatus.ELIGIBLE, TptStatus.INITIATED, stage)
    }

    /** Date that places a beneficiary in a dashboard period: Contact Follow Up date, else TPT start date. */
    fun assessedOn(rows: List<TptDashboardRow>): Long? {
        val latestCfu = latestCfu(rows)
        val start = rows.filter { it.kind == KIND_START }.maxByOrNull { it.responseId }
        return parseDate(latestCfu?.dateText) ?: parseDate(start?.dateText)
            ?: latestCfu?.createdAt ?: start?.createdAt
    }

    /** Latest Contact Follow Up; used for both the status and the period date so they agree. */
    private fun latestCfu(rows: List<TptDashboardRow>): TptDashboardRow? =
        rows.filter { it.kind == KIND_CFU }
            .maxWithOrNull(compareBy<TptDashboardRow> { it.createdAt }.thenBy { it.responseId })

    fun compute(rows: List<TptDashboardRow>, startTime: Long, endTime: Long, nowMillis: Long): TptDashboardCounts {
        val periodActive = startTime != 0L && endTime != 0L
        val statusCount = TptStatus.entries.size
        val groupCounts = TptGroup.entries.associateWith { IntArray(statusCount) }
        var total = 0; var male = 0; var female = 0; var children = 0; var senior = 0; var transgender = 0

        rows.groupBy { it.beneficiaryId }.forEach { (_, benRows) ->
            val statuses = statusesOf(benRows)
            if (statuses.isEmpty()) return@forEach
            if (periodActive) {
                val date = assessedOn(benRows) ?: return@forEach
                if (date !in startTime..endTime) return@forEach
            }
            val first = benRows.first()
            val gender = first.gender?.uppercase(Locale.ENGLISH)
            val age = ageInYears(first.dob, nowMillis)
            val groups = buildList {
                if (gender == "MALE") add(TptGroup.MALE)
                if (gender == "FEMALE") add(TptGroup.FEMALE)
                // Transgender row = everyone not male/female (incl. prefer not to say), as on the other tiles.
                if (gender != "MALE" && gender != "FEMALE") add(TptGroup.TRANSGENDER)
                if (age < 15) add(TptGroup.CHILDREN)
                if (age >= 60) add(TptGroup.SENIOR)
            }
            total++
            groups.forEach { group ->
                when (group) {
                    TptGroup.MALE -> male++
                    TptGroup.FEMALE -> female++
                    TptGroup.CHILDREN -> children++
                    TptGroup.SENIOR -> senior++
                    TptGroup.TRANSGENDER -> transgender++
                }
                statuses.forEach { status -> groupCounts.getValue(group)[status.ordinal]++ }
            }
        }
        return TptDashboardCounts(
            breakdown = TbGenderBreakdown(
                total = total, male = male, female = female, pregnant = 0,
                children = children, others = transgender, seniorCitizen = senior,
            ),
            byGroup = groupCounts.mapValues { (_, counts) -> counts.toList() },
        )
    }

    /** Same whole-year age as the dashboard SQL. */
    private fun ageInYears(dob: Long, nowMillis: Long): Long = (nowMillis / 1000 - dob / 1000) / 60 / 60 / 24 / 365

    private val DATE_FORMATS = listOf("dd-MM-yyyy", "yyyy-MM-dd")

    internal fun parseDate(text: String?): Long? {
        val value = text?.trim()?.take(10)?.takeIf { it.length == 10 } ?: return null
        for (pattern in DATE_FORMATS) {
            try {
                val format = SimpleDateFormat(pattern, Locale.ENGLISH).apply { isLenient = false }
                return format.parse(value)?.time
            } catch (_: ParseException) {
            }
        }
        return null
    }

    const val KIND_CFU = "CFU"
    const val KIND_START = "START"
    const val KIND_VISIT = "VISIT"
}
