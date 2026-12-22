package org.piramalswasthya.stoptb.configuration

import android.content.Context
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.GeneralOpdCache
import org.piramalswasthya.stoptb.model.GeneralOpdDrugStatus
import org.piramalswasthya.stoptb.model.InputType

class GeneralOpdDataset(context: Context, currentLanguage: Languages) : Dataset(context, currentLanguage) {
    // Keep canonical complaint names for ID resolution; translated legacy arrays
    // contain a different list. These defaults never enter the API master cache.
    private val fallbackChiefComplaints = OptionOrdering.sortChiefComplaints(
        englishResources.getStringArray(R.array.general_opd_chief_complaint_array).toList()
    ).toTypedArray()

    private val chiefComplaint = FormElement(
        id = 1,
        inputType = InputType.CHECKBOXES,
        title = resources.getString(R.string.chief_complaint),
        arrayId = R.array.general_opd_chief_complaint_array,
        entries = fallbackChiefComplaints.copyOf(),
        required = false,
        hasDependants = true,
        showAsMultiSelectDialog = true,
        enableSearchInMultiSelect = true
    )

    // Shown, and mandatory, only while a chief complaint is selected (PRD 5.3).
    private val drugStatus = FormElement(
        id = 2,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.general_opd_drug_status),
        arrayId = R.array.general_opd_drug_status_array,
        entries = resources.getStringArray(R.array.general_opd_drug_status_array),
        required = true,
        hasDependants = true
    )

    private val englishDrugStatuses = englishResources.getStringArray(R.array.general_opd_drug_status_array)

    suspend fun setUpPage(saved: GeneralOpdCache?) {
        val entries = OptionOrdering.sortChiefComplaints(
            (chiefComplaint.entries.orEmpty().toList() + saved?.chiefComplaints.orEmpty()).distinct()
        ).toTypedArray()
        chiefComplaint.entries = entries
        chiefComplaint.value = saved?.chiefComplaints?.mapNotNull { name ->
            entries.indexOf(name).takeIf { it >= 0 }
        }?.takeIf { it.isNotEmpty() }?.joinToString("|")
        drugStatus.value = saved?.drugStatus?.let { englishDrugStatuses.indexOf(it) }
            ?.let { drugStatus.entries?.getOrNull(it) }
        drugStatus.errorText = null
        setUpPage(if (hasChiefComplaint()) listOf(chiefComplaint, drugStatus) else listOf(chiefComplaint))
    }

    fun setChiefComplaintEntries(entries: List<String>) {
        chiefComplaint.entries = if (!GeneralOpdMasterConfig.USE_API_MASTERS || entries.isEmpty()) {
            fallbackChiefComplaints.copyOf()
        } else {
            OptionOrdering.sortChiefComplaints(entries).toTypedArray()
        }
    }

    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        if (formId != chiefComplaint.id) return -1
        // Removing the radio also clears its value, so a later re-selection starts unanswered.
        return triggerDependants(
            source = chiefComplaint,
            passedIndex = if (hasChiefComplaint()) 1 else 0,
            triggerIndex = 1,
            target = drugStatus
        )
    }

    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        val entries = chiefComplaint.entries.orEmpty()
        val cache = cacheModel as GeneralOpdCache
        cache.chiefComplaints = chiefComplaint.value?.split("|")
            ?.mapNotNull { it.toIntOrNull()?.let(entries::getOrNull) }
            ?.takeIf { it.isNotEmpty() }
        cache.drugStatus = selectedDrugStatus()
    }

    fun hasChiefComplaint() = !chiefComplaint.value.isNullOrBlank()

    /** The selected status in English ([org.piramalswasthya.stoptb.model.GeneralOpdDrugStatus]), or null. */
    fun selectedDrugStatus(): String? {
        if (!hasChiefComplaint()) return null
        val index = drugStatus.entries?.indexOf(drugStatus.value) ?: -1
        return englishDrugStatuses.getOrNull(index)
    }

    fun isDrugGiven() = selectedDrugStatus() == GeneralOpdDrugStatus.GIVEN

    /**
     * A read-only copy of the Drug Status radio with the stored (English) status selected in the
     * current language, for a saved record; null when the record has no status.
     */
    fun savedDrugStatusElement(stored: String?): FormElement? {
        val value = stored?.takeIf { it.isNotBlank() } ?: return null
        val label = drugStatus.entries?.getOrNull(englishDrugStatuses.indexOf(value)) ?: value
        val entries: Array<String> = drugStatus.entries ?: emptyArray()
        return drugStatus.copy(
            entries = if (label in entries) entries else entries + label,
            value = label,
            required = false,
            errorText = null,
            isEnabled = false
        )
    }
}
