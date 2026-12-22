package org.piramalswasthya.stoptb.model

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import org.piramalswasthya.stoptb.configuration.FormDataModel
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.network.TBScreeningDTO

@Entity(
    tableName = "TB_SCREENING",
    foreignKeys = [ForeignKey(
        entity = BenRegCache::class,
        parentColumns = arrayOf("beneficiaryId"/* "householdId"*/),
        childColumns = arrayOf("benId" /*"hhId"*/),
        onUpdate = ForeignKey.CASCADE,
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(name = "ind_tbsn", value = ["benId"/* "hhId"*/]), Index(name = "ind_tbsn_sync", value = ["syncState"])]
)

data class TBScreeningCache(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val benId: Long,
    var visitDate: Long = System.currentTimeMillis(),
    var coughMoreThan2Weeks: Boolean? = null,
    var bloodInSputum: Boolean? = null,
    var feverMoreThan2Weeks: Boolean? = null,
    var lossOfWeight: Boolean? = null,
    var nightSweats: Boolean? = null,
    var historyOfTb: Boolean? = null,
    var takingAntiTBDrugs: Boolean? = null,
    var familySufferingFromTB: Boolean? = null,
    var riseOfFever: Boolean? = null,
    var lossOfAppetite: Boolean? = null,
    var chestPain: Boolean? = null,
    var shortnessOfBreath: Boolean? = null,
    var fatigue: Boolean? = null,
    var failureToGainWeightInChildren: Boolean? = null,
    var decreasedActivityOrPlayfulnessInChildren: Boolean? = null,
    var otherSymptoms: Boolean? = null,
    var otherSymptomsDetails: String? = null,
    // STOP-925: EPTB symptoms (English values, see EptbSymptoms), only when otherSymptoms = true.
    var eptbSymptoms: List<String>? = null,
    // STOP-904: time since TB treatment completion; only when historyOfTb = true.
    var tbTreatmentCompletionDuration: Int? = null,
    var tbTreatmentCompletionDurationUnit: String? = null,
    var age: Boolean? = null,
    var diabetic: Boolean? = null,
    var tobaccoUser: Boolean? = null,
    var bmi: Boolean? = null,
    var contactWithTBPatient: Boolean? = null,
    var historyOfTBInLastFiveYrs: Boolean? = null,
    var referralRequired: Boolean? = null,
    var referralFor: List<String>? = null,
    var referredForDigitalChestXray: Boolean? = null,
    var referredForSputumCollection: Boolean? = null,
    var sputumSampleSubmittedAt: String? = null,
    var recommendedForTruenatTest: Boolean? = null,
    var recommendedForLiquidCultureTest: Boolean? = null,
    var reasonForDenialForGettingTested: List<String>? = null,
    var latitude: Double? = null,
    var longitude: Double? = null,
    var address: String? = null,
    var familyContactScreeningRequired: Boolean? = null,
    var sympotomatic :String?=null,
    var asymptomatic  :String?=null,
    var recommandateTest  :String?=null,
    var keyPopulationRiskFactorIds: List<Int>? = null,
    var keyPopulationRiskFactors: List<String>? = null,
    var hivStatusId: Int? = null,
    var hivStatus: String? = null,
    var serverUpdatedDate: Long? = null,
    var syncState: SyncState = SyncState.UNSYNCED,
    // Server visit this screening belongs to; sent back on every re-send so the hub updates
    // that row instead of adding a new one. Null until the first save or pull returns it.
    var visitCode: Long? = null,
) : FormDataModel {
    fun toDTO(): TBScreeningDTO {
        return TBScreeningDTO(
            id = 0,
            benId = benId,
            visitDate = getDateTimeStringFromLong(visitDate),
            coughMoreThan2Weeks = coughMoreThan2Weeks,
            bloodInSputum = bloodInSputum,
            feverMoreThan2Weeks = feverMoreThan2Weeks,
            lossOfWeight = lossOfWeight,
            nightSweats = nightSweats,
            historyOfTb = historyOfTb,
            takingAntiTBDrugs = takingAntiTBDrugs,
            familySufferingFromTB = familySufferingFromTB,
            riseOfFever = riseOfFever,
            lossOfAppetite = lossOfAppetite,
            otherSymptomsDetails = otherSymptomsDetails,
            age = age,
            diabetic = diabetic,
            tobaccoUser = tobaccoUser,
            bmi = bmi,
            contactWithTBPatient = contactWithTBPatient,
            historyOfTBInLastFiveYrs = historyOfTBInLastFiveYrs,
            referredForDigitalChestXray = referredForDigitalChestXray,
            referredForSputumCollection = referredForSputumCollection,
            sputumSampleSubmittedAt = sputumSampleSubmittedAt,
            recommendedForTruenatTest = recommendedForTruenatTest,
            recommendedForLiquidCultureTest = recommendedForLiquidCultureTest,
            reasonForDenialForGettingTested = reasonForDenialForGettingTested,
            latitude = latitude,
            longitude = longitude,
            address = address,
            familyContactScreeningRequired = familyContactScreeningRequired,
            sympotomatic = sympotomatic,
            asymptomatic = asymptomatic,
            recommandateTest = recommandateTest,

        )
    }
}

data class BenWithTbScreeningCache(
    @Embedded
    val ben: BenBasicCache,
    @Relation(
        parentColumn = "benId", entityColumn = "benId"
    )
    val tb: TBScreeningCache?,

    ) {
    fun asTbScreeningDomainModel(): BenWithTbScreeningDomain {
        return BenWithTbScreeningDomain(
            ben = ben.asBasicDomainModel(),
            tb = tb
        )
    }
}

data class BenWithTbScreeningDomain(
    val ben: BenBasicDomain,
    val tb: TBScreeningCache?
)
