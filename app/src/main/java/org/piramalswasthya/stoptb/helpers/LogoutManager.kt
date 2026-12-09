package org.piramalswasthya.stoptb.helpers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The logout steps shared by the app's logout paths. Each [Type] keeps that path's own
 * behaviour. (A session that expired is logged out by TokenExpiryManager.logoutExpiredSession,
 * which only clears the authentication so the same user can log back in.)
 */
@Singleton
class LogoutManager @Inject constructor(
    private val pref: PreferenceDao,
    private val database: InAppDb,
) {

    enum class Type {
        /** Logout from the app menu: the local database is kept. */
        USER_LOGOUT,

        /**
         * A different user logs in on this device, once all data has synced: the local
         * database is cleared as well.
         */
        SWITCH_USER,
    }

    /**
     * Clears the logged-in user's session: the stored login and preferences, and the last sync
     * time. A remembered username (with its password) is kept as the username only. For
     * [Type.SWITCH_USER] the local database is cleared first.
     */
    suspend fun logout(type: Type) {
        val rememberedUser = pref.getRememberedUserName()
        val rememberedPwd = pref.getRememberedPassword()
        val restoreUsernameOnly =
            !rememberedUser.isNullOrBlank() && !rememberedPwd.isNullOrBlank()
        if (type == Type.SWITCH_USER) {
            withContext(Dispatchers.IO) {
                database.clearAllTables()
            }
        }
        pref.deleteForLogout()
        pref.setLastSyncedTimeStamp(Konstants.defaultTimeStamp)
        if (restoreUsernameOnly) {
            pref.setRememberedUsernameOnly(rememberedUser!!.trim())
        }
    }
}
