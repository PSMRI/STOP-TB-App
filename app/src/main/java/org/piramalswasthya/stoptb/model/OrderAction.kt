package org.piramalswasthya.stoptb.model

enum class OrderAction {
    COMPLETE,
    NOT_CONDUCTED,
    REORDER,
    COMPLETE_RIF,
    RETRY_PUSH,
    CHECK_PUSH_ACTIVE,
    VIEW,
    VIEW_RIF,
    ENTER_LC,
    VIEW_LC,
    NONE;

    companion object {
        fun fromName(value: String?): OrderAction? = entries.firstOrNull { it.name == value }
    }
}
