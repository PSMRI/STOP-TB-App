package org.piramalswasthya.stoptb.adapters.bencard

import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import java.util.concurrent.ConcurrentHashMap

/**
 * When this tablet uploaded each beneficiary's screening, for the card's hub wait. Kept for one
 * hub window only, and saved to preferences so a restarted app still waits from the upload.
 */
object RecentScreeningUploads {

    private val uploadedAt = ConcurrentHashMap<Long, Long>()
    @Volatile private var restored = false

    fun record(benIds: Collection<Long>, store: PreferenceDao?, nowMs: Long = System.currentTimeMillis()) {
        if (benIds.isEmpty()) return
        restore(store, nowMs)
        prune(nowMs)
        benIds.forEach { benId -> uploadedAt[benId] = nowMs }
        store?.setRecentScreeningUploads(encode(uploadedAt))
    }

    fun uploadedAt(benId: Long, store: PreferenceDao?): Long? {
        restore(store, System.currentTimeMillis())
        return uploadedAt[benId]
    }

    // Read once per process; only entries still inside the window are kept.
    private fun restore(store: PreferenceDao?, nowMs: Long) {
        if (restored || store == null) return
        synchronized(this) {
            if (restored) return
            decode(store.getRecentScreeningUploads()).forEach { (benId, at) ->
                if (nowMs - at <= HUB_ORDER_CREATION_WINDOW_MS) uploadedAt.putIfAbsent(benId, at)
            }
            restored = true
        }
    }

    private fun prune(nowMs: Long) {
        uploadedAt.entries.removeIf { entry -> nowMs - entry.value > HUB_ORDER_CREATION_WINDOW_MS }
    }

    internal fun encode(entries: Map<Long, Long>): String =
        entries.entries.joinToString(",") { entry -> "${entry.key}:${entry.value}" }

    internal fun decode(value: String?): Map<Long, Long> =
        value.orEmpty().split(',').mapNotNull { part ->
            val benId = part.substringBefore(':', "").toLongOrNull()
            val at = part.substringAfter(':', "").toLongOrNull()
            if (benId != null && at != null) benId to at else null
        }.toMap()

    internal fun resetForTest() {
        uploadedAt.clear()
        restored = false
    }
}
