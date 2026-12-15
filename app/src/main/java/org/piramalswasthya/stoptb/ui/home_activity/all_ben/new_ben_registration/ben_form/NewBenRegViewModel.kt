package org.piramalswasthya.stoptb.ui.home_activity.all_ben.new_ben_registration.ben_form

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.model.LocationState
import org.piramalswasthya.stoptb.helpers.DigiPinHelper
import org.piramalswasthya.stoptb.model.VillageDefaults
import org.piramalswasthya.stoptb.helpers.GpsDiagnostics
import org.piramalswasthya.stoptb.configuration.BenRegFormDataset
import org.piramalswasthya.stoptb.configuration.SpouseLinkSelector
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.BenRegGen
import org.piramalswasthya.stoptb.model.HouseholdCache
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.PreviewItem
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.repositories.BenRepo
import timber.log.Timber
import kotlinx.coroutines.flow.Flow
import org.piramalswasthya.stoptb.model.HouseholdBasicCache
import org.piramalswasthya.stoptb.model.InputType
import javax.inject.Inject

@HiltViewModel
class NewBenRegViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val preferenceDao: PreferenceDao,
    @ApplicationContext context: Context,
    private val benRepo: BenRepo,
) : ViewModel() {

    enum class State { IDLE, SAVING, SAVE_SUCCESS, SAVE_FAILED }



    sealed class ListUpdateState {
        object Idle    : ListUpdateState()
        object Updating : ListUpdateState()
        class Updated(val formElementId: Int) : ListUpdateState()
    }

    // ─── Args ───────────────────────────────────────────────────────────
    val hhId          = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).hhId
    val relToHeadId   = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).relToHeadId
    val benIdFromArgs = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).benId
    val isDataUpdateFlow = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).isEditModeUp
    private val genderFromArgs = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).gender

    // StopTB has no HoF / spouse / child concept — kept for nav-graph compat
    val isNonHHArg = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).isNonHH
    val placeOfCurrentLivingArg = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).placeOfCurrentLiving
    val otherPlaceArg = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).otherPlace
    val institutionNameArg = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).institutionName

    val showLinkHouseholdButton: Boolean
        get() = benIdFromArgs != 0L && this::ben.isInitialized && ben.isNonHH

    val isHoF = false
    private val selectedBenIdFromArgs = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).selectedBenId
    private val isAddSpouseFromArgs   = NewBenRegFragmentArgs.fromSavedStateHandle(savedStateHandle).isAddSpouse

    companion object {
        var isOtpVerified = false
        var isConsentAgreed = false
        const val CAMP_SITE_REASON = "Registration done at camp site"
    }


    // ─── State ──────────────────────────────────────────────────────────
    private val _state = MutableLiveData(State.IDLE)
    val state: LiveData<State> get() = _state

    private val _listUpdateState = MutableLiveData<ListUpdateState>(ListUpdateState.Idle)
    val listUpdateState: LiveData<ListUpdateState> get() = _listUpdateState

    private val _recordExists = MutableLiveData(benIdFromArgs != 0L)
    val recordExists: LiveData<Boolean> get() = _recordExists

    private val _isDeath = MutableLiveData<Boolean>()
    val isDeath: LiveData<Boolean> get() = _isDeath

    fun setConsentAgreed()    { isConsentAgreed = true }
    fun getIsConsentAgreed()  = isConsentAgreed

    // True when registering without an associated household
    val isStandalone: Boolean get() = hhId == 0L

    // True when the location comes from the household: opened with an hhId, or an edit whose
    // stored record is linked to a household that is on this tablet. Set in setUpPage().
    private var usesHouseholdLocation = hhId > 0L

    // Location state — only used for standalone registrations
    private val _locationState = MutableStateFlow<LocationState>(LocationState.Idle)
    val locationState: StateFlow<LocationState> = _locationState.asStateFlow()

    private val _isCampSite = MutableStateFlow(false)
    val isCampSite: StateFlow<Boolean> = _isCampSite.asStateFlow()

    // True once the user chose "update the location details = Yes" for this record
    var locationOverridden = false
        private set
    fun setLocationOverridden(value: Boolean) { locationOverridden = value }

    // Edit session of an existing record. Held here rather than in the Fragment so a recreated
    // view resumes the session instead of restarting it, which would drop a location captured
    // before the recreation and take the captured one as the "original".
    var isEditingExisting = false
        private set
    var originalLocationState: LocationState? = null
        private set
    var originalCampSite = false
        private set
    private var originalGpsUnavailable = false
    private var originalGpsUnavailableReason: String? = null

    // Starts the edit session once; later calls (e.g. from a recreated view) leave it as is.
    fun startEditSession() {
        if (isEditingExisting) return
        isEditingExisting = true
        originalLocationState = _locationState.value
        originalCampSite = _isCampSite.value
        originalGpsUnavailable = _isGpsUnavailable.value
        originalGpsUnavailableReason = _gpsUnavailableReason.value
        locationOverridden = false
    }

    private val _isGpsUnavailable = MutableStateFlow(false)
    val isGpsUnavailable: StateFlow<Boolean> = _isGpsUnavailable.asStateFlow()

    private val _gpsUnavailableReason = MutableStateFlow<String?>(null)
    val gpsUnavailableReason: StateFlow<String?> = _gpsUnavailableReason.asStateFlow()

    // Human-readable diagnostic for whatever locationState currently holds — e.g. accuracy/fix
    // time on a Captured result, or the specific reason behind a Failed one. UI-displayable.
    private val _locationDetail = MutableStateFlow<String?>(null)
    val locationDetail: StateFlow<String?> = _locationDetail.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // ─── Data ────────────────────────────────────────────────────────────
    private lateinit var user:           User
    private lateinit var household:      HouseholdCache
    private lateinit var ben:            BenRegCache
    private lateinit var locationRecord: LocationRecord

    private val dataset by lazy(LazyThreadSafetyMode.NONE) {
        BenRegFormDataset(context, preferenceDao.getCurrentLanguage())
    }
    private val _formList = MutableStateFlow(emptyList<org.piramalswasthya.stoptb.model.FormElement>())
    val formList: StateFlow<List<org.piramalswasthya.stoptb.model.FormElement>> = _formList.asStateFlow()

    private var lastImageFormId: Int = 0
    fun setCurrentImageFormId(id: Int) { lastImageFormId = id }
    fun getDocumentFormId(): Int = lastImageFormId
    fun setCurrentDocumentFormId(id: Int) { lastImageFormId = id }

    // Not used in StopTB but kept for Fragment compat
    fun getIndexOfBirthCertificateFront() = -1
    fun getIndexOfBirthCertificateBack()  = -1

    // ─── Init ────────────────────────────────────────────────────────────
    private var isPageSetUp = false

    init {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _isLoading.value = true
                setUpPage()
            } finally {
                _isLoading.value = false
            }
            dataset.listFlow.collectLatest { _formList.value = it }
        }
    }

    // The same village as it appears in the user's assigned list (what the dropdown shows), when assigned
    private fun withAssignedVillageName(village: LocationEntity): LocationEntity =
        user.villages.find { assignedVillage -> assignedVillage.id == village.id } ?: village

    suspend fun setUpPage() {
        if (isPageSetUp) return
        isPageSetUp = true

        user = preferenceDao.getLoggedInUser()!!

        // A list row can be stale right after the beneficiary was linked to a household, and
        // then opens the form with hhId = 0. On edit, fall back to the household stored on the
        // record so the location is restored from and saved as the household's (STOP-752).
        val storedHhId = if (hhId == 0L && benIdFromArgs != 0L) {
            benRepo.getBeneficiaryRecord(benIdFromArgs)?.householdId?.takeIf { storedId -> storedId > 0L } ?: 0L
        } else 0L

        household = benRepo.getHousehold(if (hhId > 0L) hhId else storedHhId) ?: HouseholdCache(
            householdId = 0,
            ashaId      = user.userId,
            processed   = "N",
            isDraft     = false,
            locationRecord = LocationRecord(
                country  = LocationEntity(1, "India"),
                state    = LocationEntity(0, ""),
                district = LocationEntity(0, ""),
                block    = LocationEntity(0, ""),
                village  = LocationEntity(0, "")
            )
        )

        usesHouseholdLocation = hhId > 0L || (storedHhId > 0L && household.householdId > 0L)

        locationRecord = preferenceDao.getLocationRecord() ?: LocationRecord(
            country  = LocationEntity(1, "India"),
            state    = LocationEntity(0, ""),
            district = LocationEntity(0, ""),
            block    = LocationEntity(0, ""),
            village  = LocationEntity(0, "")
        )

        val householdMembers =
            if (hhId > 0L) benRepo.getBenListFromHousehold(hhId) else emptyList()
        // HoF = Self (familyHeadRelationPosition = 19). household.benId is not set here.
        val hofBen = householdMembers.firstOrNull { it.familyHeadRelationPosition == 19 }
        val hofSpouse = householdMembers.firstOrNull {
            (it.familyHeadRelationPosition == 5 || it.familyHeadRelationPosition == 6) &&
                it.beneficiaryId != hofBen?.beneficiaryId
        }

        if (benIdFromArgs != 0L) {
            ben = benRepo.getBeneficiaryRecord(benIdFromArgs, hhId)!!
            _isDeath.postValue(ben.isDeath ?: false)
            isOtpVerified = ben.isConsent
            val villageNames = user.villages.map { it.name }.toTypedArray()
            // The record's own village (not the village currently selected in the app)
            val benVillage = withAssignedVillageName(ben.locationRecord.village)
            // View mode — show existing data read-only
            dataset.setFirstPageToRead(
                ben,
                familyHeadPhoneNo = household.family?.familyHeadPhoneNo,
                villageName = benVillage.name,
                villageNames = villageNames,
                villageEntityList = user.villages,
                subCentreName = user.subCentre,
                // familyHeadRelationPosition is stored 1-indexed (getPosition = indexOf+1),
                // but setUpPage uses it as 0-indexed with getOrNull(). Subtract 1 to align.
                relToHeadId = (ben.familyHeadRelationPosition - 1).takeIf { it >= 0 } ?: relToHeadId,
                isNonHH = ben.isNonHH,
                hofForDobRules = hofBen,
                hofSpouseForDobRules = hofSpouse,
                showUpdateLocation = isStandalone,
                // Household member: village locked (changed from the household form). Non-HH: editable.
                fixedVillage = benVillage.takeIf { !isStandalone && !ben.isNonHH && benVillage.id > 0 }
            )
        } else {
            val villageNames = user.villages.map { it.name }.toTypedArray()
            // New registration
            // For wife/husband: look up spouse's first name from the matching member's stored spouseName
            val selectedSpouseMember =
                if (relToHeadId == 4 || relToHeadId == 5)
                    householdMembers.firstOrNull { it.beneficiaryId == selectedBenIdFromArgs }
                        ?: benRepo.getBeneficiaryRecord(selectedBenIdFromArgs, hhId)
                else null
            val selectedMemberSpouseName =
                selectedSpouseMember
                    ?.genDetails
                    ?.spouseName
                    ?.takeIf { it.isNotBlank() }
            val spouseFirstName: String? = selectedMemberSpouseName ?: if (selectedBenIdFromArgs == 0L) when (relToHeadId) {
                4 -> householdMembers          // wife reg → get male member's stored wife name
                        .filter { it.genderId == 1 }
                        .mapNotNull { it.genDetails?.spouseName }
                        .firstOrNull { it.isNotBlank() }
                5 -> householdMembers          // husband reg → get female member's stored husband name
                        .filter { it.genderId == 2 }
                        .mapNotNull { it.genDetails?.spouseName }
                        .firstOrNull { it.isNotBlank() }
                else -> null
            } else null
            val selectedSpouseMemberName = selectedSpouseMember?.fullName()
            val effectiveRelToHeadId =
                getSpouseRegistrationRelationToHeadId(relToHeadId, selectedSpouseMember)

            // For Son (8) / Daughter (9): pre-fill Father's Name and Mother's Name
            // Logic matches FLW2.9: use HoF as primary parent; spouse record (relPos 5/6) as the other parent;
            // fallback to HoF's stored genDetails.spouseName if no spouse is registered yet.
            val (prefillFatherName, prefillMotherName) = if (relToHeadId == 8 || relToHeadId == 9) {
                val nameSourceHof = hofBen ?: householdMembers.firstOrNull()
                if (nameSourceHof != null) {
                    val hofFullName = listOfNotNull(nameSourceHof.firstName?.trim(), nameSourceHof.lastName?.trim())
                        .filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() }
                    val spouseFullName = hofSpouse?.let {
                        listOfNotNull(it.firstName?.trim(), it.lastName?.trim())
                            .filter { n -> n.isNotBlank() }.joinToString(" ").takeIf { n -> n.isNotBlank() }
                    } ?: nameSourceHof.genDetails?.spouseName?.takeIf { it.isNotBlank() }

                    if (nameSourceHof.genderId == 1) {
                        // HoF is male → he is the father; his spouse is the mother
                        hofFullName to spouseFullName
                    } else {
                        // HoF is female → she is the mother; her spouse is the father
                        spouseFullName to hofFullName
                    }
                } else {
                    null to null
                }
            } else {
                null to null
            }

            val prefillBen = getHouseholdPrefillBen(
                spouseFirstName,
                prefillFatherName,
                prefillMotherName,
                selectedSpouseMemberName
            )

            val prefillLocation = prefillBen?.locationRecord ?: locationRecord
            // A new household member takes the household's village (locked); Non-HH uses the selected village
            val householdVillage = household.locationRecord.village
                .takeIf { village -> !isStandalone && !isNonHHArg && village.id > 0 }
                ?.let { village -> withAssignedVillageName(village) }
            val formVillage = householdVillage ?: prefillLocation.village
            dataset.setUpPage(
                prefillBen,
                household.family?.familyHeadPhoneNo,
                familyHeadCommunityId = hofBen?.communityId ?: 0,
                formVillage.name,
                pinCodeValue = hofBen?.pinCode,
                villageNames,
                user.villages,
                user.subCentre,
                relToHeadId = effectiveRelToHeadId,
                spouseRegistrationRelToHeadId = relToHeadId,
                isNonHH = isNonHHArg,
                hofForDobRules = hofBen,
                hofSpouseForDobRules = hofSpouse,
                selectedMemberForDobRules = selectedSpouseMember,
                villageDefaults = preferenceDao.getVillageDefaults(formVillage.id),
                fixedVillage = householdVillage,
                // Household members take the household's Pincode & Residential Area
                householdValues = householdVillage?.let {
                    VillageDefaults(
                        pinCode = household.family?.pinCode,
                        residentialAreaId = household.details?.residentialAreaId ?: 0
                    )
                }
            )
        }
        // Restore/Inherit Location details
        // A saved beneficiary keeps its own location (it may have been updated separately from the household).
        // `ben` is only initialised for an existing beneficiary; check first so a new registration doesn't crash.
        val benHasOwnLocation = benIdFromArgs != 0L && benHasOwnLocation(ben)
        // Only the camp-site reason means "camp site = Yes"; any other reason is the GPS Unavailable checkbox.
        if (benHasOwnLocation) {
            if (ben.isGpsUnavailable) {
                _isGpsUnavailable.value = true
                _gpsUnavailableReason.value = ben.gpsUnavailableReason
                _isCampSite.value = ben.gpsUnavailableReason == CAMP_SITE_REASON
            } else {
                _locationState.value = LocationState.Captured(
                    lat = ben.gpsLatitude!!,
                    lon = ben.gpsLongitude!!,
                    digipin = ben.digipin!!,
                    timestamp = ben.gpsTimestamp.orEmpty()
                )
            }
        } else if (usesHouseholdLocation) {
            if (household.isGpsUnavailable) {
                _isGpsUnavailable.value = true
                _gpsUnavailableReason.value = household.gpsUnavailableReason
                _isCampSite.value = household.gpsUnavailableReason == CAMP_SITE_REASON
            } else if (household.gpsLatitude != null && household.gpsLongitude != null && household.digipin != null) {
                _locationState.value = LocationState.Captured(
                    lat = household.gpsLatitude!!,
                    lon = household.gpsLongitude!!,
                    digipin = household.digipin!!,
                    timestamp = household.gpsTimestamp.orEmpty()
                )
            }
        } else if (benIdFromArgs != 0L) {
            if (ben.isGpsUnavailable) {
                _isGpsUnavailable.value = true
                _gpsUnavailableReason.value = ben.gpsUnavailableReason
            } else if (ben.gpsLatitude != null && ben.gpsLongitude != null && ben.digipin != null) {
                _locationState.value = LocationState.Captured(
                    lat = ben.gpsLatitude!!,
                    lon = ben.gpsLongitude!!,
                    digipin = ben.digipin!!,
                    timestamp = ben.gpsTimestamp.orEmpty()
                )
            }
        }
    }

    /**
     * An existing beneficiary keeps its own location when it has a complete one
     * (lat, lon and digipin) or is marked GPS-unavailable; otherwise, it uses
     * the household's location. New beneficiaries always use the household's location.
     * The same rule is applied for both displaying and saving the location.
     */
    private fun benHasOwnLocation(ben: BenRegCache): Boolean =
        ben.isGpsUnavailable ||
                (ben.gpsLatitude != null &&
                        ben.gpsLongitude != null &&
                            ben.digipin != null)

    // ─── Location callbacks (standalone registrations only) ─────────────
    fun setFetching() { _locationState.value = LocationState.Fetching }

    fun onLocationResult(lat: Double, lon: Double, detail: String? = null) {
        if (_isCampSite.value || _isGpsUnavailable.value) return
        val digipin = DigiPinHelper.generate(lat, lon)
        if (digipin == null) {
            Timber.tag(GpsDiagnostics.TAG).w("onLocationResult rejected: lat=$lat lon=$lon is outside supported bounds")
            _locationDetail.value = "lat=$lat, lon=$lon is outside the supported India bounding box"
            _locationState.value = LocationState.Failed.OutsideIndia
            return
        }
        Timber.tag(GpsDiagnostics.TAG).i("onLocationResult captured: lat=$lat lon=$lon digipin=$digipin detail=$detail")
        val ts = System.currentTimeMillis().toString()
        _locationDetail.value = detail
        _locationState.value = LocationState.Captured(lat, lon, digipin, ts)
    }

    fun onLocationFailed(reason: LocationState.Failed, detail: String? = null) {
        if (_isCampSite.value || _isGpsUnavailable.value) return
        Timber.tag(GpsDiagnostics.TAG).w("onLocationFailed: reason=$reason detail=$detail")
        _locationDetail.value = detail
        _locationState.value = reason
    }

    fun onGpsUnavailableToggled(checked: Boolean) {
        if (_isGpsUnavailable.value == checked) return
        _isGpsUnavailable.value = checked
        _gpsUnavailableReason.value = null
        if (checked) {
            _locationDetail.value = null
            _locationState.value = LocationState.Idle
        }
    }

    fun onGpsUnavailableReasonSelected(reason: String?) { _gpsUnavailableReason.value = reason }

    // Puts back the checkbox + reason the record opened with ("update location = No")
    fun restoreOriginalGpsUnavailable() {
        _isGpsUnavailable.value = originalGpsUnavailable
        _gpsUnavailableReason.value = originalGpsUnavailableReason
    }

    fun onCampSiteChanged(camp: Boolean) {
        _isCampSite.value = camp
        if (camp) {
            _locationDetail.value = null
            _locationState.value = LocationState.Idle
        } else if (_gpsUnavailableReason.value == CAMP_SITE_REASON) {
            // The camp-site reason is not a GPS Unavailable reason
            _isGpsUnavailable.value = false
            _gpsUnavailableReason.value = null
        }
    }

    fun restoreLocationState(state: LocationState) {
        _locationDetail.value = null
        _locationState.value = state
    }



    fun isLocationValid(): Boolean =
        _isCampSite.value || locationState.value is LocationState.Captured ||
            (_isGpsUnavailable.value && !_gpsUnavailableReason.value.isNullOrBlank())

    // ─── Save ────────────────────────────────────────────────────────────
    private fun getSpouseRegistrationRelationToHeadId(
        spouseRegistrationRelToHeadId: Int,
        selectedMember: BenRegCache?
    ): Int {
        val selectedRelationPosition = selectedMember?.familyHeadRelationPosition
            ?: return spouseRegistrationRelToHeadId
        return when (spouseRegistrationRelToHeadId) {
            4 -> when (selectedRelationPosition) {
                19 -> 4
                2 -> 0
                3 -> 19
                9 -> 17
                else -> 20
            }
            5 -> when (selectedRelationPosition) {
                19 -> 5
                1 -> 1
                10 -> 16
                else -> 20
            }
            else -> spouseRegistrationRelToHeadId
        }
    }

    private fun BenRegCache.fullName(): String? =
        listOfNotNull(firstName?.trim(), lastName?.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .takeIf { it.isNotBlank() }

    private fun getHouseholdPrefillBen(
        overrideFirstName: String? = null,
        prefillFatherName: String? = null,
        prefillMotherName: String? = null,
        spouseNameOverride: String? = null
    ): BenRegCache? {
        if (hhId <= 0L || household.householdId <= 0L) return null

        val family = household.family
        val details = household.details

        // Prefer the Household form's own address field; fall back to the
        // old scattered fields only if it wasn't captured.
        val fallbackAddress = listOfNotNull(
            family?.houseNo,
            family?.mohallaName,
            family?.wardName,
            details?.street,
            details?.colony
        ).mapNotNull { value ->
            value.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }.joinToString(", ")

        val resolvedAddress = family?.address?.takeIf { it.isNotBlank() }
            ?: fallbackAddress.ifBlank { null }

        return BenRegCache(
            ashaId = user.userId,
            beneficiaryId = 0L,
            isDeath = false,
            isDeathValue = "",
            dateOfDeath = "",
            timeOfDeath = "",
            reasonOfDeath = "",
            reasonOfDeathId = -1,
            placeOfDeath = "",
            placeOfDeathId = -1,
            otherPlaceOfDeath = "",
            householdId = hhId,
            isAdult = false,
            isKid = false,
            isDraft = true,
            kidDetails = null,
            genDetails = when (relToHeadId) {
                // Wife (4) or Husband (5): pre-fill Married + HoF name as spouse
                4, 5 -> BenRegGen(
                    maritalStatusId = 2,
                    spouseName = spouseNameOverride ?: family?.familyHeadName
                )
                else -> BenRegGen()
            },
            syncState = SyncState.UNSYNCED,
            locationRecord = household.locationRecord,
            firstName = overrideFirstName
                ?: family?.familyHeadName?.takeIf { relToHeadId == 18 },
            lastName = family?.familyName,
            fatherName = prefillFatherName,
            motherName = prefillMotherName,
            genderId = genderFromArgs,
            contactNumber = family?.familyHeadPhoneNo,
            address = resolvedAddress,
          //  pinCode = family?.pinCode?.trim()?.takeIf { it.isNotBlank() },
            economicStatus = family?.povertyLine,
            economicStatusId = family?.povertyLineId,
            residentialArea = details?.residentialArea,
            residentialAreaId = details?.residentialAreaId,
        )
    }

    fun saveForm() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    _state.postValue(State.SAVING)

                    if (!this@NewBenRegViewModel::ben.isInitialized) {
                        val benIdToSet = benRepo.nextTempBenId()
                        ben = BenRegCache(
                            ashaId         = user.userId,
                            beneficiaryId  = benIdToSet,
                            isDeath        = false,
                            isDeathValue   = "",
                            dateOfDeath    = "",
                            timeOfDeath    = "",
                            reasonOfDeath  = "",
                            reasonOfDeathId = -1,
                            placeOfDeath   = "",
                            placeOfDeathId = -1,
                            otherPlaceOfDeath = "",
                            householdId    = if (hhId > 0L) hhId else null,
                            isAdult        = false,
                            isKid          = false,
                            isDraft        = true,
                            kidDetails     = null,
                            genDetails     = BenRegGen(),
                            syncState      = SyncState.UNSYNCED,
                            // Use household's locationRecord when registering from household flow
                            // to ensure ben's loc_village_id matches household's village
                            locationRecord = if (hhId > 0L && household.householdId > 0L)
                                household.locationRecord else locationRecord,
                            isConsent      = isConsentAgreed,
                            isNonHH        = isNonHHArg,
                            placeOfCurrentLiving = if (isNonHHArg) placeOfCurrentLivingArg else null,
                            otherPlaceOfCurrentLiving = if (isNonHHArg) otherPlaceArg else null,
                            institutionName = if (isNonHHArg) institutionNameArg else null
                        )
                    }

                    dataset.mapValues(ben, 1)

                    // Own location is saved for a new standalone registration, or when the user chose to update it.
                    // A new household member inherits the household location; a saved member keeps what it already has.
                    val saveOwnLocation = locationOverridden || (isStandalone && benIdFromArgs == 0L)
                    if (saveOwnLocation) {
                        val locState = locationState.value
                        if (_isCampSite.value) {
                            ben.gpsLatitude = null
                            ben.gpsLongitude = null
                            ben.digipin = null
                            ben.gpsTimestamp = null
                            ben.isGpsUnavailable = true
                            ben.gpsUnavailableReason = CAMP_SITE_REASON
                        } else if (locState is LocationState.Captured) {
                            ben.gpsLatitude = locState.lat
                            ben.gpsLongitude = locState.lon
                            ben.digipin = locState.digipin
                            ben.gpsTimestamp = locState.timestamp
                            ben.isGpsUnavailable = false
                            ben.gpsUnavailableReason = null
                        } else if (_isGpsUnavailable.value) {
                            ben.gpsLatitude = null
                            ben.gpsLongitude = null
                            ben.digipin = null
                            ben.gpsTimestamp = null
                            ben.isGpsUnavailable = true
                            ben.gpsUnavailableReason = _gpsUnavailableReason.value
                        }
                    } else if (usesHouseholdLocation) {
                        // Same rule as the restore in setUpPage, so what is saved is what the form showed.
                        if (!benHasOwnLocation(ben)) {
                            ben.gpsLatitude = household.gpsLatitude
                            ben.gpsLongitude = household.gpsLongitude
                            ben.digipin = household.digipin
                            ben.gpsTimestamp = household.gpsTimestamp
                            ben.isGpsUnavailable = household.isGpsUnavailable
                            ben.gpsUnavailableReason = household.gpsUnavailableReason
                        }
                    }

                    ben.apply {
                        if (hhId > 0L) {
                            householdId = hhId
                            isNonHH = false
                        } else if (benIdFromArgs == 0L) {
                            // New registration: Non-HH place info comes from CurrentLivingInfoFragment args.
                            householdId = null
                            isNonHH = isNonHHArg
                            placeOfCurrentLiving = if (isNonHHArg) placeOfCurrentLivingArg else null
                            otherPlaceOfCurrentLiving = if (isNonHHArg) otherPlaceArg else null
                            institutionName = if (isNonHHArg) institutionNameArg else null
                        }
                        // Edit (benIdFromArgs != 0L, no hhId): keep the stored householdId, isNonHH,
                        // placeOfCurrentLiving, otherPlaceOfCurrentLiving and institutionName. Edit entry
                        // points (All Ben / Non-HH / ABHA lists) never pass these args, so applying the
                        // nav-arg defaults here wiped placeOfCurrentLiving to NULL on sync (STOP-752).
                        serverUpdatedStatus = if (beneficiaryId < 0L) 1 else 2
                        processed           = if (beneficiaryId < 0L) "N" else "U"
                        syncState           = SyncState.UNSYNCED
                        isDraft             = false
                        // If registering as spouse, mark isSpouseAdded directly here so
                        // processed stays "N" (new ben needs server ID via createBenId API).
                        // Do NOT use updateBeneficiarySpouseAdded() for the new ben — that
                        // DAO sets processed="U" which routes it to the wrong push path.
                        if (isAddSpouseFromArgs == 1) isSpouseAdded = true
                        if (createdDate == null) {
                            createdDate = System.currentTimeMillis()
                            createdBy   = user.userName
                        }
                        updatedDate = System.currentTimeMillis()
                        updatedBy   = user.userName
                    }

                    val spouseLinkBenId = findExistingSpouseLinkForFamilyMember(ben)
                    if (spouseLinkBenId != null) {
                        ben.isSpouseAdded = true
                        copyLinkedMemberNameAsSpouse(spouseLinkBenId, ben)
                    }

                    benRepo.persistRecord(ben, updateIfExists = benIdFromArgs != 0L)
                    dataset.getCapturedVillageDefaults()?.let { capturedDefaults ->
                        preferenceDao.saveVillageDefaultsIfMissing(ben.locationRecord.village.id, capturedDefaults)
                    }

                    // Mark both members' isSpouseAdded = true (hides "Register Wife/Husband" on both cards)
                    if (isAddSpouseFromArgs == 1 && selectedBenIdFromArgs != 0L && hhId > 0L) {
                        // Mark the original member (e.g. husband) — hides "Register Wife" on his card
                        // Works for both online (positive benId) and offline (negative benId) members.
                        benRepo.updateBeneficiarySpouseAdded(hhId, selectedBenIdFromArgs, SyncState.UNSYNCED)
                        // NOTE: newly registered spouse (wife) — isSpouseAdded already set in apply{} above,
                        // so we do NOT call updateBeneficiarySpouseAdded here (it would overwrite processed="N" with "U")

                        // Back-link: update the original member's spouseName with the new spouse's name
                        // so that when original member's form is viewed, Wife's/Husband's Name is filled.
                        val newSpouseName = listOfNotNull(ben.firstName?.trim(), ben.lastName?.trim())
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        if (newSpouseName.isNotBlank()) {
                            benRepo.getBeneficiaryRecord(selectedBenIdFromArgs, hhId)?.let { originalBen ->
                                // Only update if spouseName was blank (don't overwrite manually entered value)
                                if (originalBen.genDetails?.spouseName.isNullOrBlank()) {
                                    if (originalBen.genDetails == null) {
                                        originalBen.genDetails = BenRegGen(spouseName = newSpouseName)
                                    } else {
                                        originalBen.genDetails!!.spouseName = newSpouseName
                                    }
                                    originalBen.syncState           = SyncState.UNSYNCED
                                    originalBen.serverUpdatedStatus = 2
                                    originalBen.processed           = "U"
                                    originalBen.updatedDate         = System.currentTimeMillis()
                                    originalBen.updatedBy           = user.userName
                                    benRepo.persistRecord(originalBen, updateIfExists = true)
                                }
                            }
                        }
                    }
                    spouseLinkBenId?.let { linkedBenId ->
                        benRepo.updateBeneficiarySpouseAdded(hhId, linkedBenId, SyncState.UNSYNCED)
                        updateLinkedSpouseNameIfBlank(linkedBenId, ben)
                    }

                    // release-2.4: Nikshay missing-data disabled, re-enable later
                    // if (isDataUpdateFlow) {
                    //     benRepo.updateBenMissingDataStatus(ben.beneficiaryId)
                    // }

                    _state.postValue(State.SAVE_SUCCESS)

                } catch (e: Exception) {
                    Timber.e("saving Ben data failed!! $e")
                    _state.postValue(State.SAVE_FAILED)
                }
            }
        }
    }

    // ─── List updates ────────────────────────────────────────────────────
    fun updateListOnValueChanged(formId: Int, index: Int) {
        viewModelScope.launch {
            _listUpdateState.value = ListUpdateState.Updating
            dataset.updateList(formId, index)
            _listUpdateState.value = ListUpdateState.Updated(formId)
        }
    }

    fun resetListUpdateState() { _listUpdateState.value = ListUpdateState.Idle }

    // ─── Helpers ─────────────────────────────────────────────────────────
    fun getBenGender()  = if (this::ben.isInitialized) ben.gender else null
    fun getBenName()    = if (this::ben.isInitialized) "${ben.firstName} ${ben.lastName ?: ""}" else ""
    fun isHoFMarried()  = false  // StopTB has no HoF concept

    fun isDeathSelected(): Boolean {
        return dataset.isDeathSelected()
    }

    fun setImageUriToFormElement(dpUri: Uri) {
        dataset.setImageUriToFormElement(lastImageFormId, dpUri)
    }

    fun hasBeneficiaryPhoto(): Boolean = dataset.hasBeneficiaryPhoto()

    fun updateValueByIdAndReturnListIndex(id: Int, value: String?): Int {
        dataset.setValueById(id, value)
        return dataset.getIndexById(id)
    }

    fun getIndexOfAgeAtMarriage()   = dataset.getIndexOfAgeAtMarriage()
    fun getAgeAtMarriageLength(): Int = dataset.ageAtMarriage.value?.length ?: 0
    fun getIndexOfMaritalStatus()   = dataset.getIndexOfMaritalStatus()
    fun getIndexOfContactNumber()   = dataset.getIndexOfContactNumber()
    fun getIndexofTempraryNumber()  = dataset.getTempMobileNoStatus()
    fun getCurrentBenId(): Long = if (this::ben.isInitialized) ben.beneficiaryId else benIdFromArgs

    fun setRecordExist(b: Boolean) { _recordExists.value = b }
    fun enableEditMode() { dataset.enableEditMode() }

    private suspend fun findExistingSpouseLinkForFamilyMember(newBen: BenRegCache): Long? {
        if (isAddSpouseFromArgs == 1 || hhId <= 0L || benIdFromArgs != 0L) return null
        if (relToHeadId != 4 && relToHeadId != 5) return null

        val members = benRepo.getBenListFromHousehold(hhId).map { existing ->
            SpouseLinkSelector.Member(
                beneficiaryId = existing.beneficiaryId,
                genderId = existing.genderId,
                isSpouseAdded = existing.isSpouseAdded,
                isHouseholdHead = existing.familyHeadRelationPosition == 19,
                spouseName = existing.genDetails?.spouseName
            )
        }
        return SpouseLinkSelector.selectPartnerId(
            newBeneficiaryId = newBen.beneficiaryId,
            registeringWife = relToHeadId == 4,
            newSpouseFirstName = newBen.firstName,
            newSpouseFullName = newBen.fullName(),
            members = members
        )
    }

    private suspend fun copyLinkedMemberNameAsSpouse(linkedBenId: Long, newBen: BenRegCache) {
        if (!newBen.genDetails?.spouseName.isNullOrBlank()) return
        val linkedName = benRepo.getBeneficiaryRecord(linkedBenId, hhId)?.fullName() ?: return
        if (newBen.genDetails == null) {
            newBen.genDetails = BenRegGen(spouseName = linkedName)
        } else {
            newBen.genDetails!!.spouseName = linkedName
        }
    }

    private suspend fun updateLinkedSpouseNameIfBlank(linkedBenId: Long, newBen: BenRegCache) {
        val newSpouseName = newBen.fullName()?.takeIf { it.isNotBlank() } ?: return
        benRepo.getBeneficiaryRecord(linkedBenId, hhId)?.let { linkedBen ->
            linkedBen.isSpouseAdded = true
            if (linkedBen.genDetails?.spouseName.isNullOrBlank()) {
                if (linkedBen.genDetails == null) {
                    linkedBen.genDetails = BenRegGen(spouseName = newSpouseName)
                } else {
                    linkedBen.genDetails!!.spouseName = newSpouseName
                }
                linkedBen.syncState = SyncState.UNSYNCED
                linkedBen.serverUpdatedStatus = 2
                linkedBen.processed = "U"
                linkedBen.updatedDate = System.currentTimeMillis()
                linkedBen.updatedBy = user.userName
                benRepo.persistRecord(linkedBen, updateIfExists = true)
            }
        }
    }

    // ─── Preview ─────────────────────────────────────────────────────────
    suspend fun getFormPreviewData(): List<PreviewItem> = withContext(Dispatchers.Default) {
        val elements = dataset.listFlow.first()
        val out = mutableListOf<PreviewItem>()
        for (el in elements) {
            // Exclude HEADLINE elements
            if (el.inputType == InputType.HEADLINE) continue

            // Exclude Photo (IMAGE_VIEW)
            if (el.inputType == InputType.IMAGE_VIEW || el.id == 1) continue

            // Exclude unnecessary fields: date of registration (id 2), person from (id 1050), type of case finding (id 1051)
            if (el.id == 2 || el.id == 1050 || el.id == 1051) continue

            // Exclude optional fields
            if (!el.required) continue

            val display = when {
                el.value == null                                         -> "-"
                el.value is String && el.value.toString().isBlank()     -> "-"
                el.value is String && el.value.toString().contains(",") ->
                    el.value.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
                else -> el.value.toString()
            }

            if (display == "-") continue

            val trimmed = if (display.length > 400) display.substring(0, 400) + "…" else display
            out.add(PreviewItem(label = el.title ?: "", value = trimmed, isImage = false))
        }
        out
    }

    val hhList: Flow<List<HouseholdBasicCache>>
        get() {
            val location = preferenceDao.getLocationRecord()
            val selectedVillage = location?.village?.id ?: 0
            return benRepo.getHouseholds(selectedVillage)
        }

    fun linkBenToHousehold(hhId: Long, relationPos: Int, relationName: String) {
        viewModelScope.launch {
            benRepo.linkBenToHousehold(benIdFromArgs, hhId, relationPos, relationName)
        }
    }

    suspend fun getBenFromId(benId: Long): BenRegCache? {
        return benRepo.getBenFromId(benId)
    }

    suspend fun getHouseholdMembers(hhId: Long): List<BenRegCache> =
        benRepo.getBenListFromHousehold(hhId)

    fun enableFieldEditAndGetIndex(formId: Int): Int {
        dataset.enableFieldEdit(formId)
        return dataset.getIndexById(formId)
    }

    override fun onCleared() {
        super.onCleared()
        isOtpVerified = false
        isConsentAgreed = false
    }
}
