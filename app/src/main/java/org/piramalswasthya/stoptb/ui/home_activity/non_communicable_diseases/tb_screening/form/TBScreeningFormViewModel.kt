package org.piramalswasthya.stoptb.ui.home_activity.non_communicable_diseases.tb_screening.form

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.configuration.KeyPopulationRiskFactorAutoSelect
import org.piramalswasthya.stoptb.configuration.TBScreeningDataset
import org.piramalswasthya.stoptb.configuration.tb.TbReferralRules
import org.piramalswasthya.stoptb.configuration.tb.TbTokenRules
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.getAgeGenderDisplayString
import org.piramalswasthya.stoptb.repositories.BenRepo
import org.piramalswasthya.stoptb.repositories.VitalRepo
import org.piramalswasthya.stoptb.repositories.tb.TbLocalRepo
import org.piramalswasthya.stoptb.repositories.tb.TbPushRepo
import org.piramalswasthya.stoptb.utils.Log
import org.piramalswasthya.stoptb.utils.suspendRunCatching
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class TBScreeningFormViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val preferenceDao: PreferenceDao,
    @ApplicationContext private val context: Context,
    private val tbLocalRepo: TbLocalRepo,
    private val tbPushRepo: TbPushRepo,
    private val benRepo: BenRepo,
    private val vitalRepo: VitalRepo
) : ViewModel() {
    // Re-resolved in init and before saving: the nav arg can be a temp ID the push has replaced.
    var benId =
        TBScreeningFormFragmentArgs.fromSavedStateHandle(savedStateHandle).benId
        private set(value) {
            if (field == value) return
            field = value
            // Saved so a form restored after process death uses the server ID, not the temp ID.
            viewModelScope.launch(Dispatchers.Main) { savedStateHandle["benId"] = value }
        }
    var benRegId: Long = 0L
    val viewOnly =
        TBScreeningFormFragmentArgs.fromSavedStateHandle(savedStateHandle).viewOnly
    val autoFlow =
        TBScreeningFormFragmentArgs.fromSavedStateHandle(savedStateHandle).autoFlow
    private val syncImmediately =
        TBScreeningFormFragmentArgs.fromSavedStateHandle(savedStateHandle).syncImmediately

    enum class State {
        IDLE, SAVING, SAVE_SUCCESS, SAVE_FAILED
    }

    private val _state = MutableLiveData(State.IDLE)
    val state: LiveData<State>
        get() = _state

    private val _benName = MutableLiveData<String>()
    val benName: LiveData<String>
        get() = _benName
    private val _benAgeGender = MutableLiveData<String>()
    val benAgeGender: LiveData<String>
        get() = _benAgeGender

    private val _recordExists = MutableLiveData<Boolean>()
    val recordExists: LiveData<Boolean>
        get() = _recordExists

    /** Which beneficiary's token the header follows; null until the screening is saved. */
    private data class TokenWatch(val benId: Long, val referredForXray: Boolean?)

    private val tokenWatch = MutableStateFlow<TokenWatch?>(null)

    /** Token row of the patient header: hidden, "Fetching your token number…", or the token. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val tokenState: LiveData<TbTokenRules.TokenState> = tokenWatch
        .flatMapLatest { watch ->
            if (watch == null) flowOf(TbTokenRules.TokenState.Hidden)
            else benRepo.getTokenIdFlow(watch.benId).map { tokenId ->
                TbTokenRules.tokenState(screeningSaved = true, watch.referredForXray, tokenId)
            }
        }
        .distinctUntilChanged()
        .asLiveData()

    //    private lateinit var user: UserDomain
    private val dataset =
        TBScreeningDataset(context, preferenceDao.getCurrentLanguage())
    val formList = dataset.listFlow

    private lateinit var tbScreeningCache: TBScreeningCache
    var capturedLatitude: Double? = null
    var capturedLongitude: Double? = null
    var capturedAddress: String? = preferenceDao.getLocationRecord()?.let {
        listOf(it.village.name, it.block.name, it.district.name, it.state.name)
            .filter { name -> name.isNotBlank() }
            .distinct()
            .joinToString(", ")
    }

    init {
        viewModelScope.launch {
            //Resolve the current beneficiary ID to load the correct beneficiary's data when the form opens.
            benId = benRepo.resolveCurrentBenId(benId)
            val ben = benRepo.getBenFromId(benId)?.also { ben ->
                benRegId = ben.benRegId
                _benName.value =
                    "${ben.firstName} ${if (ben.lastName == null) "" else ben.lastName}"
                _benAgeGender.value = ben.getAgeGenderDisplayString()
                tbScreeningCache = TBScreeningCache(
                    benId = ben.beneficiaryId,
                )
            }

            tbLocalRepo.getTBScreening(benId)?.let {
                tbScreeningCache = it
                _recordExists.value = true
                tokenWatch.value = TokenWatch(benId, referredForXray(ben, it))
            } ?: run {
                _recordExists.value = false
            }

            val isContact = ben?.let {
                tbLocalRepo.isContactOfKnownTbPatient(it.beneficiaryId, it.householdId)
            } == true
            dataset.setContactOfKnownTbPatient(isContact)
            if (isContact && ben != null) {
                tbLocalRepo.applyKnownTbContactRiskFactors(ben.householdId)
                if (_recordExists.value == true) {
                    tbLocalRepo.getTBScreening(benId)?.let { tbScreeningCache = it }
                }
            }

            dataset.setVitalRiskFactors(vitalRepo.getVitals(benId)?.keyPopulationRiskFactors)
            val residentialArea = ben?.let { resolveResidentialArea(it) }
            dataset.setUpPage(
                ben,
                if (recordExists.value == true) tbScreeningCache else null,
                residentialArea?.label,
                residentialArea?.id
            )
        }
    }

    /**
     * Picks up an age, residential-area, or household TB-confirmation change.
     * Returns true when the Key Population selection changed.
     */
    suspend fun refreshAutoSelectedRiskFactors(): Boolean {
        val ben = benRepo.getBenFromId(benId) ?: return false
        val isContact = tbLocalRepo.isContactOfKnownTbPatient(ben.beneficiaryId, ben.householdId)
        dataset.setContactOfKnownTbPatient(isContact)
        if (isContact) {
            tbLocalRepo.applyKnownTbContactRiskFactors(ben.householdId)
            if (_recordExists.value == true) {
                tbLocalRepo.getTBScreening(benId)?.let { tbScreeningCache = it }
            }
        }
        if (_recordExists.value != true) {
            _benAgeGender.postValue(ben.getAgeGenderDisplayString())
        }
        val residentialArea = resolveResidentialArea(ben)
        return dataset.refreshAutoSelectedRiskFactors(
            ben,
            residentialArea.label,
            residentialArea.id
        )
    }

    suspend fun applyFormValueChange(formId: Int, index: Int) {
        dataset.updateList(formId, index)
    }

    private suspend fun resolveResidentialArea(ben: BenRegCache): KeyPopulationRiskFactorAutoSelect.ResidentialArea {
        val household = ben.householdId?.takeIf { it > 0L }?.let { benRepo.getHousehold(it) }
        return KeyPopulationRiskFactorAutoSelect.resolveResidentialArea(
            benLabel = ben.residentialArea,
            benId = ben.residentialAreaId,
            householdLabel = household?.details?.residentialArea,
            householdId = household?.details?.residentialAreaId
        )
    }

    fun updateListOnValueChanged(formId: Int, index: Int) {
        viewModelScope.launch {
            dataset.updateList(formId, index)
        }

    }

    fun getSubmitAlertMessage(): String? = dataset.getPresumptiveTbAlert()

    /**
     * After a successful save the form stays open, read-only, so the header can show the token
     * once the X-ray order brings it. IDLE so a re-created view does not handle the save again.
     */
    fun onSaveSuccessHandled() {
        _state.value = State.IDLE
        _recordExists.value = true
    }

    /**
     * Whether the saved screening referred for X-ray, whose order brings the token. Screenings
     * pulled from the server may lack the flag; then the referral rule decides (X-ray unless
     * pregnant), as at save time.
     */
    private suspend fun referredForXray(ben: BenRegCache?, screening: TBScreeningCache): Boolean =
        screening.referredForDigitalChestXray ?: !TbReferralRules.isPregnant(
            ben,
            vitalRepo.getVitals(benId)?.keyPopulationRiskFactors,
            screening.keyPopulationRiskFactors
        )

    fun saveForm() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    _state.postValue(State.SAVING)
                    // Re-resolve the current beneficiary ID before submitting to ensure data is saved against the correct beneficiary.
                    benId = benRepo.resolveCurrentBenId(benId)
                    if (tbScreeningCache.benId != benId) {
                        tbScreeningCache = tbScreeningCache.copy(benId = benId)
                    }
                    dataset.mapValues(tbScreeningCache, 1)
                    /*Log.d("TBScreeningFormViewModel", "tbScreeningCache: $tbScreeningCache")*/
                    tbScreeningCache.latitude = capturedLatitude
                    tbScreeningCache.longitude = capturedLongitude
                    tbScreeningCache.address = capturedAddress
                    tbScreeningCache.syncState = SyncState.UNSYNCED

                    // The screening row is written inside initializeDiagnostics(), after
                    // it has computed the referral flags that belong on the same row. Saving here
                    // as well would write the row twice, once without those flags.
                    initializeDiagnostics(tbScreeningCache)

                    if (syncImmediately) {
                        suspendRunCatching { tbPushRepo.pushUnSyncedTBScreeningRecords() }
                            .onFailure { failure -> Timber.e(failure, "Immediate sync failed, will sync in background") }
                    }
                    // Set by initializeDiagnosticsAndPush() above.
                    tokenWatch.value = TokenWatch(benId, tbScreeningCache.referredForDigitalChestXray)
                    _state.postValue(State.SAVE_SUCCESS)
                } catch (e: CancellationException) {
                    // Leaving the form mid-save must not be reported as either success or
                    // failure - the screen is going away. CancellationException is an Exception
                    // in Kotlin, so without this it would be caught below and the user would be
                    // told the record saved.
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "saving tb screening data failed!!")
                    /*Log.d("TBScreeningFormViewModel", "saving tb screening data failed!!")*/
                    _state.postValue(State.SAVE_FAILED)
                }
            }
        }
    }

    /**
     * Writes the screening row and its derived diagnostics row. The server makes the referred
     * orders from the uploaded screening.
     *
     * The two writes deliberately propagate. This used to be wrapped end-to-end in
     * `catch (e: Exception) { Timber.e(...) }`, which swallowed a failed
     * [TbLocalRepo.saveTBScreening] and let [saveForm] post SAVE_SUCCESS anyway - the user was told
     * the screening was saved when nothing had been written, and on an offline camp device
     * there is no second copy.
     */
    private suspend fun initializeDiagnostics(tbScreeningCache: TBScreeningCache) {
        val isPresumptive = TBScreeningDataset.TbScreeningUtils.isPresumptive(tbScreeningCache) == true
        val isPregnant = TbReferralRules.isPregnant(
            benRepo.getBenFromId(benId),
            vitalRepo.getVitals(benId)?.keyPopulationRiskFactors,
            tbScreeningCache.keyPopulationRiskFactors
        )
        val referrals = TbReferralRules.referrals(isPresumptive, isPregnant)
        val refersXray = referrals.xray
        val refersTruenat = referrals.trueNat

        tbScreeningCache.referredForDigitalChestXray = refersXray
        tbScreeningCache.referredForSputumCollection = refersTruenat
        tbLocalRepo.saveTBScreening(tbScreeningCache)

        // The server creates the referred orders from the uploaded screening, so this tablet
        // places none and writes no order status: the real one arrives with the order through
        // the changes feed. A PENDING written here with no order id would never be replaced if
        // the server made no order.
        var currentDiag = tbLocalRepo.getTBDiagnosticsById(benId) ?: TBDiagnosticsCache(
            benId = benId,
            syncState = SyncState.UNSYNCED
        )
        if (refersXray) {
            currentDiag = currentDiag.copy(isReferredForDigitalChestXray = true)
        }
        tbLocalRepo.saveTBDiagnostics(currentDiag)
    }

    fun resetState() {
        _state.value = State.IDLE
    }

    fun getIndexOfDate(): Int        = dataset.getIndexOfDate()
    fun getIndexOfAsymptomatic(): Int = dataset.getIndexOfAsymptomatic()
    fun getIndexOfKeyPopulationRiskFactors(): Int = dataset.getIndexOfKeyPopulationRiskFactors()
}

