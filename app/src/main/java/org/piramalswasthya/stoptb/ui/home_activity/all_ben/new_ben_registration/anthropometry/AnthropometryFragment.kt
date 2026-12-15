package org.piramalswasthya.stoptb.ui.home_activity.all_ben.new_ben_registration.anthropometry

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.text.Spanned
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import kotlinx.coroutines.launch
import dagger.hilt.android.AndroidEntryPoint
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.databinding.FragmentAnthropometryBinding
import org.piramalswasthya.stoptb.databinding.RvItemFormNumberPickerBinding
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.AgeUnit
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.model.getAgeGenderDisplayString
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.work.WorkerUtils
import javax.inject.Inject

@AndroidEntryPoint
class AnthropometryFragment : Fragment() {

    @Inject lateinit var preferenceDao: PreferenceDao

    private companion object {
        const val MIN_WEIGHT_KG = 1.0
        const val MAX_WEIGHT_KG = 250.0
        const val MIN_HEIGHT_CM = 30.0
        const val MAX_HEIGHT_CM = 250.0
        const val MIN_BMI = 5.0
        const val MAX_BMI = 99.0
        const val DEFAULT_MEASUREMENT = "0"
        const val MIN_TEMPERATURE_F = 90.0
        const val MAX_TEMPERATURE_F = 110.0
        const val FEVER_TEMPERATURE_F = 99.0
    }

    private var _binding: FragmentAnthropometryBinding? = null
    private val binding: FragmentAnthropometryBinding
        get() = _binding!!

    private val viewModel: AnthropometryViewModel by viewModels()
    private var highTemperatureAlertShown = false
    private var isFormLocked = false
    private var isUpdatingTemperatureSelection = false
    private val openedFromHousehold: Boolean
        get() = arguments?.getBoolean("openedFromHousehold", false) == true
    // Role-permission veto, computed by ExamineBottomSheetFragment.navigateToForm().
    private val viewOnly: Boolean
        get() = arguments?.getBoolean("viewOnly", false) == true

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAnthropometryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.etTemperature.filters = arrayOf(decimalInputFilter())
        bindMeasurementPicker(
            picker = binding.weightPicker,
            pickerId = 1,
            label = getString(R.string.weight_kgs),
            min = MIN_WEIGHT_KG,
            max = MAX_WEIGHT_KG
        ) {
            validateWeight(showBlankError = false)
            updateBmi()
        }
        bindMeasurementPicker(
            picker = binding.heightPicker,
            pickerId = 2,
            label = getString(R.string.height_cms),
            min = MIN_HEIGHT_CM,
            max = MAX_HEIGHT_CM
        ) {
            validateHeight(showBlankError = false)
            updateBmi()
        }

        // Lock immediately for View-only — lockFormIfExistingData() below only fires once
        // existing data loads, which would leave a brand-new record editable otherwise.
        if (viewOnly) lockForm()

        viewModel.benName.observe(viewLifecycleOwner) {
            binding.tvBenName.text = it
        }
        viewModel.benAgeGender.observe(viewLifecycleOwner) {
            binding.tvAgeGender.text = it
        }
        viewModel.existingAnthropometry.observe(viewLifecycleOwner) { ben ->
            ben ?: return@observe
            // STOP-964: wrong height and weight stay unlocked and show empty, to be entered again.
            val reenterMeasurements = hasOutOfRangeBmi(ben)
            // Lock form FIRST so that setText below does not trigger the HWC alert in view mode
            if (!reenterMeasurements) lockFormIfExistingData(ben)
            binding.tvAgeGender.text = ben.getAgeGenderDisplayString()
            setPickerValue(
                binding.weightPicker,
                ben.weight?.takeUnless { reenterMeasurements }?.formatOneDecimal() ?: DEFAULT_MEASUREMENT
            )
            setPickerValue(
                binding.heightPicker,
                ben.height?.takeUnless { reenterMeasurements }?.formatOneDecimal() ?: DEFAULT_MEASUREMENT
            )
            binding.etBmi.setText(ben.bmi?.takeUnless { reenterMeasurements }?.formatOneDecimal().orEmpty())
            binding.etTemperature.setText(ben.temperature?.formatOneDecimal().orEmpty())
            selectTemperatureRange(ben.temperature)
        }

