package org.piramalswasthya.stoptb.model

import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes

data class FormElement(
    val id: Int,
    var inputType: InputType,
    var required: Boolean,
    var title: String,
    val subtitle: String? = null,
    @ArrayRes var arrayId: Int = -1,
    var entries: Array<String>? = null,
    var doubleStar: Boolean = false,
    val hasDependants: Boolean = false,
    val hasAlertError: Boolean = false,
    var hasPencilEdit: Boolean = false,
    var value: String? = null,
    val regex: String? = null,
    var allCaps: Boolean = false,
    val etInputType: Int = android.text.InputType.TYPE_CLASS_TEXT,
    val isMobileNumber: Boolean = false,
    val etMaxLength: Int = 50,
    val multiLine: Boolean = false,
    var errorText: String? = null,
    var max: Long? = null,
    var min: Long? = null,
    // min limits what can be entered; this is the lowest number that can be submitted.
    var minToSubmit: Long? = null,
    var minDecimal: Double? = null,
    var maxDecimal: Double? = null,
    val orientation: Int? = null,
    var hasSpeechToText: Boolean = false,
    var showDateNumberPicker: Boolean = false,
    var showHighRisk: Boolean = false,
    var isEnabled: Boolean = true,
    var headingLine: Boolean = true,
    val showYearFirstInDatePicker: Boolean = false,
    @DrawableRes val backgroundDrawable: Int? = null,
    @DrawableRes val iconDrawableRes: Int? = null,
    var minFiles: Int? = null,
    var maxFiles: Int? = null,
    var allowedFormats: List<String>? = null,
    var maxFileSizeMB: Int? = null,
    var selectedFiles: MutableList<String>? = null,
    val showDrawable: Boolean? = false,
    val showAsMultiSelectDialog: Boolean = false,
    val enableSearchInMultiSelect: Boolean = false,
    var exclusiveOptionIndices: Set<Int>? = null,
    var boldTitleOnYes: Boolean = false,
    val showAsSingleSelectDialog: Boolean = false,
    val isAlphanumeric: Boolean = false,
    val isAlphabetsOnly: Boolean = false,
    val showCharacterCounter: Boolean = false,

) {
    /** False for an empty or non-numeric value: the required check reports those. */
    fun isBelowSubmitMinimum(): Boolean {
        val limit = minToSubmit ?: return false
        val number = value?.toLongOrNull() ?: return false
        return number < limit
    }
}
