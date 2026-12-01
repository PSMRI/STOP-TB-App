package org.piramalswasthya.stoptb.helpers

import org.junit.Assert.assertEquals
import org.junit.Test
import org.piramalswasthya.stoptb.model.BenBasicDomain

class BenSearchRankTest {

    private fun ben(
        benId: Long,
        name: String,
        surname: String? = null,
        head: String = "",
        mobile: String = "9000000000",
    ) = BenBasicDomain(
        benId = benId, hhId = 1L, reproductiveStatusId = 0, regDate = "", benName = name,
        benSurname = surname, gender = "Male", dob = 0L, relToHeadId = 0, mobileNo = mobile,
        familyHeadName = head, syncState = null, isConsent = true, isSpouseAdded = false,
        isChildrenAdded = false, isMarried = false,
    )

    @Test
    fun exactNameComesBeforeHouseholdMatches() {
        // List order as the screen shows it: newest first, so the family head registered first is last.
        val list = listOf(
            ben(5, "Bro", "Find", head = "Kunal"),
            ben(4, "Mohit", "Find", head = "Kunal"),
            ben(3, "Mansi", "Find", head = "Kunal"),
            ben(1, "Kunal", "Find", head = "Kunal"),
        )
        assertEquals(listOf(1L, 5L, 4L, 3L), filterBenList(list, "Kunal").map { it.benId })
    }

    @Test
    fun tiersFollowHowCloselyTheNameMatches() {
        assertEquals(0, benSearchRank(ben(1, "Kunal", "Find"), "kunal find"))
        assertEquals(0, benSearchRank(ben(42, "Asha"), "42"))
        assertEquals(0, benSearchRank(ben(1, "Asha", mobile = "9876500012"), "98765 00012"))
        assertEquals(1, benSearchRank(ben(1, "Kunal", "Find"), "Kunal"))
        assertEquals(2, benSearchRank(ben(1, "Kunalika", "Rao"), "kunal"))
        assertEquals(3, benSearchRank(ben(1, "Ravi", "Kunal"), "kunal"))
        assertEquals(4, benSearchRank(ben(1, "Shakunala"), "kunal"))
        assertEquals(5, benSearchRank(ben(1, "Bro", "Find", head = "Kunal"), "kunal"))
        assertEquals(0, benSearchRank(ben(1, "Bro"), "  "))
    }

    @Test
    fun sameRankKeepsTheListOrder() {
        val list = listOf(ben(3, "Ram", "B"), ben(2, "Ram", "A"), ben(1, "Ramesh"))
        assertEquals(listOf(3L, 2L, 1L), filterBenList(list, "ram").map { it.benId })
    }
}
