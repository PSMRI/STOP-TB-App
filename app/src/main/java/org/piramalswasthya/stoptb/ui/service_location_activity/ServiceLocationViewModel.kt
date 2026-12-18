package org.piramalswasthya.stoptb.ui.service_location_activity

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.Languages

import org.piramalswasthya.stoptb.helpers.Languages.ASSAMESE
import org.piramalswasthya.stoptb.helpers.Languages.ENGLISH
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.model.VillageDefaults
import org.piramalswasthya.stoptb.repositories.tb.CampConfigResult
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceConfigRepo
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceModes
import org.piramalswasthya.stoptb.repositories.tb.GovernmentStates
import javax.inject.Inject

@HiltViewModel
class ServiceTypeViewModel @Inject constructor(
    private val pref: PreferenceDao,
    private val campConfigRepo: CampDeviceConfigRepo,
) : ViewModel() {

    enum class State {
        IDLE,
        LOADING,
        SUCCESS
    }

    private lateinit var stateDropdownEntry: String
    val stateList: Array<String>
        get() = arrayOf(stateDropdownEntry)

    private lateinit var districtDropdownEntry: String
    val districtList: Array<String>
        get() = arrayOf(districtDropdownEntry)

    private lateinit var blockDropdownEntry: String
    val blockList: Array<String>
        get() = arrayOf(blockDropdownEntry)

    private lateinit var tuDropdownEntries: Array<String>
    val tuList: Array<String>
        get() = tuDropdownEntries

    private lateinit var healthFacilityDropdownEntries: Array<String>
    val healthFacilityList: Array<String>
        get() = healthFacilityDropdownEntries

    private lateinit var villageDropdownEntries: Array<String>
    val villageList: Array<String>
        get() = villageDropdownEntries

    private lateinit var _userName: String
    val userName: String
        get() = _userName

    private var _selectedVillage: LocationEntity? = null
    val selectedVillage: LocationEntity?
        get() = _selectedVillage
    private var _selectedTu: LocationEntity? = null
    val selectedTu: LocationEntity?
        get() = _selectedTu
    private var _selectedHealthFacility: LocationEntity? = null
    val selectedHealthFacility: LocationEntity?
        get() = _selectedHealthFacility
    private var selectedTuIndices = linkedSetOf<Int>()
    private var selectedHealthFacilityIndices = linkedSetOf<Int>()
    // Same text as the village's dropdown entry (with its TU / Facility), so the field matches the list.
    val selectedVillageName: String?
        get() = selectedVillage?.let { village -> withLocation(village, village.localizedName()) }
    val selectedTuName: String?
        get() = selectedTu?.localizedName()
    val selectedHealthFacilityName: String?
        get() = selectedHealthFacility?.localizedName()


    // Pincode / Residential Area for the selected village: backend master value (getUserDetail) where it
    // has one, otherwise the value entered earlier on this device (pre-filled, still editable here).
    private var _selectedVillageDefaults: VillageDefaults? = null
    val selectedVillageDefaults: VillageDefaults?
        get() = _selectedVillageDefaults

    // Backend master values for the selected village; these are shown locked on the page.
    val selectedVillageMasterDefaults: VillageDefaults?
        get() = _selectedVillage?.let { village -> pref.getVillageMasterDefaults(village.id) }

    // Camp devices: shown in camp mode only. Read from the camp hub; the last answer is shown
    // read-only while the hub can't be reached.
    val showCampDevices: Boolean
        get() = pref.isCampModeEnabled()

    private var campHubState = CampHubState.LOADING
    private var campConfig: CampDeviceModes? = null
    private var campConfigSeenAt: Long? = null
    /** A save timed out, so the hub may hold the new value: re-read it before trusting [campConfig]. */
    var campConfigUncertain = false
        private set
    private var selectedCampModes: CampDeviceModes? = null
    private var governmentStates: GovernmentStates? = null
    private val _campPanel = MutableLiveData<CampPanelUi>()
    val campPanel: LiveData<CampPanelUi>
        get() = _campPanel

    fun selectXrayDevice(integrated: Boolean) {
        val current = selectedCampModes ?: campConfig ?: return
        selectedCampModes = current.copy(xrayIntegrated = integrated)
        publishCampPanel()
    }

    fun selectTruenatDevice(integrated: Boolean) {
        val current = selectedCampModes ?: campConfig ?: return
        selectedCampModes = current.copy(truenatIntegrated = integrated)
        publishCampPanel()
    }

    private var campLoadStarted = false

    /** Reads the hub once per screen; a recreated activity just gets the current state again. */
    fun loadCampDevices() {
        if (!showCampDevices) return
        if (campLoadStarted) {
            publishCampPanel()
            return
        }
        campLoadStarted = true
        campConfigRepo.cachedConfig()?.let { (config, seenAt) ->
            if (campConfig == null) {
                campConfig = config
                campConfigSeenAt = seenAt
            }
        }
        campHubState = CampHubState.LOADING
        publishCampPanel()
        viewModelScope.launch {
            applyCampResult(campConfigRepo.loadConfig())
        }
        // The state default only adds a hint, so a failed call just leaves it out.
        viewModelScope.launch {
            campConfigRepo.loadGovernmentStates()?.let { states ->
                governmentStates = states
                publishCampPanel()
            }
        }
    }

    private fun applyCampResult(result: CampConfigResult) {
        when (result) {
            is CampConfigResult.Loaded -> {
                campHubState = CampHubState.ONLINE
                campConfigUncertain = false
                campConfig = result.modes
                campConfigSeenAt = System.currentTimeMillis()
            }
            CampConfigResult.NotConfigured -> campHubState = CampHubState.NOT_CONFIGURED
            // A refused save leaves the hub's values in place; a refused read is shown read-only.
            is CampConfigResult.Rejected -> {
                selectedCampModes = null
                if (campHubState == CampHubState.LOADING) campHubState = CampHubState.OFFLINE
            }
            // A failed save keeps the pick editable so the next Submit tries the hub again.
            is CampConfigResult.Unavailable -> if (campHubState == CampHubState.LOADING) campHubState = CampHubState.OFFLINE
        }
        publishCampPanel()
    }

    private fun publishCampPanel() {
        // States are matched by their English name, as the hub lists them.
        val stateDefault = governmentStates?.defaultFor(if (::user.isInitialized) user.state.name else null)
        _campPanel.value = CampDevicePanel.build(
            campHubState, campConfig, campConfigSeenAt, selectedCampModes,
            stateDefault = stateDefault,
            stateName = if (::stateDropdownEntry.isInitialized) stateDropdownEntry else null,
        )
    }

    /** The device change to save before the village, or null when nothing needs saving. */
    fun pendingCampChange(): Pair<CampDeviceModes, CampDeviceModes>? {
        if (!showCampDevices || campHubState != CampHubState.ONLINE) return null
        val config = campConfig ?: return null
        val selected = selectedCampModes ?: return null
        return if (CampDevicePanel.needsSave(config, selected)) config to selected else null
    }

    /** [change] is the pair from [pendingCampChange] taken at Submit, so later picks can't slip in. */
    fun switchWarning(change: Pair<CampDeviceModes, CampDeviceModes>): SwitchWarning? =
        CampDevicePanel.switchWarning(change.first, change.second)

    /** Saves the devices changed in [change] on the hub; the others keep their mode there. */
    suspend fun saveCampDevices(change: Pair<CampDeviceModes, CampDeviceModes>): CampConfigResult {
        val (current, selected) = change
        val result = campConfigRepo.saveConfig(current, selected)
        if (result is CampConfigResult.Loaded && selectedCampModes == selected) selectedCampModes = null
        applyCampResult(result)
        if (result is CampConfigResult.Unavailable) {
            campConfigUncertain = true
            viewModelScope.launch { confirmCampConfig() }
        }
        return result
    }

    /** Re-reads the hub after an unanswered save; false while its value is still unknown. */
    suspend fun confirmCampConfig(): Boolean {
        if (!campConfigUncertain) return true
        applyCampResult(campConfigRepo.loadConfig())
        return !campConfigUncertain
    }

    private val _state = MutableLiveData(State.LOADING)
    val state: LiveData<State>
        get() = _state


    private var currentLocation: LocationRecord? = null
    private lateinit var user: User
    private val tus: List<LocationEntity>
        get() = user.tus.orEmpty()
    private val healthFacilities: List<LocationEntity>
        get() = user.healthFacilities.orEmpty()

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                user = pref.getLoggedInUser()!!
                _userName = user.name
                currentLocation = pref.getLocationRecord()
                _selectedVillage = currentLocation?.village
                _selectedVillageDefaults = _selectedVillage?.let { pref.getVillageDefaults(it.id) }
                _selectedTu = currentLocation?.tu
                _selectedHealthFacility = currentLocation?.healthFacility
                // TU and Health Facility are hidden on this screen: every one assigned to the user is selected.
                selectedTuIndices = tus.indices.toCollection(linkedSetOf())
                selectedHealthFacilityIndices = healthFacilities.indices.toCollection(linkedSetOf())
                _selectedTu = currentLocation?.tu?.takeIf { primary ->
                    selectedTuIndices.any { index -> tus[index].id == primary.id }
                } ?: selectedTuIndices.firstOrNull()?.let { tus[it] }
                _selectedHealthFacility = currentLocation?.healthFacility?.takeIf { primary ->
                    selectedHealthFacilityIndices.any { index -> healthFacilities[index].id == primary.id }
                } ?: selectedHealthFacilityIndices.firstOrNull()?.let { healthFacilities[it] }
                when (pref.getCurrentLanguage()) {
                    ENGLISH -> {
                        stateDropdownEntry = user.state.name
                        districtDropdownEntry = user.district.name
                        blockDropdownEntry = user.block.name
                        tuDropdownEntries = tus.map { it.name }.toTypedArray()
                        healthFacilityDropdownEntries =
                            healthFacilities.map { it.name }.toTypedArray()
                        villageDropdownEntries = user.villages.map { withLocation(it, it.name) }.toTypedArray()

                    }

                   Languages.HINDI -> {
                        stateDropdownEntry =
                            user.state.let { it.nameHindi ?: it.name }
                        districtDropdownEntry =
                            user.district.let { it.nameHindi ?: it.name }
                        blockDropdownEntry =
                            user.block.let { it.nameHindi ?: it.name }
                        tuDropdownEntries =
                            tus.map { it.nameHindi ?: it.name }.toTypedArray()
                        healthFacilityDropdownEntries =
                            healthFacilities.map { it.nameHindi ?: it.name }.toTypedArray()
                        villageDropdownEntries =
                            user.villages.map { withLocation(it, it.nameHindi ?: it.name) }.toTypedArray()
                    }

                    ASSAMESE -> {
                        stateDropdownEntry =
                            user.state.let { it.nameAssamese ?: it.name }
                        districtDropdownEntry =
                            user.district.let { it.nameAssamese ?: it.name }
                        blockDropdownEntry =
                            user.block.let { it.nameAssamese ?: it.name }
                        tuDropdownEntries =
                            tus.map { it.nameAssamese ?: it.name }.toTypedArray()
                        healthFacilityDropdownEntries =
                            healthFacilities.map { it.nameAssamese ?: it.name }.toTypedArray()
                        villageDropdownEntries =
                            user.villages.map { withLocation(it, it.nameAssamese ?: it.name) }.toTypedArray()
                    }

                }

            }
            _state.value = State.SUCCESS
        }
    }

    fun isLocationSet(): Boolean {
        return if (state.value == State.LOADING)
            false
        else
            currentLocation?.let { pref.getVillageDefaults(it.village.id)?.isComplete == true } == true &&
                    (!showCampDevices || campConfigRepo.isConfirmedToday(user.userId))
    }

    fun setVillage(i: Int) {
        _selectedVillage = user.villages[i]
        _selectedVillageDefaults = pref.getVillageDefaults(user.villages[i].id)

    }

    fun setTu(i: Int) {
        _selectedTu = tus[i]
        selectedTuIndices = linkedSetOf(i)
    }

    fun setHealthFacility(i: Int) {
        _selectedHealthFacility = healthFacilities[i]
        selectedHealthFacilityIndices = linkedSetOf(i)
    }

    fun selectedTuIndices(): Set<Int> = selectedTuIndices
    fun selectedHealthFacilityIndices(): Set<Int> = selectedHealthFacilityIndices
    fun selectedTuCount(): Int = selectedTuIndices.size
    fun isFacilitySelectionEnabled(): Boolean = selectedTuIndices.isNotEmpty() || !isTuRequired()
    fun selectedTuLabels(): String = selectedTuIndices.sorted().mapNotNull { tuList.getOrNull(it) }.joinToString(", ")
    fun selectedHealthFacilityLabels(): String = selectedHealthFacilityIndices.sorted().mapNotNull { healthFacilityList.getOrNull(it) }.joinToString(", ")
    fun selectTus(indices: Set<Int>) {
        val normalizedIndices = indices.filter { it in tus.indices }.toSet()
        val tuSelectionChanged = normalizedIndices != selectedTuIndices
        selectedTuIndices = normalizedIndices.toCollection(linkedSetOf())
        _selectedTu = selectedTuIndices.firstOrNull()?.let { tus[it] }
        if (tuSelectionChanged) {
            // Facility options are scoped to the logged-in user's TU assignment. A TU change clears stale choices.
            selectedHealthFacilityIndices.clear()
            _selectedHealthFacility = null
        }
    }
    fun selectHealthFacilities(indices: Set<Int>) {
        if (!isFacilitySelectionEnabled()) return
        selectedHealthFacilityIndices = indices.filter { it in healthFacilities.indices }.toCollection(linkedSetOf())
        _selectedHealthFacility = selectedHealthFacilityIndices.firstOrNull()?.let { healthFacilities[it] }
    }

    fun isTuRequired(): Boolean = tus.isNotEmpty()

    fun isHealthFacilityRequired(): Boolean = healthFacilities.isNotEmpty()

    fun saveCurrentLocation(pinCode: String, residentialAreaId: Int) {
        val village = selectedVillage!!
        // New beneficiaries take the TU / facility saved here, so use the ones this village belongs to.
        // Without a match from getUserDetail, keep the earlier choice.
        val assignment = user.villageAssignments?.get(village.id)
        val villageTu = assignment?.tuId?.let { tuId -> tus.firstOrNull { it.id == tuId } }
        val villageHealthFacility = assignment?.healthFacilityId
            ?.let { facilityId -> healthFacilities.firstOrNull { it.id == facilityId } }
        val locationRecord = LocationRecord(
            country = LocationEntity(1, "India"),
            state = user.state,
            district = user.district,
            block = user.block,
            tu = villageTu ?: selectedTu,
            healthFacility = villageHealthFacility ?: selectedHealthFacility,
            village = village
        )
        pref.saveLocationRecord(locationRecord)
        pref.saveSelectedTuAndFacilityIds(
            selectedTuIndices.mapNotNull { tus.getOrNull(it)?.id }.toSet(),
            selectedHealthFacilityIndices.mapNotNull { healthFacilities.getOrNull(it)?.id }.toSet()
        )
        pref.saveVillageDefaults(
            locationRecord.village.id,
            VillageDefaults(pinCode = pinCode, residentialAreaId = residentialAreaId)
        )
        // Submitting this screen in camp mode is today's camp setup confirmation.
        if (showCampDevices) campConfigRepo.markConfirmedToday(user.userId)
    }

    /** "Village [TU / Facility]" when getUserDetail sent a TU or facility for the village, else just [name]. */
    private fun withLocation(village: LocationEntity, name: String): String =
        user.villageLocationLabels?.get(village.id)?.let { label -> "$name [$label]" } ?: name

    private fun LocationEntity.localizedName(): String {
        return when (pref.getCurrentLanguage()) {
            ENGLISH -> name
            Languages.HINDI -> nameHindi ?: name
            ASSAMESE -> nameAssamese ?: name
        }
    }

}
