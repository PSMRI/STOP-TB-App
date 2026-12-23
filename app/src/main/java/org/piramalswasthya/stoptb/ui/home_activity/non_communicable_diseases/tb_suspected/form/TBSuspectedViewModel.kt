package org.piramalswasthya.stoptb.ui.home_activity.non_communicable_diseases.tb_suspected.form

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.configuration.SuspectedTBDataset
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.getAgeGenderDisplayString
import org.piramalswasthya.stoptb.repositories.BenRepo
import org.piramalswasthya.stoptb.repositories.VitalRepo
import org.piramalswasthya.stoptb.repositories.tb.TbLocalRepo
import org.piramalswasthya.stoptb.utils.suspendRunCatching
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class TBSuspectedViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    preferenceDao: PreferenceDao,
    @ApplicationContext context: Context,
    private val tbLocalRepo: TbLocalRepo,
    private val benRepo: BenRepo,
    private val vitalRepo: VitalRepo
) : ViewModel() {
    val benId =
        TBSuspectedFragmentArgs.fromSavedStateHandle(savedStateHandle).benId
    val viewOnly = true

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

    //    private lateinit var user: UserDomain
    private val dataset =
        SuspectedTBDataset(context, preferenceDao.getCurrentLanguage())
    val formList = dataset.listFlow

    private lateinit var tbSuspected: TBSuspectedCache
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
            val ben = benRepo.getBenFromId(benId)?.also { ben ->
                _benName.value =
                    "${ben.firstName} ${if (ben.lastName == null) "" else ben.lastName}"
                _benAgeGender.value = ben.getAgeGenderDisplayString()
                tbSuspected = TBSuspectedCache(
                    benId = ben.beneficiaryId,
                )
            }
            val tbScreening = tbLocalRepo.getTBScreening(benId)
            val tbDiagnostics = tbLocalRepo.getTBDiagnostics(benId)

            tbLocalRepo.getTBSuspected(benId)?.let {
                tbSuspected = it
                _recordExists.value = isFullFormSubmitted(it)
            } ?: run {
                _recordExists.value = false
            }

            dataset.setUpPage(
                ben,
                tbScreening,
                tbDiagnostics,
                if (::tbSuspected.isInitialized) tbSuspected else null,
                vital = vitalRepo.getVitals(benId)
            )

        }
    }

    fun updateListOnValueChanged(formId: Int, index: Int) {
        viewModelScope.launch {
            dataset.updateList(formId, index)
        }

    }

    fun saveForm() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                suspendRunCatching {
                    _state.postValue(State.SAVING)
                    dataset.mapValues(tbSuspected, 1)
                    tbSuspected.latitude = capturedLatitude
                    tbSuspected.longitude = capturedLongitude
                    tbSuspected.address = capturedAddress
                    tbLocalRepo.saveTBSuspected(tbSuspected)
                    _state.postValue(State.SAVE_SUCCESS)
                }.onFailure { failure ->
                    Timber.d("saving TB Suspected data failed due to $failure")
                    _state.postValue(State.SAVE_FAILED)
                }
            }
        }
    }

    fun resetState() {
        _state.value = State.IDLE
    }

    fun getAlerts(): String? {
        return dataset.getAlerts()
    }

    private fun isFullFormSubmitted(cache: TBSuspectedCache): Boolean {
        return !cache.visitLabel.isNullOrBlank()
    }

    fun markAsConfirmed() {
        viewModelScope.launch {
            tbSuspected.isConfirmed = true
            tbLocalRepo.saveTBSuspected(tbSuspected)
        }
    }

}