        binding.etTemperature.doAfterTextChanged {
            validateTemperature(showBlankError = false)
            selectTemperatureRange(binding.etTemperature.text?.toString()?.toDoubleOrNull())
            if (isHighTemperature()) {
                showHighTemperatureAlert()
            } else {
                // Temperature no longer high — allow the alert to fire again
                // the next time it crosses back above the threshold.
                highTemperatureAlertShown = false
            }
        }

        binding.rgTemperature.setOnCheckedChangeListener { _, checkedId ->
            // isFormLocked = true when loading existing data in view mode —
            // don't overwrite the actual saved temperature value in that case
            if (isUpdatingTemperatureSelection) return@setOnCheckedChangeListener
            when (checkedId) {
                R.id.rbTempHypothermia -> if (!isFormLocked) binding.etTemperature.setText("96.0")
                R.id.rbTempNormal -> if (!isFormLocked) binding.etTemperature.setText("98.0")
                R.id.rbTempHigh -> {
                    if (!isFormLocked) binding.etTemperature.setText("100.0")
                    showHighTemperatureAlert()
                }
            }
        }

        binding.btnSubmit.setOnClickListener {
            if (!validateInput()) return@setOnClickListener
            if (isHighTemperature()) showHighTemperatureAlert()
            viewModel.saveAnthropometry(
                weightKg = measurementOrNull(binding.weightPicker.etNumberInput.text?.toString()),
                heightCm = measurementOrNull(binding.heightPicker.etNumberInput.text?.toString()),
                temperatureF = binding.etTemperature.text?.toString()
            )
        }

