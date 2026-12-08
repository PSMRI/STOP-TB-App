package org.piramalswasthya.stoptb.configuration

import java.text.Collator
import java.util.Locale

/** Alphabetical display order for option lists; catch-all options stay at the end. */
object OptionOrdering {

    val RISK_FACTOR_LAST_CODES = listOf("OTHER", "NOT_APPLICABLE")
    val CHIEF_COMPLAINT_LAST_LABELS = listOf("Others", "Other")

    fun <T> sortAlphabetically(
        items: List<T>,
        locale: Locale = Locale.getDefault(),
        label: (T) -> String,
        pinnedLastRank: (T) -> Int = { -1 },
    ): List<T> {
        val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        val (pinned, rest) = items.partition { pinnedLastRank(it) >= 0 }
        return rest.sortedWith { left, right -> collator.compare(label(left).trim(), label(right).trim()) } +
            pinned.sortedBy(pinnedLastRank)
    }

    fun sortChiefComplaints(names: List<String>, locale: Locale = Locale.getDefault()): List<String> =
        sortAlphabetically(
            items = names,
            locale = locale,
            label = { name -> name },
            pinnedLastRank = { name ->
                CHIEF_COMPLAINT_LAST_LABELS.indexOfFirst { it.equals(name.trim(), ignoreCase = true) }
            },
        )
}
