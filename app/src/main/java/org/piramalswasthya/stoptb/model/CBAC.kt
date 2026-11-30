package org.piramalswasthya.stoptb.model

import android.content.res.Resources
import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.database.room.SyncState
import java.text.SimpleDateFormat
import java.util.Locale

@Entity(
    tableName = "CBAC",
    foreignKeys = [ForeignKey(
        entity = BenRegCache::class,
        parentColumns = arrayOf("beneficiaryId"/* "householdId"*/),
        childColumns = arrayOf("benId"/* "hhId"*/),
        onUpdate = ForeignKey.CASCADE,
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index(name = "ind_cbac", value = ["benId"/* "hhId"*/]), Index(name = "ind_cbac_sync", value = ["syncState"])]
)
data class CbacCache(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val benId: Long,

//    val hhId: Long,
    @ColumnInfo(index = true)
    val ashaId: Int,
//    var gender : Gender?,
    var fillDate: Long = 0,
    var cbac_age_posi: Int = 0,
    var cbac_smoke_posi: Int = 0,
    var cbac_alcohol_posi: Int = 0,
    var cbac_waist_posi: Int = 0,
    var cbac_pa_posi: Int = 0,
    var cbac_familyhistory_posi: Int = 0,
    var total_score: Int = 0,
    var cbac_sufferingtb_pos: Int = 0,
    var cbac_antitbdrugs_pos: Int = 0,
    var cbac_tbhistory_pos: Int = 0,
    var cbac_sortnesofbirth_pos: Int = 0,
    var cbac_coughing_pos: Int = 0,
    var cbac_bloodsputum_pos: Int = 0,
    var cbac_fivermore_pos: Int = 0,
    var cbac_loseofweight_pos: Int = 0,
    var cbac_nightsweats_pos: Int = 0,
    var cbac_historyoffits_pos: Int = 0,
    var cbac_difficultyinmouth_pos: Int = 0,
    var cbac_uicers_pos: Int = 0,
    var cbac_toneofvoice_pos: Int = 0,
    var cbac_lumpinbreast_pos: Int = 0,
    var cbac_blooddischage_pos: Int = 0,
    var cbac_changeinbreast_pos: Int = 0,
    var cbac_bleedingbtwnperiods_pos: Int = 0,
    var cbac_bleedingaftermenopause_pos: Int = 0,
    var cbac_bleedingafterintercourse_pos: Int = 0,
    var cbac_foulveginaldischarge_pos: Int = 0,
    //Extras
    var cbac_cloudy_posi: Int = 0,
    var cbac_diffreading_posi: Int = 0,
    var cbac_pain_ineyes_posi: Int = 0,
    var cbac_diff_inhearing_posi: Int = 0,
    var cbac_redness_ineyes_posi: Int = 0,
    var cbac_growth_in_mouth_posi: Int = 0,
    var cbac_white_or_red_patch_posi: Int = 0,
    var cbac_Pain_while_chewing_posi: Int = 0,
    var cbac_hyper_pigmented_patch_posi: Int = 0,
    var cbac_any_thickend_skin_posi: Int = 0,
    var cbac_nodules_on_skin_posi: Int = 0,
    var cbac_numbness_on_palm_posi: Int = 0,
    var cbac_clawing_of_fingers_posi: Int = 0,
    var cbac_tingling_palm_posi: Int = 0,
    var cbac_tingling_or_numbness_posi: Int = 0,
    var cbac_inability_close_eyelid_posi: Int = 0,
    var cbac_diff_holding_obj_posi: Int = 0,
    var cbac_weekness_in_feet_posi: Int = 0,
    var cbac_fuel_used_posi: Int = 0,
    var cbac_occupational_exposure_posi: Int = 0,

    var cbac_feeling_unsteady_posi: Int = 0,
    var cbac_suffer_physical_disability_posi: Int = 0,
    var cbac_needing_help_posi: Int = 0,
    var cbac_forgetting_names_posi: Int = 0,

    var cbac_little_interest_posi: Int = 0,
    var cbac_feeling_down_posi: Int = 0,

    var cbac_little_interest_score: Int = 0,
    var cbac_feeling_down_score: Int = 0,

    var cbac_referpatient_mo: String? = null,
    var cbac_tracing_all_fm: String? = null,
    var cbac_sputemcollection: String? = null,
    var serverUpdatedStatus: Int = 0,
    var createdBy: String? = null,
    var createdDate: Long = 0L,
    var ProviderServiceMapID: Int = 0,
    var VanID: Int = 0,
    var Processed: String? = null,
    var Countyid: Int = 0,
    var stateid: Int = 0,
    var districtid: Int = 0,
    var districtname: String? = null,
    var villageid: Int = 0,
    var cbac_reg_id: Long = 0,
    var hrp_suspected: Boolean? = null,
    var suspected_hrp: String? = null,
    var confirmed_hrp: String? = null,
    var ncd_suspected: String? = null,
    var suspected_ncd: String? = null,
    var ncd_confirmed: Boolean? = null,
    var confirmed_ncd: String? = null,
    var suspected_tb: String? = null,
    var confirmed_tb: String? = null,
    var suspected_ncd_diseases: String? = null,
    var confirmed_ncd_diseases: String? = null,
    var diagnosis_status: String? = null,
    var isReffered: Boolean? = false,
    var syncState: SyncState


) {


    fun asDomainModel(resources: Resources): CbacDomain {
        return CbacDomain(
            cbacId = this.id,
            date = "${resources.getString(R.string.filled_on)}${getCbacCreatedDateFromLong(this.fillDate)}",
            syncState = this.syncState
        )
    }

    companion object {
        private val dateFormat = SimpleDateFormat("EEE, MMM dd yyyy", Locale.ENGLISH)

        private fun getCbacCreatedDateFromLong(long: Long): String {
            return dateFormat.format(long)
        }
    }
}

data class CbacDomain(
    val cbacId: Int,
    val date: String,
    val syncState: SyncState
)

@JsonClass(generateAdapter = true)
data class CbacPost(
    val id: Int = 1,
    val houseoldId: Long,
    val beneficiaryId: Long,
    val ashaid: Int,
    val filledDate: String,
    @Json(name = "cbacAge")
    val cbac_age: String,
    @Json(name = "cbacAgePosi")
    val cbac_age_posi: Int,
    @Json(name = "cbacSmoke")
    val cbac_smoke: String,
    @Json(name = "cbacSmokePosi")
    val cbac_smoke_posi: Int,
    @Json(name = "cbacAlcohol")
    val cbac_alcohol: String,
    @Json(name = "cbacAlcoholPosi")
    val cbac_alcohol_posi: Int,
    @Json(name = "cbacWaist")
    val cbac_waist: String,
    @Json(name = "cbacWaistPosi")
    val cbac_waist_posi: Int,
    @Json(name = "cbacPa")
    val cbac_pa: String,
    @Json(name = "cbacPaPosi")
    val cbac_pa_posi: Int,
    @Json(name = "cbacFamilyhistory")
    val cbac_familyhistory: String,
    @Json(name = "cbacFamilyhistoryPosi")
    val cbac_familyhistory_posi: Int,
    @Json(name = "totalScore")
    val total_score: Int,
    @Json(name = "cbacSufferingtb")
    val cbac_sufferingtb: String,
    @Json(name = "cbacSufferingtbPos")
    val cbac_sufferingtb_pos: Int,
    @Json(name = "cbacAntitbdrugs")
    val cbac_antitbdrugs: String,
    @Json(name = "cbacAntitbdrugsPos")
    val cbac_antitbdrugs_pos: Int,
    @Json(name = "cbacTbhistory")
    val cbac_tbhistory: String,
    @Json(name = "cbacTbhistoryPos")
    val cbac_tbhistory_pos: Int,
    @Json(name = "cbacSortnesofbirth")
    val cbac_sortnesofbirth: String,
    @Json(name = "cbacSortnesofbirthPos")
    val cbac_sortnesofbirth_pos: Int,
    @Json(name = "cbacCoughing")
    val cbac_coughing: String,
    @Json(name = "cbacCoughingPos")
    val cbac_coughing_pos: Int,
    @Json(name = "cbacBloodsputum")
    val cbac_bloodsputum: String,
    @Json(name = "cbacBloodsputumPos")
    val cbac_bloodsputum_pos: Int,
    @Json(name = "cbacFivermore")
    val cbac_fivermore: String,
    @Json(name = "cbacFivermorePos")
    val cbac_fivermore_pos: Int,
    @Json(name = "cbacLoseofweight")
    val cbac_loseofweight: String,
    @Json(name = "cbacLoseofweightPos")
    val cbac_loseofweight_pos: Int,
    @Json(name = "cbacNightsweats")
    val cbac_nightsweats: String,
    @Json(name = "cbacNightsweatsPos")
    val cbac_nightsweats_pos: Int,
    @Json(name = "cbacHistoryoffits")
    val cbac_historyoffits: String,
    @Json(name = "cbacHistoryoffitsPos")
    val cbac_historyoffits_pos: Int,
    @Json(name = "cbacDifficultyinmouth")
    val cbac_difficultyinmouth: String,
    @Json(name = "cbacDifficultyinmouthPos")
    val cbac_difficultyinmouth_pos: Int,
    @Json(name = "cbacUicers")
    val cbac_uicers: String,
    @Json(name = "cbacUicersPos")
    val cbac_uicers_pos: Int,
    @Json(name = "cbacToneofvoice")
    val cbac_toneofvoice: String,
    @Json(name = "cbacToneofvoicePos")
    val cbac_toneofvoice_pos: Int,
    @Json(name = "cbacLumpinbreast")
    val cbac_lumpinbreast: String,
    @Json(name = "cbacLumpinbreastPos")
    val cbac_lumpinbreast_pos: Int,
    @Json(name = "cbacBlooddischage")
    val cbac_blooddischage: String,
    @Json(name = "cbacBlooddischagePos")
    val cbac_blooddischage_pos: Int,
    @Json(name = "cbacChangeinbreast")
    val cbac_changeinbreast: String,
    @Json(name = "cbacChangeinbreastPos")
    val cbac_changeinbreast_pos: Int,
    @Json(name = "cbacBleedingbtwnperiods")
    val cbac_bleedingbtwnperiods: String,
    @Json(name = "cbacBleedingbtwnperiodsPos")
    val cbac_bleedingbtwnperiods_pos: Int,
    @Json(name = "cbacBleedingaftermenopause")
    val cbac_bleedingaftermenopause: String,
    @Json(name = "cbacBleedingaftermenopausePos")
    val cbac_bleedingaftermenopause_pos: Int,
    @Json(name = "cbacBleedingafterintercourse")
    val cbac_bleedingafterintercourse: String,
    @Json(name = "cbacBleedingafterintercoursePos")
    val cbac_bleedingafterintercourse_pos: Int,
    @Json(name = "cbacFoulveginaldischarge")
    val cbac_foulveginaldischarge: String,
    @Json(name = "cbacFoulveginaldischargePos")
    val cbac_foulveginaldischarge_pos: Int,
    @Json(name = "cbacReferpatientMo")
    val cbac_referpatient_mo: String,
    @Json(name = "cbacTracingAllFm")
    val cbac_tracing_all_fm: String,
    @Json(name = "cbacSputemcollection")
    val cbac_sputemcollection: String,

    val serverUpdatedStatus: Int,

    val createdBy: String,

    val createdDate: String,
    @Json(name = "providerServiceMapId")
    val ProviderServiceMapID: Int,
    @Json(name = "vanId")
    val VanID: Int,
    @Json(name = "processed")
    val Processed: String,
    @Json(name = "countryid")
    val Countyid: Int,
    val stateid: Int,
    val districtid: Int,
    val districtname: String?,
    val villageid: Int,

    val hrp_suspected: Boolean,
    @Json(name = "suspectedHrp")
    val suspected_hrp: String,
    val ncd_suspected: String,
    @Json(name = "suspectedNcd")
    val suspected_ncd: String,
    @Json(name = "suspectedTb")
    val suspected_tb: String,
    @Json(name = "suspectedNcdDiseases")
    val suspected_ncd_diseases: String,
    @Json(name = "BeneficiaryRegId")
    val cbac_reg_id: Long,

    val ncd_suspected_cancer: Boolean,

    val ncd_suspected_hypertension: Boolean,

    val ncd_suspected_breastCancer: Boolean,

    val ncd_suspected_diabettis: Boolean,

    val ncd_confirmed: Boolean,
    @Json(name = "confirmedNcd")
    val confirmed_ncd: String,
    @Json(name = "confirmedHrp")
    val confirmed_hrp: String?,
    @Json(name = "confirmedTb")
    val confirmed_tb: String?,
    val suspected_confirmed_tb: Boolean,
    @Json(name = "confirmedNcdDiseases")
    val confirmed_ncd_diseases: String?,
    @Json(name = "diagnosisStatus")
    val diagnosis_status: String?,
    @Json(name = "cbacGrowthInMouth")
    val cbac_growth_in_mouth: String,
    @Json(name = "cbacGrowthInMouthPosi")
    val cbac_growth_in_mouth_posi: Int,
    @Json(name = "cbacWhiteOrRedPatch")
    val cbac_white_or_red_patch: String,
    @Json(name = "cbacWhiteOrRedPatchPosi")
    val cbac_white_or_red_patch_posi: Int,
    @Json(name = "cbacPainWhileChewing")
    val cbac_Pain_while_chewing: String,
    @Json(name = "cbacPainWhileChewingPosi")
    val cbac_Pain_while_chewing_posi: Int,
    @Json(name = "cbacHyperPigmentedPatch")
    val cbac_hyper_pigmented_patch: String,
    @Json(name = "cbacHyperPigmentedPatchPosi")
    val cbac_hyper_pigmented_patch_posi: Int,
    @Json(name = "cbacAnyThickendSkin")
    val cbac_any_thickend_skin: String,
    @Json(name = "cbacAnyThickendSkinPosi")
    val cbac_any_thickend_skin_posi: Int,
    @Json(name = "cbacNodulesOnSkin")
    val cbac_nodules_on_skin: String,
    @Json(name = "cbacNodulesOnSkinPosi")
    val cbac_nodules_on_skin_posi: Int,
    @Json(name = "cbacNumbnessOnPalm")
    val cbac_numbness_on_palm: String,
    @Json(name = "cbacNumbnessOnPalmPosi")
    val cbac_numbness_on_palm_posi: Int,
    @Json(name = "cbacTinglingPalm")
    val cbac_rec_tingling: String,
    @Json(name = "cbacTinglingPalmPosi")
    val cbac_rec_tingling_posi: Int,

    @Json(name = "cbacClawingOfFingers")
    val cbac_clawing_of_fingers: String,
    @Json(name = "cbacClawingOfFingersPosi")
    val cbac_clawing_of_fingers_posi: Int,
    @Json(name = "cbacTinglingOrNumbness")
    val cbac_tingling_or_numbness: String,
    @Json(name = "cbacTinglingOrNumbnessPosi")
    val cbac_tingling_or_numbness_posi: Int,
    @Json(name = "cbacCloudy")
    val cbac_cloudy: String,
    @Json(name = "cbacCloudyPosi")
    val cbac_cloudy_posi: Int,
    @Json(name = "cbacDiffreading")
    val cbac_diffreading: String,
    @Json(name = "cbacDiffreadingPosi")
    val cbac_diffreading_posi: Int,
    @Json(name = "cbacPainIneyes")
    val cbac_pain_ineyes: String,
    @Json(name = "cbacPainIneyesPosi")
    val cbac_pain_ineyes_posi: Int,
    @Json(name = "cbacRednessIneyes")
    val cbac_redness_ineyes: String,
    @Json(name = "cbacRednessIneyesPosi")
    val cbac_redness_ineyes_posi: Int,
    @Json(name = "cbacDiffInhearing")
    val cbac_diff_inhearing: String,
    @Json(name = "cbacDiffInhearingPosi")
    val cbac_diff_inhearing_posi: Int,
    @Json(name = "cbacInabilityCloseEyelid")
    val cbac_inability_close_eyelid: String,
    @Json(name = "cbacInabilityCloseEyelidPosi")
    val cbac_inability_close_eyelid_posi: Int,
    @Json(name = "cbacDiffHoldingObj")
    val cbac_diff_holding_obj: String,
    @Json(name = "cbacDiffHoldingObjPosi")
    val cbac_diff_holding_obj_posi: Int,
    @Json(name = "cbacWeeknessInFeet")
    val cbac_weekness_in_feet: String,
    @Json(name = "cbacWeeknessInFeetPosi")
    val cbac_weekness_in_feet_posi: Int,
    @Json(name = "cbacFeelingUnsteady")
    val cbac_feeling_unsteady: String,
    @Json(name = "cbacFeelingUnsteadyPosi")
    val cbac_feeling_unsteady_posi: Int,
    @Json(name = "cbacSufferPhysicalDisability")
    val cbac_suffer_physical_disability: String,
    @Json(name = "cbacSufferPhysicalDisabilityPosi")
    val cbac_suffer_physical_disability_posi: Int,
    @Json(name = "cbacNeedingHelp")
    val cbac_needing_help: String,
    @Json(name = "cbacNeedingHelpPosi")
    val cbac_needing_help_posi: Int,
    @Json(name = "cbacForgettingNames")
    val cbac_forgetting_names: String,
    @Json(name = "cbacForgettingNamesPosi")
    val cbac_forgetting_names_posi: Int,
    @Json(name = "cbacFuelUsed")
    val cbac_fuel_used: String,
    @Json(name = "cbacFuelUsedPosi")
    val cbac_fuel_used_posi: Int,
    @Json(name = "cbacOccupationalExposure")
    val cbac_occupational_exposure: String,
    @Json(name = "cbacOccupationalExposurePosi")
    val cbac_occupational_exposure_posi: Int,
    @Json(name = "cbacLittleInterest")
    val cbac_little_interest: String,
    @Json(name = "cbacLittleInterestPosi")
    val cbac_little_interest_posi: Int,
    @Json(name = "cbacFeelingDown")
    val cbac_feeling_down: String,
    @Json(name = "cbacFeelingDownPosi")
    val cbac_feeling_down_posi: Int,
    @Json(name = "cbacLittleInterestScore")
    val cbac_little_interest_score: Int,
    @Json(name = "cbacFeelingDownScore")
    val cbac_feeling_down_score: Int,


    )



data class BenWithCbacCache(
//    @ColumnInfo(name = "benId")
    @Embedded
    val ben: BenBasicCache,
    @Relation(
        parentColumn = "benId", entityColumn = "benId", entity = CbacCache::class
    )
    val savedCbacRecords: List<CbacCache>
) {

    fun asDomainModel(): BenWithCbacDomain {
        return BenWithCbacDomain(
            ben.asBasicDomainModel(), savedCbacRecords
        )
    }
}


data class BenWithCbacAndReferalCache(
    @Embedded val referral: ReferalCache,
    @Relation(
        parentColumn = "benId",
        entityColumn = "benId"
    )
    val cbacList: List<CbacCache>,
    @Relation(
        parentColumn = "benId",
        entityColumn = "benId"
    )
    val ben: BenBasicCache

) {
    fun asDomainModel(): BenWithCbacReferDomain {
        return BenWithCbacReferDomain(
            ben.asBasicDomainModel(), cbacList,referral
        )
    }
}

data class BenWithCbacReferDomain(
    val ben: BenBasicDomain,
    val savedCbacRecords: List<CbacCache>,
    val referalCac : ReferalCache,
    val allSynced: SyncState? = if (savedCbacRecords.isEmpty()) null else
        if (savedCbacRecords.map { it.syncState }
                .all { it == SyncState.SYNCED }) SyncState.SYNCED else SyncState.UNSYNCED
)

data class BenWithCbacDomain(
//    @ColumnInfo(name = "benId")
    val ben: BenBasicDomain,
    val savedCbacRecords: List<CbacCache>,
    val allSynced: SyncState? = if (savedCbacRecords.isEmpty()) null else
        if (savedCbacRecords.map { it.syncState }
                .all { it == SyncState.SYNCED }) SyncState.SYNCED else SyncState.UNSYNCED
)
