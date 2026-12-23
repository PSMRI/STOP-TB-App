package org.piramalswasthya.stoptb.network

import android.os.Parcelable
import com.google.gson.annotations.SerializedName
import com.squareup.moshi.JsonClass
import kotlinx.parcelize.Parcelize
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.model.ABHAModel
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.TBConfirmedTreatmentCache
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.getDateTimeStringFromLong
import org.piramalswasthya.stoptb.utils.KeyUtils
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Locale
import org.piramalswasthya.stoptb.utils.ServerDateParser

////////////////////---------TMC------------//////////////////////

@JsonClass(generateAdapter = true)
data class TmcAuthUserRequest(
    val userName: String, val password: String,
    val authKey: String = "", val doLogout: Boolean = true
)

@JsonClass(generateAdapter = true)
data class TmcRefreshTokenRequest(val refreshToken: String)

@JsonClass(generateAdapter = true)
data class GetDataPaginatedRequest(
    val ashaId: Int,
    val pageNo: Int,
    val fromDate: String,
    val toDate: String,
    val providerServiceMapID: Int? = null,
    val villageID: Int? = null
)
@JsonClass(generateAdapter = true)
data class GetDataPaginatedRequests(
    val providerServiceMapID: Int,
    val villageID: Int,
    val pageNo: Int,
)

@JsonClass(generateAdapter = true)
data class GetMissingDataBenResponse(
    val status: String? = null,
    val message: String? = null,
    val data: List<MissingDataBenDto>? = null,
    val pagination: PaginationDto? = null
)

