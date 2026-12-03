package org.piramalswasthya.stoptb.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import org.piramalswasthya.stoptb.model.dynamicEntity.CounsellingSyncRequest

@JsonClass(generateAdapter = true)
data class SendingRMNCHData(
    @Json(name = "houseHoldDetails")
    var houseHoldRegistrationData: List<HouseholdNetwork>? = null,

    @Json(name = "beneficiaryDetails")
    var benficieryRegistrationData: List<BenPost>? = null,

    @Json(name = "cBACDetails")
    var cbacData: List<CbacPost>? = null,

    @Json(name = "bornBirthDeatils")
    var birthDetails: List<BenRegKidNetwork>? = null,

    @Json(name = "counsellingDetails")
    var counsellingDetails: List<CounsellingSyncRequest>? = null,
)

// Field of the RMNCH upload request; the app always sends it null.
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
