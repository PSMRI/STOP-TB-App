package org.piramalswasthya.stoptb.repositories

import org.piramalswasthya.stoptb.model.GeneralOpdCache

/** Room's list converters can read an empty list back as null. */
internal fun GeneralOpdCache.matchesPushedSnapshot(pushed: GeneralOpdCache): Boolean {
    fun GeneralOpdCache.normalized() = copy(
        chiefComplaints = chiefComplaints.orEmpty(),
        medications = medications.orEmpty(),
        chiefComplaintIds = chiefComplaintIds.orEmpty()
    )
    return normalized() == pushed.normalized()
}