@JsonClass(generateAdapter = true)
data class MissingDataBenDto(
    val beneficiaryId: Long,
    val isUpdated: Boolean = false,
    val reason: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class PaginationDto(
    val page: Int = 0,
    val size: Int = 10,
    val totalElements: Int = 0,
    val totalPages: Int = 0,
    val hasNext: Boolean = false
)

@JsonClass(generateAdapter = true)
data class UpdateNikshaySyncStatusRequest(
    val beneficiaryId: Long,
    val isUpdated: Boolean
)

@JsonClass(generateAdapter = true)
data class UpdateNikshaySyncStatusResponse(
    val status: String?,
    val message: String?,
    val data: NikshayUpdateData?
)

@JsonClass(generateAdapter = true)
data class NikshayUpdateData(
    val beneficiaryId: Long,
    val isUpdated: Boolean,
    val recordsUpdated: Int
)

data class ValidateOtpRequest(val otp: Int, val mobNo: String)
data class sendOtpRequest(val mobNo: String)

@JsonClass(generateAdapter = true)
data class BenResponse(
    val benId: String, val benRegId: Long,
    val abhaDetails: List<BenAbhaResponse>?, val toDate: String
)

@JsonClass(generateAdapter = true)
data class BenHealthDetails(
    val benHealthID: Int, val healthIdNumber: String,
    val beneficiaryRegID: Long, val healthId: String, val isNewAbha: Boolean
)

@JsonClass(generateAdapter = true)
data class BenAbhaResponse(
    val BeneficiaryRegID: Long, val HealthID: String, val HealthIDNumber: String,
    val AuthenticationMode: String?, val CreatedDate: String?
)

///////////////-------------Abha id-------------/////////////////

@JsonClass(generateAdapter = true)
data class AbhaTokenRequest(
    val clientId: String = KeyUtils.abhaClientID(),
    val clientSecret: String = KeyUtils.abhaClientSecret(),
    val grantType: String = "client_credentials"
)

@JsonClass(generateAdapter = true)
data class AbhaTokenResponse(
    val accessToken: String, val expiresIn: Int, val refreshExpiresIn: Int,
    val refreshToken: String, val tokenType: String
)

@JsonClass(generateAdapter = true)
data class AbhaGenerateAadhaarOtpRequest(
    val txnId: String, val scope: List<String>, val loginHint: String,
    var loginId: String, var otpSystem: String
)

@JsonClass(generateAdapter = true)
data class AadhaarVerifyBioRequest(var aadhaar: String, var bioType: String, var pid: String)

@JsonClass(generateAdapter = true)
data class AbhaGenerateAadhaarOtpResponse(val txnId: String)

@JsonClass(generateAdapter = true)
data class AbhaGenerateAadhaarOtpResponseV2(val txnId: String, val mobileNumber: String, val message: String)

@JsonClass(generateAdapter = true)
data class SendOtpResponse(
    val data: Data, val statusCode: Long, val errorMessage: String, val status: String
)

data class Data(val response: String)

@JsonClass(generateAdapter = true)
data class ValidateOtpResponse(
    val data: ResponseOtp, val statusCode: Long, val errorMessage: String, val status: String
)

data class ResponseOtp(val userName: String, val userId: String)

@JsonClass(generateAdapter = true)
data class AbhaResendAadhaarOtpRequest(val txnId: String)

@JsonClass(generateAdapter = true)
data class AbhaVerifyAadhaarOtpRequest(val authData: AuthData, val consent: Consent)

@JsonClass(generateAdapter = true)
data class SearchAbhaRequest(val scope: List<String>, var mobile: String)

@JsonClass(generateAdapter = true)
data class SearchAbhaResponse(val txnId: String, val ABHA: List<Abha>)

@JsonClass(generateAdapter = true)
data class Abha(val index: Int, val ABHANumber: String, val name: String, val gender: String)

@JsonClass(generateAdapter = true)
data class LoginGenerateOtpRequest(
    val scope: List<String>, val loginHint: String,
    var loginId: String, val otpSystem: String, val txnId: String
)

@JsonClass(generateAdapter = true)
data class LoginGenerateOtpResponse(val txnId: String, val message: String)

@JsonClass(generateAdapter = true)
data class LoginVerifyOtpRequest(val scope: List<String>, val authData: AuthData3)

@JsonClass(generateAdapter = true)
data class AuthData3(val authMethods: List<String>, val otp: Otp3)

@JsonClass(generateAdapter = true)
data class Otp3(val txnId: String, var otpValue: String)

@JsonClass(generateAdapter = true)
data class LoginVerifyOtpResponse(
    val txnId: String, val authResult: String, val message: String,
    val token: String, val expiresIn: Long, val refreshToken: String,
    val refreshExpiresIn: Long, val accounts: List<Accounts>
)

@JsonClass(generateAdapter = true)
data class Accounts(
    val ABHANumber: String, val preferredAbhaAddress: String, val name: String,
    val status: String, val profilePhoto: String, val mobileVerified: Boolean
)

@JsonClass(generateAdapter = true)
data class AuthData(val authMethods: List<String>, val otp: Otp)

@JsonClass(generateAdapter = true)
data class Consent(val code: String, val version: String)

@JsonClass(generateAdapter = true)
data class Otp(var timeStamp: String, val txnId: String, var otpValue: String, var mobile: String)

@Parcelize
@JsonClass(generateAdapter = true)
data class AbhaVerifyAadhaarOtpResponse(
    val message: String = "", val txnId: String = "",
    val tokens: Tokens = Tokens(), val ABHAProfile: ABHAProfile = ABHAProfile(), val isNew: Boolean = false
) : Parcelable

@Parcelize
@JsonClass(generateAdapter = true)
data class Tokens(
    val token: String = "", val expiresIn: Int = 0,
    val refreshToken: String = "", val refreshExpiresIn: Int = 0
) : Parcelable
 
@Parcelize
@JsonClass(generateAdapter = true)
data class ABHAProfile(
    val firstName: String = "", val middleName: String = "", val lastName: String = "",
    val dob: String = "", val gender: String = "", val photo: String = "",
    val mobile: String? = "", val email: String? = "", val phrAddress: List<String>? = listOf(),
    val address: String = "", val districtCode: String = "", val stateCode: String = "",
    val pinCode: String = "", val abhaType: String = "", val stateName: String = "",
    val districtName: String = "", val ABHANumber: String = "", val abhaStatus: String = ""
) : Parcelable

@JsonClass(generateAdapter = true)
data class AbhaGenerateMobileOtpRequest(val mobile: String, val txnId: String)

@JsonClass(generateAdapter = true)
data class AbhaGenerateMobileOtpResponse(val txnId: String)

data class AbhaCheckAndGenerateMobileOtpResponse(val mobileLinked: Boolean, val txnId: String)

@JsonClass(generateAdapter = true)
data class AbhaVerifyMobileOtpRequest(val scope: List<String>, val authData: AuthData2)

@JsonClass(generateAdapter = true)
data class AuthData2(val authMethods: List<String>, val otp: Otp2)

@JsonClass(generateAdapter = true)
data class Otp2(var timeStamp: String, val txnId: String, var otpValue: String)

@JsonClass(generateAdapter = true)
data class AbhaVerifyMobileOtpResponse(val txnId: String)

@JsonClass(generateAdapter = true)
data class AbhaPublicCertificateResponse(val publicKey: String, val encryptionAlgorithm: String)

@JsonClass(generateAdapter = true)
data class StateCodeResponse(val code: String, val name: String, val districts: List<DistrictCodeResponse>?)

@JsonClass(generateAdapter = true)
data class DistrictCodeResponse(val code: String, val name: String)

@JsonClass(generateAdapter = true)
data class CreateAbhaIdGovRequest(
    val aadharNumber: Long, val benefitName: String, val consentHealthId: Boolean,
    val dateOfBirth: String, val gender: String, val name: String,
    val stateCode: Int, val districtCode: Int
)

@JsonClass(generateAdapter = true)
data class CreateAbhaIdRequest(
    val email: String?, val firstName: String?, val healthId: String?,
    val lastName: String?, val middleName: String?, val password: String?,
    val profilePhoto: String?, val txnId: String
)

@JsonClass(generateAdapter = true)
data class CreateHIDResponse(
    val hID: Long, val healthIdNumber: String?, val name: String?, val gender: String?,
    val yearOfBirth: String?, val monthOfBirth: String?, val dayOfBirth: String?,
    val firstName: String?, val healthId: String?, val lastName: String?,
    val middleName: String?, val stateCode: String?, val districtCode: String?,
    val stateName: String?, val districtName: String?, val email: String?,
    val kycPhoto: String?, val mobile: String?, val authMethod: String?,
    val authMethods: Array<String>?, val deleted: Boolean, val processed: String?,
    val createdBy: String?, val txnId: String?
)

@JsonClass(generateAdapter = true)
data class CreateAbhaIdResponse(
    val token: String, val refreshToken: String, val healthIdNumber: String,
    val name: String, val gender: String, val yearOfBirth: String,
    val monthOfBirth: String, val dayOfBirth: String, val firstName: String,
    val healthId: String?, val lastName: String, val middleName: String,
    val stateCode: String, val districtCode: String, val stateName: String,
    val districtName: String, val email: String?, val kycPhoto: String?,
    val profilePhoto: String, val mobile: String, val authMethods: Array<String>,
    val pincode: String?, val tags: Map<String, String>?, val alreadyExists: String,
    val new: Boolean, var txnId: String
)

@JsonClass(generateAdapter = true)
data class GenerateOtpHid(val authMethod: String?, val healthId: String?, val healthIdNumber: String?)

@JsonClass(generateAdapter = true)
data class ValidateOtpHid(val otp: String?, val txnId: String?, val authMethod: String?)

@JsonClass(generateAdapter = true)
data class GetBenHealthIdRequest(val beneficiaryRegID: Long?, val beneficiaryID: Long?)

@JsonClass(generateAdapter = true)
data class CreateHealthIdRequest(
    val otp: String?, val txnId: String?, val address: String?, val dayOfBirth: String?,
    val email: String?, val profilePhoto: String?, val password: String?,
    val healthId: String?, val healthIdNumber: String?, val firstName: String?,
    val gender: String?, val lastName: String?, val middleName: String?,
    val monthOfBirth: String?, val name: String?, val pincode: Int?,
    val yearOfBirth: String?, val providerServiceMapID: Int?, val createdBy: String?
)

@JsonClass(generateAdapter = true)
data class MapHIDtoBeneficiary(
    val beneficiaryRegID: Long?, val beneficiaryID: Long?, val healthId: String?,
    val healthIdNumber: String?, var providerServiceMapId: Int?, var createdBy: String?,
    var message: String?, var txnId: String?, var ABHAProfile: ABHAProfile?, var isNew: Boolean?
)

@JsonClass(generateAdapter = true)
data class AddHealthIdRecord(
    val healthId: String?, val healthIdNumber: String?, var providerServiceMapId: Int?,
    var createdBy: String?, var message: String?, var txnId: String?,
    var ABHAProfile: ABHAProfile?, var isNew: Boolean?
)

data class StopTbVillageRequest(val providerServiceMapID: Int, val villageID: Int)

/** STOP-TB changes feed: token null starts a full download; types are the records the app applies. */
data class SyncChangesRequest(
    val token: String?,
    val providerServiceMapID: Int,
    val villageIds: List<Int>,
    val types: List<String>,
    val limit: Int
)
data class TBScreeningRequestDTO(val userId: Int, val tbScreeningList: List<TBScreeningDTO>)
data class TBScreeningSaveRequest(
    val beneficiaryRegID: Long,
    val providerServiceMapID: Int,
    val visitDate: Long,
    val coughMoreThan2Weeks: Boolean?,
    val bloodInSputum: Boolean?,
    val feverMoreThan2Weeks: Boolean?,
    val lossOfWeight: Boolean?,
    val nightSweats: Boolean?,
    val historyOfTb: Boolean?,
    val takingAntiTBDrugs: Boolean?,
    val familySufferingFromTB: Boolean?,
    val riseOfFever: Boolean?,
    val lossOfAppetite: Boolean?,
    val chestPain: Boolean?,
    val shortnessOfBreath: Boolean?,
    val fatigue: Boolean?,
    val failureToGainWeightInChildren: Boolean?,
    val decreasedActivityOrPlayfulnessInChildren: Boolean?,
    val otherSymptoms: Boolean?,
    val otherSymptomsDetails: String? = null,
    // STOP-925: multi-select, English values; null unless otherSymptoms = true.
    val eptbSymptoms: List<String>? = null,
    // STOP-904: null unless historyOfTb = true; unit is "Months" or "Years".
    val tbTreatmentCompletionDuration: Int? = null,
    val tbTreatmentCompletionDurationUnit: String? = null,
    val contactWithTBPatient: Boolean?,
    val symptomatic: String?,
    val referredForDigitalChestXray: Boolean?,
    val referredForSputumCollection: Boolean?,
    val sputumSampleSubmittedAt: String?,
    val recommendedForTruenat: Boolean?,
    val recommendedForLiquidCulture: Boolean?,
    val testDenialReasons: Any?,
    val createdBy: String?,
    val keyPopulationRiskFactorIds: List<Int>? = null,
    val keyPopulationRiskFactors: List<String>? = null,
    val hivStatusId: Int? = null,
    val hivStatus: String? = null,
    // Tells the hub to update the screening it already holds instead of adding a new row.
    val fromTBMJA: Boolean = true,
    // Null for a first save; then the visitCode the hub returned.
    val visitCode: Long? = null
) {
    companion object {
        fun from(cache: TBScreeningCache, beneficiaryRegID: Long, providerServiceMapID: Int, createdBy: String?): TBScreeningSaveRequest {
            return TBScreeningSaveRequest(
                beneficiaryRegID = beneficiaryRegID,
                providerServiceMapID = providerServiceMapID,
                visitDate = cache.visitDate,
                coughMoreThan2Weeks = cache.coughMoreThan2Weeks,
                bloodInSputum = cache.bloodInSputum,
                feverMoreThan2Weeks = cache.feverMoreThan2Weeks,
                lossOfWeight = cache.lossOfWeight,
                nightSweats = cache.nightSweats,
                historyOfTb = cache.historyOfTb,
                takingAntiTBDrugs = cache.takingAntiTBDrugs,
                familySufferingFromTB = cache.familySufferingFromTB,
                riseOfFever = cache.riseOfFever,
                lossOfAppetite = cache.lossOfAppetite,
                chestPain = cache.chestPain,
                shortnessOfBreath = cache.shortnessOfBreath,
                fatigue = cache.fatigue,
                failureToGainWeightInChildren = cache.failureToGainWeightInChildren,
                decreasedActivityOrPlayfulnessInChildren = cache.decreasedActivityOrPlayfulnessInChildren,
                otherSymptoms = cache.otherSymptoms,
                otherSymptomsDetails = cache.otherSymptomsDetails,
                eptbSymptoms = cache.eptbSymptoms?.takeIf { it.isNotEmpty() },
                tbTreatmentCompletionDuration = cache.tbTreatmentCompletionDuration.takeIf { cache.historyOfTb == true },
                tbTreatmentCompletionDurationUnit = cache.tbTreatmentCompletionDurationUnit.takeIf { cache.historyOfTb == true },
                contactWithTBPatient = cache.contactWithTBPatient,
                symptomatic = cache.sympotomatic ?: cache.asymptomatic,
                referredForDigitalChestXray = cache.referredForDigitalChestXray,
                referredForSputumCollection = cache.referredForSputumCollection,
                sputumSampleSubmittedAt = cache.sputumSampleSubmittedAt,
                recommendedForTruenat = cache.recommendedForTruenatTest,
                recommendedForLiquidCulture = cache.recommendedForLiquidCultureTest,
                testDenialReasons = cache.reasonForDenialForGettingTested?.let {
                    if (it.size == 1) it.first() else it
                },
                createdBy = createdBy,
                keyPopulationRiskFactorIds = cache.keyPopulationRiskFactorIds,
                keyPopulationRiskFactors = cache.keyPopulationRiskFactors,
                hivStatusId = cache.hivStatusId,
                hivStatus = cache.hivStatus,
                visitCode = cache.visitCode
            )
        }
    }
}
data class TBDiagnosticsRequestDTO(val userId: Int, val tbDiagnosticsList: List<TBDiagnosticsDTO>)
data class GeneralOpdRequestDTO(val userId: Int, val generalOpdList: List<GeneralOpdDTO>)
data class PatientRequest(
    val firstName: String,
    val lastName: String,
    val dateOfBirth: String,
    val sex: String
)

data class DiagnosticOrderPushRequest(
    @com.squareup.moshi.Json(name = "beneficiaryId")
    @com.google.gson.annotations.SerializedName("beneficiaryId")
    val benRegID: Long,
    val providerServiceMapID: Int,
    val orderType: String,
    val orderEvent: String = "STOP_TB_REFERRAL",
    // A reason for the order's test (X-ray or MTB) makes order/push close the order
    // (beneficiary declined) instead of pushing it to the vendor.
    val reasonToCloseXray: String? = null,
    val reasonToCloseMTB: String? = null,
    val patient: PatientRequest
)

/**
 * order/manualResult, one test per call:
 *  - X-ray: [resultSummary] or [reasonToCloseXray]
 *  - MTB:   [resultSummary] or [reasonToCloseMTB]
 *  - RIF:   [mdrRifResult] or [reasonToCloseRif], on the same MTB order ([orderType] "MTB"),
 *    only after the MTB result is TB Positive on the server.
 * The server rejects more than one reasonToClose* in a call. Null fields are left out of the JSON.
 */
data class DiagnosticManualResultRequest(
    val beneficiaryId: Long,
    val orderType: String,
    val resultSummary: String? = null,
    val mdrRifResult: String? = null,
    val reasonToCloseXray: String? = null,
    val reasonToCloseMTB: String? = null,
    val reasonToCloseRif: String? = null
)

data class TBDiagnosticsSaveRequest(
    val benRegID: Long,
    val providerServiceMapID: Int,
    val visitDate: Long,
    val nikshayId: String?,
    // Digital Chest X-Ray
    val isReferredForDigitalChestXray: Boolean?,
    val reasonForDenialChestXray: String?,
    val reasonForDenialChestXrayOther: String?,
    val isDigitalChestXrayConducted: Boolean?,
    val reasonNotConductedChestXray: String?,
    val reasonNotConductedChestXrayOther: String?,
    val digitalChestXrayResult: String?,
    // Sputum Collection
    val isReferredForSputumCollection: Boolean?,
    val reasonForDenialSputum: String?,
    val reasonForDenialSputumOther: String?,
    val sputumSubmittedAt: String?,
    val sputumCollectionDate: Long? = null,
    // NAAT / TrueNAT
    val isTruenatConducted: Boolean?,
    val reasonNotConductedNaat: String?,
    val reasonNotConductedNaatOther: String?,
    val truenatResult: String?,
    // Liquid Culture
    val recommendedForLiquidCulture: Boolean?,
    val liquidCultureResult: String?,
    val createdBy: String?,
    // Device Orders
    val xrayOrderId: String? = null,
    val xrayOrderStatus: String? = null,
    val trueNatOrderId: String? = null,
    val trueNatOrderStatus: String? = null,
    val trueNatRifResult: String? = null
) {
    companion object {
        fun from(cache: TBDiagnosticsCache, benRegID: Long, providerServiceMapID: Int, createdBy: String?): TBDiagnosticsSaveRequest {
            return TBDiagnosticsSaveRequest(
                benRegID = benRegID,
                providerServiceMapID = providerServiceMapID,
                visitDate = cache.visitDate,
                nikshayId = cache.nikshayId,
                isReferredForDigitalChestXray = cache.isReferredForDigitalChestXray,
                reasonForDenialChestXray = cache.reasonForDenialChestXray,
                reasonForDenialChestXrayOther = cache.reasonForDenialChestXrayOther,
                isDigitalChestXrayConducted = cache.isChestXRayDone,
                reasonNotConductedChestXray = cache.reasonNotConductedChestXray,
                reasonNotConductedChestXrayOther = cache.reasonNotConductedChestXrayOther,
                digitalChestXrayResult = cache.chestXRayResult,
                isReferredForSputumCollection = cache.isReferredForSputum,
                reasonForDenialSputum = cache.reasonForDenialSputum,
                reasonForDenialSputumOther = cache.reasonForDenialSputumOther,
                sputumSubmittedAt = cache.sputumSubmittedAt,
                sputumCollectionDate = cache.sputumCollectionDate,
                isTruenatConducted = cache.isNaatConducted,
                reasonNotConductedNaat = cache.reasonNotConductedNaat,
                reasonNotConductedNaatOther = cache.reasonNotConductedNaatOther,
                truenatResult = cache.naatResult,
                recommendedForLiquidCulture = cache.recommendedForLiquidCultureTest,
                liquidCultureResult = cache.liquidCultureResult,
                createdBy = createdBy,
                xrayOrderId = cache.xrayOrderId,
                xrayOrderStatus = cache.xrayOrderStatus,
                trueNatOrderId = cache.trueNatOrderId,
                trueNatOrderStatus = cache.trueNatOrderStatus,
                trueNatRifResult = cache.trueNatRifResult
            )
        }
    }
}
data class ABHAGeneratedDTO(
    val id: Int = 0, val beneficiaryID: Long, val beneficiaryRegID: Long,
    val benName: String, val createdBy: String, val message: String, val txnId: String,
    val benSurname: String? = null, var healthId: String = "", var healthIdNumber: String = "",
    var isNewAbha: Boolean = false, val providerServiceMapId: Int,
) {
    fun toCache(): ABHAModel = ABHAModel(
        beneficiaryID = beneficiaryID, beneficiaryRegID = beneficiaryRegID,
        benName = benName, benSurname = benSurname, healthId = healthId,
        txnId = txnId, message = message, createdBy = createdBy,
        healthIdNumber = healthIdNumber, isNewAbha = isNewAbha,
        providerServiceMapId = providerServiceMapId
    )
}

data class TBScreeningDTO(
    val id: Long, val benId: Long, val visitDate: String?,
    var coughMoreThan2Weeks: Boolean?, var bloodInSputum: Boolean?,
    var feverMoreThan2Weeks: Boolean?, var lossOfWeight: Boolean?,
    var nightSweats: Boolean?, var historyOfTb: Boolean?,
    var takingAntiTBDrugs: Boolean?, var familySufferingFromTB: Boolean?,
    var riseOfFever: Boolean? = null, var lossOfAppetite: Boolean? = null,
    var chestPain: Boolean? = null,
    var shortnessOfBreath: Boolean? = null,
    var fatigue: Boolean? = null,
    var failureToGainWeightInChildren: Boolean? = null,
    var decreasedActivityOrPlayfulnessInChildren: Boolean? = null,
    var otherSymptoms: Boolean? = null,
    var otherSymptomsDetails: String? = null,
    var age: Boolean? = null, var diabetic: Boolean? = null,
    var tobaccoUser: Boolean? = null, var bmi: Boolean? = null,
    var contactWithTBPatient: Boolean? = null, var historyOfTBInLastFiveYrs: Boolean? = null,
    var referredForDigitalChestXray: Boolean? = null, var referredForSputumCollection: Boolean? = null,
    var sputumSampleSubmittedAt: String? = null, var recommendedForTruenatTest: Boolean? = null,
    var recommendedForLiquidCultureTest: Boolean? = null,
    var reasonForDenialForGettingTested: List<String>? = null,
    var latitude: Double? = null, var longitude: Double? = null, var address: String? = null,
    var familyContactScreeningRequired: Boolean? = null,
    var sympotomatic: String? = null, var asymptomatic: String? = null, var recommandateTest: String? = null,
    var updateDate: String? = null,
) {
    fun toCache(): TBScreeningCache = TBScreeningCache(
        benId = benId, visitDate = getLongFromDate(visitDate),
        coughMoreThan2Weeks = coughMoreThan2Weeks, bloodInSputum = bloodInSputum,
        feverMoreThan2Weeks = feverMoreThan2Weeks, lossOfWeight = lossOfWeight,
        nightSweats = nightSweats, historyOfTb = historyOfTb,
        takingAntiTBDrugs = takingAntiTBDrugs, familySufferingFromTB = familySufferingFromTB,
        riseOfFever = riseOfFever, lossOfAppetite = lossOfAppetite,
        chestPain = chestPain, shortnessOfBreath = shortnessOfBreath, fatigue = fatigue,
        failureToGainWeightInChildren = failureToGainWeightInChildren,
        decreasedActivityOrPlayfulnessInChildren = decreasedActivityOrPlayfulnessInChildren,
        otherSymptoms = otherSymptoms, age = age,
        otherSymptomsDetails = otherSymptomsDetails,
        diabetic = diabetic, tobaccoUser = tobaccoUser, bmi = bmi,
        contactWithTBPatient = contactWithTBPatient, historyOfTBInLastFiveYrs = historyOfTBInLastFiveYrs,
        referredForDigitalChestXray = referredForDigitalChestXray,
        referredForSputumCollection = referredForSputumCollection,
        sputumSampleSubmittedAt = sputumSampleSubmittedAt,
        recommendedForTruenatTest = recommendedForTruenatTest,
        recommendedForLiquidCultureTest = recommendedForLiquidCultureTest,
        reasonForDenialForGettingTested = reasonForDenialForGettingTested,
        latitude = latitude, longitude = longitude, address = address,
        familyContactScreeningRequired = familyContactScreeningRequired,
        sympotomatic = sympotomatic, asymptomatic = asymptomatic, recommandateTest = recommandateTest,
        serverUpdatedDate = getLongFromDateMultipleSupport(updateDate),
        syncState = SyncState.SYNCED
    )
}

data class GeneralOpdDTO(
    val id: Long,
    val benId: Long,
    val visitDate: String?,
    val chiefComplaints: List<String>? = null,
    val medications: List<String>? = null,
    val dosage: String? = null,
    val frequency: String? = null,
    val duration: String? = null,
    val notes: String? = null,
    val updateDate: String? = null
) {
    fun toCache(): GeneralOpdCache = GeneralOpdCache(
        benId = benId,
        visitDate = getLongFromDate(visitDate),
        chiefComplaints = chiefComplaints,
        medications = medications,
        dosage = dosage,
        frequency = frequency,
        duration = duration,
        notes = notes,
        serverUpdatedDate = getLongFromDateMultipleSupport(updateDate),
        syncState = SyncState.SYNCED
    )
}

data class TBSuspectedDTO(
    val id: Long, val benId: Long, val visitDate: String?,
    val isSputumCollected: Boolean?, val sputumSubmittedAt: String?,
    val nikshayId: String?, val sputumTestResult: String?, val referred: Boolean?,
    val followUps: String?, var visitLabel: String?, var typeOfTBCase: String? = null,
    var reasonForSuspicion: String? = null, var hasSymptoms: Boolean? = null,
    var isChestXRayDone: Boolean? = null, var chestXRayResult: String? = null,
    var isAICoughAssessmentDone: Boolean? = null, var aiCoughAssessmentResult: String? = null,
    var isNaatConducted: Boolean? = null, var naatResult: String? = null,
    var recommendedForLiquidCultureTest: Boolean? = null,
    var isLiquidCultureConducted: Boolean? = null, var liquidCultureResult: String? = null,
    var referralFacility: String? = null, var isTBConfirmed: Boolean? = null,
    var isDRTBConfirmed: Boolean? = null, var isConfirmed: Boolean = false,
    var otherReasonForSuspicion: String? = null,
    var latitude: Double? = null, var longitude: Double? = null, var address: String? = null,
    var reasonForRefusalXray: String? = null,
    var reasonForRefusalMTB: String? = null,
    var reasonForRefusalMDRRIF: String? = null,
    var reasonForRefusalSputum: String? = null,
    var mdrRifResult: String? = null,
    var updateDate: String? = null,
) {
    fun toCache(): TBSuspectedCache = TBSuspectedCache(
        benId = benId, visitDate = getLongFromDate(visitDate),
        isSputumCollected = isSputumCollected, sputumSubmittedAt = sputumSubmittedAt,
        nikshayId = nikshayId, sputumTestResult = sputumTestResult,
        referred = referred, followUps = followUps, visitLabel = visitLabel,
        typeOfTBCase = typeOfTBCase, reasonForSuspicion = reasonForSuspicion,
        hasSymptoms = hasSymptoms ?: false, isChestXRayDone = isChestXRayDone,
        chestXRayResult = chestXRayResult,
        isAICoughAssessmentDone = isAICoughAssessmentDone,
        aiCoughAssessmentResult = aiCoughAssessmentResult,
        isNaatConducted = isNaatConducted,
        naatResult = naatResult,
        recommendedForLiquidCultureTest = recommendedForLiquidCultureTest,
        isLiquidCultureConducted = isLiquidCultureConducted,
        liquidCultureResult = liquidCultureResult,
        referralFacility = referralFacility,
        isTBConfirmed = isTBConfirmed, isDRTBConfirmed = isDRTBConfirmed,
        otherReasonForSuspicion = otherReasonForSuspicion,
        isConfirmed = isConfirmed,
        latitude = latitude,
        longitude = longitude,
        address = address,
        reasonForRefusalXray = reasonForRefusalXray,
        reasonForRefusalMTB = reasonForRefusalMTB,
        reasonForRefusalMDRRIF = reasonForRefusalMDRRIF,
        reasonForRefusalSputum = reasonForRefusalSputum,
        mdrRifResult = mdrRifResult,
        serverUpdatedDate = getLongFromDateMultipleSupport(updateDate),
        syncState = SyncState.SYNCED
    )
}

data class TBConfirmedTreatmentDTO(
    val id: Long, val benId: Long, val regimenType: String?,
    val treatmentType: String? = null, val dsTbRegimen: String? = null, val pmdtRegimen: String? = null,
    val treatmentStartDate: String?, val expectedTreatmentCompletionDate: String?,
    val followUpDate: String?, val monthlyFollowUpDone: String?,
    val anyDiscomfort: Boolean?, val sideEffects: List<String>?,
    val treatmentCompleted: Boolean?, val actualTreatmentCompletionDate: String?,
    val treatmentOutcome: String?, val dateOfDeath: String?,
    val placeOfDeath: String?, val reasonForDeath: String?, val reasonForNotCompleting: String?,
    val remarks: String? = null,
    val updateDate: String? = null
) {
    fun toCache(): TBConfirmedTreatmentCache = TBConfirmedTreatmentCache(
        benId = benId, regimenType = regimenType,
        treatmentType = treatmentType, dsTbRegimen = dsTbRegimen, pmdtRegimen = pmdtRegimen,
        treatmentStartDate = getLongFromDateMultipleSupport(treatmentStartDate) ?: System.currentTimeMillis(),
        expectedTreatmentCompletionDate = getLongFromDateMultipleSupport(expectedTreatmentCompletionDate),
        followUpDate = getLongFromDateMultipleSupport(followUpDate),
        monthlyFollowUpDone = monthlyFollowUpDone,
        anyDiscomfort = anyDiscomfort,
        sideEffects = sideEffects?.takeIf { it.isNotEmpty() }?.joinToString("|"),
        treatmentCompleted = treatmentCompleted,
        actualTreatmentCompletionDate = getLongFromDateMultipleSupport(actualTreatmentCompletionDate),
        treatmentOutcome = treatmentOutcome, remarks = remarks, dateOfDeath = getLongFromDateMultipleSupport(dateOfDeath),
        placeOfDeath = placeOfDeath, reasonForDeath = reasonForDeath ?: "Tuberculosis",
        reasonForNotCompleting = reasonForNotCompleting,
        serverUpdatedDate = getLongFromDateMultipleSupport(updateDate),
        syncState = SyncState.SYNCED
    )
}

data class TBConfirmedRequestDTO(
    @SerializedName("userId") val userId: Int,
    @SerializedName("tbConfirmedCases") val tbConfirmedList: List<TBConfirmedTreatmentDTO>
)

data class TBSuspectedRequestDTO(val userId: Int, val fromStopTB: Boolean = true, val tbSuspectedList: List<TBSuspectedDTO>)

data class TBDiagnosticsDTO(
    val id: Long,
    val benId: Long,
    val visitDate: String?,
    val nikshayId: String? = null,
    // Digital Chest X-Ray
    val isReferredForDigitalChestXray: Boolean? = null,
    val reasonForDenialChestXray: String? = null,
    val reasonForDenialChestXrayOther: String? = null,
    val isChestXRayDone: Boolean? = null,
    val reasonNotConductedChestXray: String? = null,
    val reasonNotConductedChestXrayOther: String? = null,
    val chestXRayResult: String? = null,
    // Sputum Collection
    val isSputumCollected: Boolean? = null,
    val reasonForDenialSputum: String? = null,
    val reasonForDenialSputumOther: String? = null,
    val sputumSubmittedAt: String? = null,
    val sputumCollectionDate: Long? = null,
    // NAAT / TrueNAT
    val isNaatConducted: Boolean? = null,
    val reasonNotConductedNaat: String? = null,
    val reasonNotConductedNaatOther: String? = null,
    val naatResult: String? = null,
    // Liquid Culture
    val recommendedForLiquidCultureTest: Boolean? = null,
    val isLiquidCultureConducted: Boolean? = null,
    val liquidCultureResult: String? = null,
    // Outcome + Meta
    val isTBConfirmed: Boolean? = null,
    val isConfirmed: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val address: String? = null,
    val updateDate: String? = null,
    // Device integration
    val xrayOrderId: String? = null,
    val xrayOrderStatus: String? = null,
    val trueNatOrderId: String? = null,
    val trueNatOrderStatus: String? = null,
    val trueNatRifResult: String? = null,
    val rifOrderId: String? = null,
    val rifOrderStatus: String? = null
) {
    fun toCache(): TBDiagnosticsCache = TBDiagnosticsCache(
        benId = benId,
        visitDate = getLongFromDate(visitDate),
        nikshayId = nikshayId,
        isReferredForDigitalChestXray = isReferredForDigitalChestXray,
        reasonForDenialChestXray = reasonForDenialChestXray,
        reasonForDenialChestXrayOther = reasonForDenialChestXrayOther,
        isChestXRayDone = isChestXRayDone,
        reasonNotConductedChestXray = reasonNotConductedChestXray,
        reasonNotConductedChestXrayOther = reasonNotConductedChestXrayOther,
        chestXRayResult = chestXRayResult,
        isSputumCollected = isSputumCollected,
        reasonForDenialSputum = reasonForDenialSputum,
        reasonForDenialSputumOther = reasonForDenialSputumOther,
        sputumSubmittedAt = sputumSubmittedAt,
        sputumCollectionDate = sputumCollectionDate,
        isNaatConducted = isNaatConducted,
        reasonNotConductedNaat = reasonNotConductedNaat,
        reasonNotConductedNaatOther = reasonNotConductedNaatOther,
        naatResult = naatResult,
        recommendedForLiquidCultureTest = recommendedForLiquidCultureTest,
        isLiquidCultureConducted = isLiquidCultureConducted,
        liquidCultureResult = liquidCultureResult,
        isTBConfirmed = isTBConfirmed,
        isConfirmed = isConfirmed,
        xrayOrderId = xrayOrderId,
        xrayOrderStatus = xrayOrderStatus,
        trueNatOrderId = trueNatOrderId,
        trueNatOrderStatus = trueNatOrderStatus,
        trueNatRifResult = trueNatRifResult,
        rifOrderId = rifOrderId,
        rifOrderStatus = rifOrderStatus,
        latitude = latitude,
        longitude = longitude,
        address = address,
        serverUpdatedDate = getLongFromDateMultipleSupport(updateDate),
        syncState = SyncState.SYNCED
    )
}

// "Oct 19, 2026 4:44:00 PM" and "Oct 19, 2026, 4:44:00\u202fPM" both arrive from Amrit - see
// ServerDateParser for why the second form used to fail outright and take a thrown
// ParseException with it. The comma-after-year variants are new here for that reason; the
// original two patterns are unchanged and still tried first.
private val jsonAdapterDatePatterns = listOf(
    "MMM d, yyyy h:mm:ss a",
    "MMM dd, yyyy h:mm:ss a",
    "MMM d, yyyy, h:mm:ss a",
    "MMM dd, yyyy, h:mm:ss a"
)

/**
 * @return epoch millis, or 0 when there is no date to parse.
 *
 * An absent date legitimately maps to 0. A non-null value that cannot be parsed does not: it
 * means the server sent a format this list does not cover, and silently storing 1970 corrupts
 * the record while the pull reports success. The previous implementation threw here, which was
 * loud but aborted the whole pulled batch (that is the U+202F bug this parser exists to fix), so
 * this logs the offending value at error level instead and the caller sees 0.
 */
fun getLongFromDate(dateString: String?): Long {
    if (dateString.isNullOrBlank()) return 0L
    ServerDateParser.parse(dateString, jsonAdapterDatePatterns)?.let { return it }
    Timber.e("getLongFromDate: unparseable server date '$dateString' - storing 0, record will show 1970")
    return 0L
}

fun getLongFromDateMultipleSupport(dateStr: String?): Long? {
    if (dateStr.isNullOrBlank() || dateStr == "1970-01-01") return null
    ServerDateParser.parse(dateStr, multiSupportDatePatterns, lenient = false)?.let { return it }
    Timber.e("Date parsing failed for: $dateStr")
    return null
}

private val multiSupportDatePatterns = listOf(
    "yyyy-MM-dd",
    "yyyy-MM-dd HH:mm:ss",
    "MMM dd, yyyy h:mm:ss a",
    "MMM dd, yyyy hh:mm:ss a",
    "MMM dd, yyyy, h:mm:ss a",
    "MMM dd, yyyy, hh:mm:ss a",
    "MMM dd, yyyy",
    "dd/MM/yyyy"
)
