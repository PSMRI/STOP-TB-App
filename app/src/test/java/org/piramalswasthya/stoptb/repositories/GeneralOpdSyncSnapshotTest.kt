package org.piramalswasthya.stoptb.repositories

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.database.converters.LocationEntityListConverter
import org.piramalswasthya.stoptb.database.converters.StringListConverter
import org.piramalswasthya.stoptb.model.GeneralOpdCache

class GeneralOpdSyncSnapshotTest {
    private val pushed = GeneralOpdCache(id = 1, benId = 42, visitDate = 100,
        submissionId = "submission", chiefComplaints = emptyList(),
        medications = emptyList(), chiefComplaintIds = emptyList())

    @Test fun emptyListsReadBackAsNullStillMatch() {
        val strings = StringListConverter()
        val stored = pushed.copy(
            chiefComplaints = strings.toList(strings.fromList(pushed.chiefComplaints)),
            medications = strings.toList(strings.fromList(pushed.medications)),
            chiefComplaintIds = LocationEntityListConverter.toIntList(
                LocationEntityListConverter.fromIntList(pushed.chiefComplaintIds))
        )
        assertFalse(stored == pushed)
        assertTrue(stored.matchesPushedSnapshot(pushed))
        assertTrue(pushed.matchesPushedSnapshot(stored))
    }

    @Test fun nonEmptyComplaintIdsRemainSignificant() {
        assertFalse(pushed.copy(chiefComplaintIds = listOf(1)).matchesPushedSnapshot(pushed))
    }

    @Test fun newerFormEditsAreNotAcknowledgedByAnOlderPush() {
        assertFalse(pushed.copy(notes = "new note").matchesPushedSnapshot(pushed))
        assertFalse(pushed.copy(medications = listOf("medicine")).matchesPushedSnapshot(pushed))
        assertFalse(pushed.copy(chiefComplaints = listOf("cough")).matchesPushedSnapshot(pushed))
    }

    @Test fun differentRecordsOrRevisionsDoNotMatch() {
        assertFalse(pushed.copy(benId = 43).matchesPushedSnapshot(pushed))
        assertFalse(pushed.copy(submissionId = "other").matchesPushedSnapshot(pushed))
        assertFalse(pushed.copy(visitDate = 101).matchesPushedSnapshot(pushed))
    }
}