        viewModel.state.observe(viewLifecycleOwner) { state ->
            when (state) {
                AnthropometryViewModel.State.SAVING -> binding.loadingOverlay.visibility = View.VISIBLE
                AnthropometryViewModel.State.SAVE_SUCCESS -> {
                    binding.loadingOverlay.visibility = View.GONE
                    WorkerUtils.triggerCampAwarePushWorker(requireContext(), preferenceDao)
                    Toast.makeText(requireContext(), R.string.save_successful, Toast.LENGTH_SHORT).show()
                    findNavController().navigateUp()
                    viewModel.resetState()
                }
                AnthropometryViewModel.State.SAVE_FAILED -> {
                    binding.loadingOverlay.visibility = View.GONE
                    Toast.makeText(
                        requireContext(),
                        R.string.something_went_wrong_try_again,
                        Toast.LENGTH_SHORT
                    ).show()
                    viewModel.resetState()
                }
                else -> binding.loadingOverlay.visibility = View.GONE
            }
        }
    }

    private fun updateBmi() {
        val bmi = viewModel.calculateBmi(
            heightCm = binding.heightPicker.etNumberInput.text?.toString(),
            weightKg = binding.weightPicker.etNumberInput.text?.toString()
        )
        binding.etBmi.setText(bmi?.formatOneDecimal().orEmpty())
        validateBmi()
    }

    private fun validateInput(): Boolean {
        return validateWeight(showBlankError = false) &&
            validateHeight(showBlankError = false) &&
            validateBmi() &&
            validateTemperature(showBlankError = false)
    }

    // STOP-964: height and weight are each in range, but together can give an impossible BMI
    // (30 cm, 250 kg = 2777.8) that the server cannot store, so the record never syncs.
    private fun validateBmi(): Boolean {
        val bmi = viewModel.calculateBmi(
            heightCm = measurementOrNull(binding.heightPicker.etNumberInput.text?.toString()),
            weightKg = measurementOrNull(binding.weightPicker.etNumberInput.text?.toString())
        )
        val valid = bmi == null || bmi in MIN_BMI..MAX_BMI
        binding.tilBmi.error = if (valid) null else getString(R.string.bmi_should_be_between_5_99)
        return valid
    }

    private fun validateWeight(showBlankError: Boolean): Boolean {
        return validateOptionalRange(
            value = enteredMeasurement(binding.weightPicker.etNumberInput.text?.toString()),
            min = MIN_WEIGHT_KG,
            max = MAX_WEIGHT_KG,
            errorMessage = getString(R.string.enter_weight_between_1_250_kg),
            showBlankError = showBlankError,
            onErrorChanged = { showFieldError(binding.weightPicker.tvError, it) }
        )
    }

    private fun validateHeight(showBlankError: Boolean): Boolean {
        return validateOptionalRange(
            value = enteredMeasurement(binding.heightPicker.etNumberInput.text?.toString()),
            min = MIN_HEIGHT_CM,
            max = MAX_HEIGHT_CM,
            errorMessage = getString(R.string.enter_height_between_30_250_cm),
            showBlankError = showBlankError,
            onErrorChanged = { showFieldError(binding.heightPicker.tvError, it) }
        )
    }

    private fun enteredMeasurement(value: String?): String? {
        return if (measurementOrNull(value) == null) null else value
    }

    private fun validateTemperature(showBlankError: Boolean): Boolean {
        return validateOptionalRange(
            value = binding.etTemperature.text?.toString(),
            min = MIN_TEMPERATURE_F,
            max = MAX_TEMPERATURE_F,
            errorMessage = getString(R.string.enter_temperature_between_90_110_f),
            showBlankError = showBlankError,
            onErrorChanged = { binding.tilTemperature.error = it }
        )
    }

    private fun validateOptionalRange(
        value: String?,
        min: Double,
        max: Double,
        errorMessage: String,
        showBlankError: Boolean,
        onErrorChanged: (String?) -> Unit
    ): Boolean {
        val trimmed = value?.trim().orEmpty()
        if (trimmed.isBlank()) {
            onErrorChanged(if (showBlankError) errorMessage else null)
            return !showBlankError
        }
        val valid = isWithinRange(trimmed, min, max)
        onErrorChanged(if (valid) null else errorMessage)
        return valid
    }

    private fun isWithinRange(value: String?, min: Double, max: Double): Boolean {
        val number = value?.trim()?.toDoubleOrNull() ?: return false
        return number in min..max
    }

    private fun isHighTemperature(): Boolean =
        (binding.etTemperature.text?.toString()?.toDoubleOrNull() ?: 0.0) > FEVER_TEMPERATURE_F

    private fun showHighTemperatureAlert() {
        if (highTemperatureAlertShown) return
        if (isFormLocked) return  // view mode — don't show alert for already-referred beneficiary
        highTemperatureAlertShown = true
        AlertDialog.Builder(requireContext())
            .setMessage(R.string.refer_to_hwc_alert)
            .setPositiveButton(R.string.ok) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun selectTemperatureRange(temperature: Double?) {
        isUpdatingTemperatureSelection = true
        when {
            temperature == null -> binding.rgTemperature.clearCheck()
            temperature < 97.0 -> binding.rbTempHypothermia.isChecked = true
            temperature > FEVER_TEMPERATURE_F -> binding.rbTempHigh.isChecked = true
            else -> binding.rbTempNormal.isChecked = true
        }
        isUpdatingTemperatureSelection = false
    }

    // STOP-964: height and weight entered the wrong way round (e.g. 30 cm, 250 kg). Same check as
    // BenDao's ANTHROPOMETRY_BMI_OUT_OF_RANGE, which keeps such a record out of "filled".
    private fun hasOutOfRangeBmi(ben: org.piramalswasthya.stoptb.model.BenRegCache): Boolean {
        val bmi = viewModel.calculateBmi(
            heightCm = ben.height?.toString(),
            weightKg = ben.weight?.toString()
        ) ?: return false
        return bmi !in MIN_BMI..MAX_BMI
    }

    private fun lockFormIfExistingData(ben: org.piramalswasthya.stoptb.model.BenRegCache) {
        val hasSavedAnthropometry =
            ben.weight != null || ben.height != null || ben.bmi != null || ben.temperature != null
        if (!hasSavedAnthropometry) return
        lockForm()
    }

    private fun lockForm() {
        isFormLocked = true  // set before any setText triggers doAfterTextChanged
        lockPicker(binding.weightPicker)
        lockPicker(binding.heightPicker)
        binding.etTemperature.isEnabled = false
        binding.rbTempHypothermia.isEnabled = false
        binding.rbTempNormal.isEnabled = false
        binding.rbTempHigh.isEnabled = false
        binding.btnSubmit.isEnabled = false

        val disabledGray = ContextCompat.getColor(requireContext(), R.color.read_only)
        val disabledGrayStateList = ColorStateList.valueOf(disabledGray)
        binding.rbTempHypothermia.setTextColor(disabledGray)
        binding.rbTempNormal.setTextColor(disabledGray)
        binding.rbTempHigh.setTextColor(disabledGray)
        binding.rbTempHypothermia.buttonTintList = disabledGrayStateList
        binding.rbTempNormal.buttonTintList = disabledGrayStateList
        binding.rbTempHigh.buttonTintList = disabledGrayStateList
        binding.btnSubmit.backgroundTintList = disabledGrayStateList
    }

    private fun bindMeasurementPicker(
        picker: RvItemFormNumberPickerBinding,
        pickerId: Int,
        label: String,
        min: Double,
        max: Double,
        onValueChanged: () -> Unit
    ) {
        picker.form = FormElement(
            id = pickerId,
            inputType = org.piramalswasthya.stoptb.model.InputType.NUMBER_PICKER,
            required = false,
            title = label,
            value = DEFAULT_MEASUREMENT,
            min = 0,
            max = max.toLong()
        )
        picker.tvLabel.setTypeface(picker.tvLabel.typeface, Typeface.BOLD)
        picker.etNumberInput.apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setTypeface(typeface, Typeface.BOLD)
            filters = arrayOf(decimalInputFilter())
            if (text.isNullOrBlank()) setText(DEFAULT_MEASUREMENT)
            doAfterTextChanged {
                picker.form?.value = it?.toString()
                onValueChanged()
            }
        }
        picker.btnIncrement.setOnClickListener {
            stepMeasurement(picker.etNumberInput, delta = 1.0, min = min, max = max)
        }
        picker.btnDecrement.setOnClickListener {
            stepMeasurement(picker.etNumberInput, delta = -1.0, min = min, max = max)
        }
    }

    private fun setPickerValue(picker: RvItemFormNumberPickerBinding, value: String) {
        val resolved = value.ifBlank { DEFAULT_MEASUREMENT }
        picker.form?.value = resolved
        if (picker.etNumberInput.text?.toString() != resolved) {
            picker.etNumberInput.setText(resolved)
        }
    }

    private fun measurementOrNull(value: String?): String? {
        val trimmed = value?.trim().orEmpty()
        val number = trimmed.toDoubleOrNull() ?: return null
        if (number == 0.0) return null
        return trimmed
    }

    private fun lockPicker(picker: RvItemFormNumberPickerBinding) {
        picker.etNumberInput.isEnabled = false
        picker.btnIncrement.isEnabled = false
        picker.btnDecrement.isEnabled = false
        picker.containerNumberPickerCard.alpha = 0.6f
    }

    private fun stepMeasurement(field: EditText, delta: Double, min: Double, max: Double) {
        if (isFormLocked) return
        val current = field.text?.toString()?.trim()?.toDoubleOrNull() ?: 0.0
        val next = when {
            current <= 0.0 && delta < 0.0 -> 0.0
            current < min -> if (delta > 0.0) min else 0.0
            else -> (current + delta).coerceIn(min, max)
        }
        val formatted = if (next == 0.0) DEFAULT_MEASUREMENT else next.formatOneDecimal()
        if (field.text?.toString() == formatted) return
        field.setText(formatted)
        field.setSelection(field.text?.length ?: 0)
    }

    private fun showFieldError(errorView: TextView, message: String?) {
        if (message.isNullOrBlank()) {
            errorView.text = null
            errorView.visibility = View.GONE
        } else {
            errorView.text = message
            errorView.visibility = View.VISIBLE
        }
    }

    private fun decimalInputFilter(): InputFilter {
        val regex = Regex("^\\d{0,3}(\\.\\d{0,1})?$")
        return InputFilter { source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int ->
            val current = dest.toString()
            val updated = current.substring(0, dstart) +
                source.subSequence(start, end).toString() +
                current.substring(dend)
            if (updated.isEmpty() || regex.matches(updated)) null else ""
        }
    }

    override fun onStart() {
        super.onStart()
        activity?.let {
            when (it) {
                is VolunteerActivity -> it.updateActionBar(
                    R.drawable.ic__ncd,
                    getString(R.string.anthropometry_screen)
                )
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (viewModel.autoFlow) {
            (activity as? VolunteerActivity)?.setToolbarNavigationVisible(true)
        }
        _binding = null
    }

    private fun Double.formatOneDecimal(): String = String.format("%.1f", this)

    private fun Double.stripTrailingZero(): String =
        if (this % 1.0 == 0.0) this.toInt().toString() else this.toString()
}
