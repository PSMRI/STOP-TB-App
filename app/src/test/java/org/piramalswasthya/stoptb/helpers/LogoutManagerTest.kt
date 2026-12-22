package org.piramalswasthya.stoptb.helpers

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when` as whenever
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao

class LogoutManagerTest {

    private val pref: PreferenceDao = mock(PreferenceDao::class.java)
    private val database: InAppDb = mock(InAppDb::class.java)
    private val logoutManager = LogoutManager(pref, database)

    private fun remember(userName: String?, password: String?) {
        whenever(pref.getRememberedUserName()).thenReturn(userName)
        whenever(pref.getRememberedPassword()).thenReturn(password)
    }

    @Test
    fun `user logout clears the session and keeps the database`(): Unit = runBlocking {
        remember(null, null)

        logoutManager.logout(LogoutManager.Type.USER_LOGOUT)

        verify(database, never()).clearAllTables()
        verify(pref).deleteForLogout()
        verify(pref).setLastSyncedTimeStamp(Konstants.defaultTimeStamp)
    }

    @Test
    fun `switch user clears the database before the session`(): Unit = runBlocking {
        remember(null, null)

        logoutManager.logout(LogoutManager.Type.SWITCH_USER)

        val order = inOrder(database, pref)
        order.verify(database).clearAllTables()
        order.verify(pref).deleteForLogout()
        order.verify(pref).setLastSyncedTimeStamp(Konstants.defaultTimeStamp)
    }

    @Test
    fun `remembered username and password are kept as the trimmed username only`(): Unit = runBlocking {
        remember(" asha1 ", "secret")

        logoutManager.logout(LogoutManager.Type.USER_LOGOUT)

        val order = inOrder(pref)
        order.verify(pref).deleteForLogout()
        order.verify(pref).setRememberedUsernameOnly("asha1")
    }

    @Test
    fun `username without a remembered password is not restored`(): Unit = runBlocking {
        remember("asha1", null)

        logoutManager.logout(LogoutManager.Type.SWITCH_USER)

        verify(pref, never()).setRememberedUsernameOnly(org.mockito.ArgumentMatchers.anyString())
    }
}
