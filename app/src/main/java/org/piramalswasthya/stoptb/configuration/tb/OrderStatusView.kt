package org.piramalswasthya.stoptb.configuration.tb

import org.piramalswasthya.stoptb.model.OrderStatus

/**
 * How one test's order shows on the read-only TB quick form, from the order's own status.
 * Pure: no database or Android access.
 */
enum class OrderStatusView {
    NO_ORDER,
    WAITING,
    INVALID,
    FAILED,
    CLOSED,
    COMPLETED;

    /** Answer for the "conducted?" question: null leaves it blank. */
    val conducted: Boolean?
        get() = when (this) {
            WAITING, INVALID, COMPLETED -> true
            CLOSED -> false
            NO_ORDER, FAILED -> null
        }

    companion object {
        /** A stored result always wins; otherwise the order status decides. */
        fun of(status: String?, hasResult: Boolean): OrderStatusView {
            if (hasResult) return COMPLETED
            if (status.isNullOrBlank()) return NO_ORDER
            return when (status.trim().uppercase()) {
                OrderStatus.INVALID.name -> INVALID
                OrderStatus.FAILED.name -> FAILED
                OrderStatus.CLOSED.name -> CLOSED
                // COMPLETED without a stored result yet: the result is still on its way.
                else -> WAITING
            }
        }

        /** True when the order waits for a device result (vendor order, or a machine retest). */
        fun awaitsDeviceResult(status: String?): Boolean =
            status.equals(OrderStatus.PENDING.name, ignoreCase = true) ||
                status.equals("IN_PROGRESS", ignoreCase = true) ||
                status.equals(OrderStatus.INVALID.name, ignoreCase = true)
    }
}
