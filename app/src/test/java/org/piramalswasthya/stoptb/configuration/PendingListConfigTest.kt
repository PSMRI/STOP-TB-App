package org.piramalswasthya.stoptb.configuration

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.AppModule
import org.piramalswasthya.stoptb.model.AppRole
import org.piramalswasthya.stoptb.model.ModulePrivilege
import org.piramalswasthya.stoptb.model.User

class PendingListConfigTest {

    private fun privilegeOf(vararg roles: AppRole): ModulePrivilege =
        ModulePrivilege.union(roles.map { role -> RoleModuleConfig.privilegeFor(role) })

    private fun editableLists(vararg roles: AppRole): Set<PendingList> =
        PendingList.entries.filter { list -> PendingListConfig.canAct(list, privilegeOf(*roles)) }.toSet()

    @Test
    fun `registrar can act on symptomatic and view DR-TB results`() {
        assertThat(editableLists(AppRole.REGISTRAR)).containsExactly(PendingList.SYMPTOMATIC, PendingList.DR_TB)
    }

    @Test
    fun `nurse can act on the test lists and symptomatic`() {
        assertThat(editableLists(AppRole.NURSE)).containsExactly(
            PendingList.NAAT, PendingList.CHEST_XRAY, PendingList.DR_TB, PendingList.SYMPTOMATIC
        )
    }

    @Test
    fun `counsellor and lab technician can act on the test lists but not symptomatic`() {
        val testLists = listOf(PendingList.NAAT, PendingList.CHEST_XRAY, PendingList.DR_TB)
        assertThat(editableLists(AppRole.COUNSELING)).containsExactlyElementsIn(testLists)
        assertThat(editableLists(AppRole.LAB_TECHNICIAN)).containsExactlyElementsIn(testLists)
    }

    @Test
    fun `multi-role users get the rights of all their roles`() {
        assertThat(editableLists(AppRole.REGISTRAR, AppRole.LAB_TECHNICIAN)).containsExactly(
            PendingList.NAAT, PendingList.CHEST_XRAY, PendingList.DR_TB, PendingList.SYMPTOMATIC
        )
    }

    @Test
    fun `every role can open the DR-TB result`() {
        for (role in listOf(AppRole.REGISTRAR, AppRole.NURSE, AppRole.COUNSELING, AppRole.LAB_TECHNICIAN)) {
            assertThat(PendingListConfig.canAct(PendingList.DR_TB, privilegeOf(role))).isTrue()
        }
    }

    @Test
    fun `priority visits stays view-only for every role`() {
        val everyRole = arrayOf(AppRole.REGISTRAR, AppRole.NURSE, AppRole.COUNSELING, AppRole.LAB_TECHNICIAN)
        assertThat(PendingListConfig.canAct(PendingList.PRIORITY_VISITS, privilegeOf(*everyRole))).isFalse()
    }

    @Test
    fun `priority visits is released after the other cards`() {
        assertThat(PendingListConfig.releasedLists()).containsExactly(
            PendingList.NAAT, PendingList.CHEST_XRAY, PendingList.SYMPTOMATIC, PendingList.DR_TB, PendingList.PRIORITY_VISITS
        ).inOrder()
    }

    @Test
    fun `home card tab follows registrar, nurse, counsellor, lab technician order`() {
        fun tab(vararg roles: AppRole) = PendingListConfig.homeTabRole(roles.toList())
        assertThat(tab(AppRole.NURSE, AppRole.REGISTRAR)).isEqualTo(AppRole.REGISTRAR)
        assertThat(tab(AppRole.LAB_TECHNICIAN, AppRole.REGISTRAR)).isEqualTo(AppRole.REGISTRAR)
        assertThat(tab(AppRole.COUNSELING, AppRole.NURSE)).isEqualTo(AppRole.NURSE)
        assertThat(tab(AppRole.LAB_TECHNICIAN, AppRole.NURSE)).isEqualTo(AppRole.NURSE)
        assertThat(tab(AppRole.LAB_TECHNICIAN, AppRole.COUNSELING)).isEqualTo(AppRole.COUNSELING)
        assertThat(tab(AppRole.LAB_TECHNICIAN)).isEqualTo(AppRole.LAB_TECHNICIAN)
        assertThat(tab(AppRole.VOLUNTEER)).isNull()
    }

    @Test
    fun `multi-role home shows the pending card on one tab only`() {
        val preferenceDao = mock(PreferenceDao::class.java)
        val user = mock(User::class.java)
        `when`(user.assignedRoleScreenNames).thenReturn(listOf("Nurse", "Counseling", "Lab Technician"))
        `when`(preferenceDao.getLoggedInUser()).thenReturn(user)
        val roleManager = RoleManager(preferenceDao)
        roleManager.initializeFromLoggedInUser()

        val tabsWithCard = roleManager.assignedRoles.filter { role ->
            AppModule.PENDING_LIST in roleManager.multiRoleHomeModulesFor(role)
        }
        assertThat(tabsWithCard).containsExactly(AppRole.NURSE)
    }

    @Test
    fun `each list has its own source`() {
        val sources = PendingList.entries.map { list -> list.source }
        assertThat(sources).containsNoDuplicates()
        PendingList.entries.forEach { list ->
            assertThat(PendingList.fromSource(list.source)).isEqualTo(list)
        }
    }
}
