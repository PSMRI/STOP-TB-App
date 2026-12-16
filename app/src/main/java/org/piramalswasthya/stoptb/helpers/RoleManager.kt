package org.piramalswasthya.stoptb.helpers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.piramalswasthya.stoptb.configuration.PendingListConfig
import org.piramalswasthya.stoptb.configuration.RoleModuleConfig
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.AppModule
import org.piramalswasthya.stoptb.model.AppRole
import org.piramalswasthya.stoptb.model.ModulePrivilege
import org.piramalswasthya.stoptb.model.User
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Sole runtime entry point for role/privilege logic app-wide.
 *
 * Two different questions, answered differently:
 * - [privilegesForActiveRole] — the bottom-nav-selected role only. Used ONLY for Home-card
 *   display: which tab you're on decides which cards you see.
 * - [privilegesUnion] — combined across EVERY assigned role, regardless of active tab. Used for
 *   everything else: a Registrar+Nurse user keeps Nurse's Referral access even on the
 *   Registration tab, because that's an account capability, not a display concern.
 */
@Singleton
class RoleManager @Inject constructor(
    private val preferenceDao: PreferenceDao
) {

    private var _assignedRoles: List<AppRole> = emptyList()
    val assignedRoles: List<AppRole> get() = _assignedRoles

    private val _activeRole = MutableStateFlow(AppRole.VOLUNTEER)
    val activeRole: StateFlow<AppRole> = _activeRole.asStateFlow()

    /** Call once per cold start (VolunteerActivity onCreate). Always resets
     *  active role to the first assigned role — no persistence across app restarts. */
    fun initializeFromLoggedInUser() {
        val user = preferenceDao.getLoggedInUser()
        _assignedRoles = resolveRoles(user)
        _activeRole.value = _assignedRoles.firstOrNull() ?: AppRole.VOLUNTEER
        SyncDiagnostics.setActiveRole(_activeRole.value)
        Timber.d(
            "RoleManager: screenNames=${user?.assignedRoleScreenNames}, legacyRole=${user?.role}, " +
                    "assignedRoles=$_assignedRoles, activeRole=${_activeRole.value}"
        )
    }

    fun getVillage(): String {
        val location = preferenceDao.getLocationRecord()
        return location?.village?.name ?: ""
    }

    fun setActiveRole(role: AppRole) {
        require(role in _assignedRoles) { "Role $role is not assigned to this user" }
        _activeRole.value = role
        SyncDiagnostics.setActiveRole(role)
    }

    /** The login-gate check: does this user have at least one resolvable role? */
    fun hasAnyValidRole(): Boolean {
        val user = preferenceDao.getLoggedInUser()
        val resolved = resolveRoles(user)
        Timber.d(
            "RoleManager: hasAnyValidRole screenNames=${user?.assignedRoleScreenNames}, " +
                    "legacyRole=${user?.role}, resolved=$resolved"
        )
        return resolved.isNotEmpty()
    }

    /**
     * screenNames from the login response are the source of truth. The flat `role` string is
     * consulted only when they resolve to nothing, which happens for accounts whose stored session
     * predates release-2.2 and therefore has no screenNames at all - see [toLegacyAppRole]. The
     * next successful online login rewrites the stored user with real screenNames, after which the
     * legacy branch is never taken again for that account.
     *
     * `User.role` and `User.assignedRoleScreenNames` are declared non-null, but the stored user is
     * deserialized by Gson from a blob that may predate either field, so both are treated as
     * nullable here.
     */
    private fun resolveRoles(user: User?): List<AppRole> {
        val fromScreenNames = AppRole.resolveAssignedRoles(
            screenNames = user?.assignedRoleScreenNames.orEmpty()
        )
        if (fromScreenNames.isNotEmpty()) return fromScreenNames
        return listOfNotNull(user?.role.toLegacyAppRole())
    }

    /**
     * Whether the stored user is assigned [role]. Reads the stored user each time instead of
     * [assignedRoles], which stays empty until an Activity calls [initializeFromLoggedInUser],
     * so it is safe to call from a background worker.
     */
    fun hasAssignedRole(role: AppRole): Boolean =
        role in resolveRoles(preferenceDao.getLoggedInUser())

    fun privilegesForActiveRole(): ModulePrivilege =
        RoleModuleConfig.privilegeFor(_activeRole.value)

    /**
     * Multi-role Home-card set for [role]'s tab, with duplicates removed across tabs.
     * Each role's own [RoleModuleConfig] entry includes modules another assigned role's tab
     * might already cover (needed so a solo/2-role account can still reach them at all); this
     * function removes the overlap once a role whose tab actually covers it is also assigned.
     * Needs [assignedRoles], not just [role] — that's why this cross-role adjustment lives here
     * rather than in the per-role-static [RoleModuleConfig].
     */
    fun multiRoleHomeModulesFor(role: AppRole): Set<AppModule> {
        var result = RoleModuleConfig.privilegeFor(role).multiRoleHomeModules
        // Pending List shows on one tab only.
        if (role != PendingListConfig.homeTabRole(_assignedRoles)) {
            result = result - AppModule.PENDING_LIST
        }
        if (role == AppRole.COUNSELING && AppRole.NURSE in _assignedRoles) {
            result = result - setOf(AppModule.REFERRAL, AppModule.TUBERCULOSIS)
        }
        if (role == AppRole.LAB_TECHNICIAN) {
            if (AppRole.REGISTRAR in _assignedRoles) {
                result = result - AppModule.BENEFICIARIES
                result = result - AppModule.MISSING_DATA_BENEFICIARIES
            }
            if (AppRole.NURSE in _assignedRoles || AppRole.COUNSELING in _assignedRoles) {
                result = result - setOf(AppModule.REFERRAL, AppModule.TUBERCULOSIS)
            }
        }
        return result
    }

    /** Union of every assigned role's privileges — see class doc. Falls back to VOLUNTEER's
     *  privileges only in the defensive case of assignedRoles being empty (shouldn't happen
     *  post-login-gate). */
    fun privilegesUnion(): ModulePrivilege {
        if (_assignedRoles.isEmpty()) return RoleModuleConfig.privilegeFor(AppRole.VOLUNTEER)
        return ModulePrivilege.union(_assignedRoles.map { RoleModuleConfig.privilegeFor(it) })
    }

    /**
     * Context-aware variant of [privilegesUnion] for the Examine sheet's two workflow-scoped
     * fields (which forms show, and the "x/y" denominator). These depend on which workflow the
     * sheet was opened from, not just role permissions. [showContactTracingForms] signals "this
     * is the Counselling/TPT workflow" — when true, forces Counsellor's own values regardless of
     * which other roles are assigned; otherwise falls back to the normal union.
     */
    fun examinePrivilegesFor(showContactTracingForms: Boolean): ModulePrivilege {
        val union = privilegesUnion()
        if (!showContactTracingForms || AppRole.COUNSELING !in _assignedRoles) return union
        val counselling = RoleModuleConfig.privilegeFor(AppRole.COUNSELING)
        return union.copy(
            examineRowSet = counselling.examineRowSet,
            examineDenominatorRule = counselling.examineDenominatorRule
        )
    }
}
