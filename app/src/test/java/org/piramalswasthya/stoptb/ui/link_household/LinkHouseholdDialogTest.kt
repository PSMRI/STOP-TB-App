package org.piramalswasthya.stoptb.ui.link_household

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.mockito.Mockito.mock
import org.piramalswasthya.stoptb.model.HouseholdBasicCache
import org.piramalswasthya.stoptb.model.HouseholdCache
import org.piramalswasthya.stoptb.model.HouseholdFamily
import org.piramalswasthya.stoptb.model.LocationRecord

class LinkHouseholdDialogTest {

    private fun household(id: Long, headName: String?, familyName: String?, noFamily: Boolean = false) =
        HouseholdBasicCache(
            household = HouseholdCache(
                householdId = id,
                ashaId = 1,
                family = if (noFamily) null else HouseholdFamily(familyHeadName = headName, familyName = familyName),
                locationRecord = mock(LocationRecord::class.java),
                processed = "N",
                isDraft = false,
            ),
            numMembers = 1,
        )

    private val items = LinkHouseholdDialog.searchItems(
        listOf(
            household(101, "Ramesh", "Kumar"),
            household(202, "Sita", "Devi"),
            household(303, null, null, noFamily = true),
        )
    )

    @Test
    fun `search items show head, family name and HH ID`() {
        assertThat(items.map { it.displayText }).containsExactly(
            "Head: Ramesh Kumar (HH ID: 101)",
            "Head: Sita Devi (HH ID: 202)",
            "Head: No Head Name  (HH ID: 303)",
        ).inOrder()
        assertThat(items[2].headName).isEqualTo("No Head Name")
        assertThat(items[2].famName).isEmpty()
    }

    @Test
    fun `blank query keeps every household`() {
        assertThat(LinkHouseholdDialog.filter(items, "   ")).isEqualTo(items)
        assertThat(LinkHouseholdDialog.filter(items, null)).isEmpty() // "null" matches nothing, as before
    }

    @Test
    fun `query matches head name, family name or HH ID, ignoring case and spaces`() {
        assertThat(LinkHouseholdDialog.filter(items, " rAMesh ").map { it.hhId }).containsExactly(101L)
        assertThat(LinkHouseholdDialog.filter(items, "devi").map { it.hhId }).containsExactly(202L)
        assertThat(LinkHouseholdDialog.filter(items, "30").map { it.hhId }).containsExactly(303L)
        assertThat(LinkHouseholdDialog.filter(items, "0").map { it.hhId }).containsExactly(101L, 202L, 303L).inOrder()
    }

    @Test
    fun `no match gives an empty list`() {
        assertThat(LinkHouseholdDialog.filter(items, "zzz")).isEmpty()
    }
}
