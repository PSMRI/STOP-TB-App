package org.piramalswasthya.stoptb.adapters.bencard

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.view.View
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.PendingList
import org.piramalswasthya.stoptb.databinding.RvItemBenBinding
import org.piramalswasthya.stoptb.databinding.RvItemBenPendingStripBinding
import org.piramalswasthya.stoptb.model.PendingRow
import org.piramalswasthya.stoptb.model.PendingRowInfo
import org.piramalswasthya.stoptb.model.PriorityVisitRow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Renders the Pending List strip on a card; the stub is inflated on first use only. */
class PendingStripBinder(private val binding: RvItemBenBinding) {

    private var strip: RvItemBenPendingStripBinding? = null

    fun bind(list: PendingList?, row: PendingRow?) {
        val content = when {
            list == PendingList.SYMPTOMATIC -> PendingStripContent.SYMPTOMATIC
            list == PendingList.DR_TB -> PendingStripContent.DR_TB
            list == null -> null
            row is PriorityVisitRow -> PendingStripContent.ofPriorityVisit(row)
            row is PendingRowInfo -> PendingStripContent.of(list, row, System.currentTimeMillis())
            else -> null
        }
        if (content == null) {
            strip?.root?.visibility = View.GONE
            return
        }
        val view = strip ?: inflate().also { strip = it }
        val context = view.root.context
        view.root.visibility = View.VISIBLE
        // Reason only: no status, date or day count (DR-TB, the test is done; Priority Visits, only the tags).
        val statusVisibility = if (content.reasonOnly) View.GONE else View.VISIBLE
        view.llPendingRow1?.visibility = statusVisibility
        view.ivPendingClock.visibility = statusVisibility
        view.tvPendingStatus.visibility = statusVisibility
        view.tvPendingDot.visibility = statusVisibility
        view.tvPendingReferred.visibility = statusVisibility
        view.vPendingDivider.visibility = statusVisibility
        view.tvPendingReferred.text = when {
            content.undated -> context.getString(R.string.pending_list_anthropometry)
            content.referredOn > 0 -> context.getString(R.string.pending_list_referred_date, DATE_FORMAT.get()!!.format(Date(content.referredOn)))
            else -> context.getString(R.string.pending_list_referred_none)
        }
        view.tvPendingDays.visibility =
            if (!content.reasonOnly && (content.undated || content.daysPending != null)) View.VISIBLE else View.GONE
        if (content.undated) {
            view.tvPendingDays.text = context.getString(R.string.pending_list_pending)
        } else {
            content.daysPending?.let { days ->
                view.tvPendingDays.text = context.resources.getQuantityString(R.plurals.pending_list_days, days, days)
            }
        }
        val hasReasons = content.reasons.isNotEmpty()
        view.llPendingReasons.visibility = if (hasReasons) View.VISIBLE else View.GONE
        if (hasReasons) {
            // Label and reasons in one view, so on a narrow card the pair shortens with an ellipsis.
            val label = context.getString(R.string.pending_list_referral_reason)
            val notDone = content.xrayNotDoneReason?.let { reason -> context.getString(R.string.pending_list_xray_not_done, reason) }
            val reasons = (content.reasons.map { reason -> context.getString(reason) } + listOfNotNull(notDone)).joinToString(" · ")
            // Up to three tags and the X-ray reason: room for them on Priority Visits only.
            if (list == PendingList.PRIORITY_VISITS) view.tvPendingReasons.maxLines = PRIORITY_REASON_LINES
            view.tvPendingReasons.text = SpannableStringBuilder().apply {
                append(label, ForegroundColorSpan(REASON_LABEL_COLOR), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append("  ")
                append(reasons, TypefaceSpan("sans-serif-medium"), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        view.tvPendingInvalid.visibility = if (content.invalid) View.VISIBLE else View.GONE
        // Phones only: the second row holds the reason and the Invalid tag.
        view.llPendingRow2?.visibility = if (hasReasons || content.invalid) View.VISIBLE else View.GONE
    }

    private fun inflate(): RvItemBenPendingStripBinding {
        val stubView = binding.pendingStrip.viewStub?.inflate() ?: binding.pendingStrip.root
        return RvItemBenPendingStripBinding.bind(stubView)
    }

    private companion object {
        const val PRIORITY_REASON_LINES = 3
        const val REASON_LABEL_COLOR = 0xFFD3E6E3.toInt()
        val DATE_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue() = SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH)
        }
    }
}

/** What the strip shows; pure so it can be unit-tested. */
data class PendingStripContent(
    val referredOn: Long,
    val daysPending: Int?,
    val reasons: List<Int>,
    val invalid: Boolean,
    /** No referral date: the strip says "Pending" instead of a day count (Symptomatic). */
    val undated: Boolean = false,
    /** Only the referral reason, no status row (DR-TB: the result is behind View Result; Priority Visits: the tags). */
    val reasonOnly: Boolean = false,
    /** Priority Visits: why the X-ray was not done. */
    val xrayNotDoneReason: String? = null,
) {
    companion object {
        /** Symptomatic needs no row data: anthropometry done, TB screening not done. */
        val SYMPTOMATIC = PendingStripContent(
            referredOn = 0,
            daysPending = null,
            reasons = listOf(R.string.pending_list_reason_screening_not_done),
            invalid = false,
            undated = true,
        )

        val DR_TB = PendingStripContent(
            referredOn = 0,
            daysPending = null,
            // Same wording as the TrueNat result screen.
            reasons = listOf(R.string.result_display_rif_detected),
            invalid = false,
            reasonOnly = true,
        )

        /** The open tags; null once none is open (the row is about to leave the list). */
        fun ofPriorityVisit(row: PriorityVisitRow): PendingStripContent? {
            val tags = buildList {
                if (row.hhc) add(R.string.priority_visit_hhc)
                if (row.age60) add(R.string.priority_visit_age_60)
                if (row.indoorAir) add(R.string.priority_visit_indoor_air)
            }
            if (tags.isEmpty()) return null
            return PendingStripContent(
                referredOn = 0,
                daysPending = null,
                reasons = tags,
                invalid = row.testInvalid,
                reasonOnly = true,
                xrayNotDoneReason = row.xrayReason?.split("|")?.joinToString(", ") { part -> part.trim() },
            )
        }

        fun of(list: PendingList, row: PendingRowInfo, now: Long): PendingStripContent? = when (list) {
            PendingList.CHEST_XRAY -> PendingStripContent(
                referredOn = row.xrayRef,
                daysPending = daysSince(row.xrayRef, now),
                reasons = listOf(R.string.pending_list_reason_screening_done),
                invalid = row.xrayInvalid,
            )
            PendingList.NAAT -> PendingStripContent(
                referredOn = row.tnRef,
                daysPending = daysSince(row.tnRef, now),
                reasons = buildList {
                    if (row.xrayPresumptive) add(R.string.pending_list_reason_xray_presumptive)
                    if (row.xrayAbnormal) add(R.string.pending_list_reason_xray_abnormal)
                    if (row.pregnant) add(R.string.pending_list_reason_pregnant)
                    if (row.symptomatic) add(R.string.pending_list_reason_symptomatic)
                },
                invalid = row.naatInvalid,
            )
            else -> null
        }

        /** Calendar days from [referredOn] to [now] in [zone]; null when the date is unknown. */
        fun daysSince(referredOn: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): Int? {
            if (referredOn <= 0) return null
            // Rounded: a day with a clock change is 23 or 25 hours.
            val days = Math.round((startOfDay(now, zone) - startOfDay(referredOn, zone)) / DAY_MS.toDouble())
            return days.coerceAtLeast(0).toInt()
        }

        /** Milliseconds from [now] to the next local midnight, when the day counts change. */
        fun msUntilNextDay(now: Long, zone: TimeZone = TimeZone.getDefault()): Long =
            Calendar.getInstance(zone).apply {
                timeInMillis = startOfDay(now, zone)
                add(Calendar.DAY_OF_MONTH, 1)
            }.timeInMillis - now

        private val DAY_MS = TimeUnit.DAYS.toMillis(1)

        private fun startOfDay(time: Long, zone: TimeZone): Long =
            Calendar.getInstance(zone).apply {
                timeInMillis = time
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
    }
}
