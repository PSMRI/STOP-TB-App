package org.piramalswasthya.stoptb.configuration

import org.piramalswasthya.stoptb.model.AppRole
import org.piramalswasthya.stoptb.model.ModulePrivilege
import org.piramalswasthya.stoptb.model.Permission

/** The Pending List cards, in screen order. [source] is the AllBenFragment list source. */
enum class PendingList(val source: Int) {
    NAAT(13),
    CHEST_XRAY(14),
    SYMPTOMATIC(15),
    DR_TB(16),
    PRIORITY_VISITS(17);

    companion object {
        fun fromSource(source: Int): PendingList? = entries.firstOrNull { list -> list.source == source }
    }
}

object PendingListConfig {

    /** Cards that are finished and shown. The Home card appears once this is not empty. */
    val RELEASED: Set<PendingList> = setOf(
        PendingList.NAAT, PendingList.CHEST_XRAY, PendingList.SYMPTOMATIC, PendingList.DR_TB, PendingList.PRIORITY_VISITS
    )

    /** A multirole user sees the Home card on the first of these tabs they have. */
    private val HOME_TAB_ORDER = listOf(
        AppRole.REGISTRAR, AppRole.NURSE, AppRole.COUNSELING, AppRole.LAB_TECHNICIAN
    )

    fun releasedLists(): List<PendingList> = PendingList.entries.filter { list -> list in RELEASED }

    /** The role tab that shows the Home card, or null if none of the roles has it. */
    fun homeTabRole(assignedRoles: Collection<AppRole>): AppRole? =
        HOME_TAB_ORDER.firstOrNull { role -> role in assignedRoles }

    /**
     * Whether [privilege] can do the pending step on [list]; otherwise the list is view-only.
     * Pass the union of all the user's roles, not the active tab's role.
     */
    fun canAct(list: PendingList, privilege: ModulePrivilege): Boolean = when (list) {
        PendingList.NAAT, PendingList.CHEST_XRAY -> privilege.canActOnReferral
        // The only step is viewing the Rif result.
        PendingList.DR_TB -> true
        PendingList.SYMPTOMATIC -> privilege.tbScreeningPermission == Permission.FULL
        // Edit rights not decided yet (STOP-921): view-only for everyone until then.
        PendingList.PRIORITY_VISITS -> false
    }
}
