package org.piramalswasthya.stoptb.database.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenSearchOwnNameTest {

    @Test
    fun ownNameQueryUsesOnlyTheNameColumn() {
        assertEquals("name:raj*", BenSearchSql.toOwnNameFtsQuery(" Raj "))
        assertEquals("name:raj* name:kum*", BenSearchSql.toOwnNameFtsQuery("raj kum"))
        assertEquals("", BenSearchSql.toOwnNameFtsQuery("98765 000"))
        assertEquals("", BenSearchSql.toOwnNameFtsQuery("  "))
    }

    @Test
    fun relativeNameMatchIsNotAnOwnNameMatch() {
        assertTrue(BenSearchSql.matchesOwnName("raj", "RAJ", "KUMAR"))
        assertTrue(BenSearchSql.matchesOwnName("raj", "RAJU", "KUMAR"))
        assertTrue(BenSearchSql.matchesOwnName("kum raj", "Raju", "Kumar"))
        // Rita matched "raj" through her husband Rajesh.
        assertFalse(BenSearchSql.matchesOwnName("raj", "RITA", "KUMAR"))
        // Only the start of a word counts, as in the search index.
        assertFalse(BenSearchSql.matchesOwnName("raj", "Neeraj", null))
    }

    @Test
    fun numberSearchCountsAsOwn() {
        assertTrue(BenSearchSql.matchesOwnName("9800003287", "RITA", "KUMAR"))
    }
}
