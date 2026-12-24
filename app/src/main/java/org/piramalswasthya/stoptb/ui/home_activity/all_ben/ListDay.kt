package org.piramalswasthya.stoptb.ui.home_activity.all_ben

import org.piramalswasthya.stoptb.adapters.bencard.PendingStripContent
import java.util.TimeZone

/** The local day a list was read on, for lists whose rules follow the date. */
internal class ListDay(private var readAt: Long = System.currentTimeMillis()) {

    /** True once for each new day: the caller reads the list again, so [now] becomes its day. */
    fun hasPassed(now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Boolean {
        if (PendingStripContent.daysSince(readAt, now, zone) == 0) return false
        readAt = now
        return true
    }
}