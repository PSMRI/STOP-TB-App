package org.piramalswasthya.stoptb.configuration

import android.content.Context
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.GeneralOpdCache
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

    suspend fun setUpPage(saved: GeneralOpdCache?) {
        val entries = OptionOrdering.sortChiefComplaints(
            (chiefComplaint.entries.orEmpty().toList() + saved?.chiefComplaints.orEmpty()).distinct()
        ).toTypedArray()
        chiefComplaint.entries = entries
        chiefComplaint.value = saved?.chiefComplaints?.mapNotNull { name ->
            entries.indexOf(name).takeIf { it >= 0 }
        }?.takeIf { it.isNotEmpty() }?.joinToString("|")
        setUpPage(listOf(chiefComplaint))
    }

    fun setChiefComplaintEntries(entries: List<String>) {
        chiefComplaint.entries = if (!GeneralOpdMasterConfig.USE_API_MASTERS || entries.isEmpty()) {
            fallbackChiefComplaints.copyOf()
        } else {
            OptionOrdering.sortChiefComplaints(entries).toTypedArray()
        }
    }

    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int = -1

    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        val entries = chiefComplaint.entries.orEmpty()
        (cacheModel as GeneralOpdCache).chiefComplaints = chiefComplaint.value?.split("|")
            ?.mapNotNull { it.toIntOrNull()?.let(entries::getOrNull) }
            ?.takeIf { it.isNotEmpty() }
    }

    fun hasChiefComplaint() = !chiefComplaint.value.isNullOrBlank()
}
