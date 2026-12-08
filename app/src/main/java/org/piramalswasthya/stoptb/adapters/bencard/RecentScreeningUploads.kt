package org.piramalswasthya.stoptb.adapters.bencard

import java.util.concurrent.ConcurrentHashMap

/**
 * When this tablet uploaded each beneficiary's screening, for the card's hub wait. In memory and
 * kept for one hub window only: after a restart the card falls back to the screening time.
 */
object RecentScreeningUploads {

    private val uploadedAt = ConcurrentHashMap<Long, Long>()

    fun record(benIds: Collection<Long>, nowMs: Long = System.currentTimeMillis()) {
        uploadedAt.entries.removeIf { entry -> nowMs - entry.value > HUB_ORDER_CREATION_WINDOW_MS }
        benIds.forEach { benId -> uploadedAt[benId] = nowMs }
    }

    fun uploadedAt(benId: Long): Long? = uploadedAt[benId]
}
