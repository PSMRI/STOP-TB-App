package org.piramalswasthya.stoptb.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import org.piramalswasthya.stoptb.configuration.FormDataModel
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.network.GeneralOpdDTO

/** General OPD "Drug Status" values, as stored and synced (English, in the order shown). */
object GeneralOpdDrugStatus {
    const val GIVEN = "Drug Given"
    const val REJECTED = "Drug Rejected by Beneficiary"
    const val NOT_AVAILABLE = "Drug Not Available"
}

@Entity(
    tableName = "GENERAL_OPD",
    foreignKeys = [ForeignKey(
        entity = BenRegCache::class,
        parentColumns = ["beneficiaryId"],
        childColumns = ["benId"],
        onUpdate = ForeignKey.CASCADE,
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(name = "ind_general_opd_ben", value = ["benId"]), Index(name = "ind_general_opd_sync", value = ["syncState"]),
        Index(value = ["submissionId"], unique = true)]
)
data class GeneralOpdCache(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val benId: Long,
    var visitDate: Long = System.currentTimeMillis(),
    var chiefComplaints: List<String>? = null,
    var medications: List<String>? = null,
    var dosage: String? = null,
    var frequency: String? = null,
    var duration: String? = null,
    var notes: String? = null,
    var serverUpdatedDate: Long? = null,
    var syncState: SyncState = SyncState.UNSYNCED,
    val submissionId: String? = null,
    val chiefComplaintIds: List<Int>? = null,
    /** English value from [GeneralOpdDrugStatus]; null on records saved before it existed. */
    var drugStatus: String? = null
) : FormDataModel {
    fun toDTO(): GeneralOpdDTO = GeneralOpdDTO(
        id = id.toLong(),
        benId = benId,
        visitDate = getDateTimeStringFromLong(visitDate),
        chiefComplaints = chiefComplaints,
        medications = medications,
        dosage = dosage,
        frequency = frequency,
        duration = duration,
        notes = notes
    )
}
