package org.piramalswasthya.stoptb.ui.service_location_activity

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Filterable
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import android.graphics.drawable.GradientDrawable
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.repositories.tb.CampConfigResult
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceModes
import org.piramalswasthya.stoptb.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import dagger.hilt.android.AndroidEntryPoint
import org.piramalswasthya.stoptb.databinding.ActivityServiceTypeBinding
import org.piramalswasthya.stoptb.helpers.TapjackingProtectionHelper
import org.piramalswasthya.stoptb.model.VillageDefaults
import org.piramalswasthya.stoptb.ui.BaseLocalizedActivity
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import timber.log.Timber

@AndroidEntryPoint
class ServiceLocationActivity : BaseLocalizedActivity() {

    companion object {
        const val EXTRA_FROM_HOME_SWITCH = "fromHomeSwitch"
        private const val PIN_CODE_LENGTH = 6
    }

    private var _binding: ActivityServiceTypeBinding? = null
    private val binding: ActivityServiceTypeBinding
        get() = _binding!!

    private val viewModel: ServiceTypeViewModel by viewModels()
    private val residentialAreaEntries: Array<String> by lazy {
        resources.getStringArray(R.array.nbr_residential_area_array)
    }
    private val onBackPressedCallback by lazy {
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (intent.getBooleanExtra(EXTRA_FROM_HOME_SWITCH, false)) {
                    finish()
                    return
                }
                if (viewModel.isLocationSet()) {
                    finish()
                    startActivity(Intent(this@ServiceLocationActivity, VolunteerActivity::class.java))
                } else
                    if (!exitAlert.isShowing)
                        exitAlert.show()

            }
        }
    }
    private val incompleteLocationAlert by lazy {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.missing_detail_title))
            .setMessage(getString(R.string.missing_detail_message))
            .setPositiveButton(getString(R.string.understood)) { dialog, _ ->
                dialog.dismiss()
            }
            .create()
    }
    private val exitAlert by lazy {
        MaterialAlertDialogBuilder(this)
            .setTitle("Exit Application")
            .setMessage("Do you want to exit application")
            .setPositiveButton("Yes") { _, _ ->
                finish()
            }
            .setNegativeButton("No") { d, _ ->
                d.dismiss()
            }
            .create()
    }

    override val tapjackingProtected: Boolean
        get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        _binding = ActivityServiceTypeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        Timber.d("onViewCreated() called!")
        TapjackingProtectionHelper.enableTouchFiltering(this)
        binding.lifecycleOwner = this


        onBackPressedDispatcher.addCallback(
            this, onBackPressedCallback
        )

        binding.btnContinue.setOnClickListener {
            if (!dataValid()) {
                incompleteLocationAlert.show()
                return@setOnClickListener
            }
            if (!villageDefaultsValid()) return@setOnClickListener
            if (viewModel.campConfigUncertain) lifecycleScope.launch { confirmCampConfigThenSubmit() }
            else submitCampDevicesAndVillage()
        }
        binding.etPincode.doAfterTextChanged { binding.tilPincode.error = null }
        binding.actvResidentialAreaDropdown.setOnItemClickListener { _, _, _, _ ->
            binding.tilResidentialAreaDropdown.error = null
        }
        viewModel.state.observe(this) {
            it?.let {
                when (it) {
                    ServiceTypeViewModel.State.IDLE -> {}//TODO()
                    ServiceTypeViewModel.State.LOADING -> {}//TODO()
                    ServiceTypeViewModel.State.SUCCESS -> {
                        binding.viewModel = viewModel

                        binding.rowTu.visibility = if (viewModel.tuList.isNotEmpty()) View.VISIBLE else View.GONE
                        binding.rowHealthFacility.visibility = if (viewModel.healthFacilityList.isNotEmpty()) View.VISIBLE else View.GONE
                        setUpCampDevices()

                        binding.actvStateDropdown.apply {
                            isEnabled = false
                            setText(viewModel.stateList.first())
                        }
                        binding.actvDistrictDropdown.apply {
                            isEnabled = false
                            setText(viewModel.districtList.first())
                        }
                        binding.actvBlockDropdown.apply {
                            isEnabled = false
                            setText(viewModel.blockList.first())
                        }
                        binding.actvTuDropdown.apply {
                            isFocusable = false
                            setText(viewModel.selectedTuLabels())
                        }
                        binding.actvHealthFacilityDropdown.apply {
                            isFocusable = false
                            isEnabled = viewModel.isFacilitySelectionEnabled()
                            setText(viewModel.selectedHealthFacilityLabels())
                        }
                        val showTuDialog = View.OnClickListener { showMultiSelectDialog(
                            getString(R.string.service_type_dd_tu_text), viewModel.tuList,
                            viewModel.selectedTuIndices()
                        ) { selected ->
                            viewModel.selectTus(selected)
                            binding.actvTuDropdown.setText(viewModel.selectedTuLabels())
                            binding.actvHealthFacilityDropdown.isEnabled = viewModel.isFacilitySelectionEnabled()
                            binding.actvHealthFacilityDropdown.setText(viewModel.selectedHealthFacilityLabels())
                        } }
                        binding.actvTuDropdown.setOnClickListener(showTuDialog)
                        binding.tilTuDropdown.setEndIconOnClickListener(showTuDialog)
                        val showFacilityDialog = View.OnClickListener {
                            if (viewModel.isFacilitySelectionEnabled()) showMultiSelectDialog(
                                getString(R.string.service_type_dd_health_facility_text), viewModel.healthFacilityList,
                                viewModel.selectedHealthFacilityIndices()
                            ) { selected ->
                                viewModel.selectHealthFacilities(selected)
                                binding.actvHealthFacilityDropdown.setText(viewModel.selectedHealthFacilityLabels())
                            }
                        }
                        binding.actvHealthFacilityDropdown.setOnClickListener(showFacilityDialog)
                        binding.tilHealthFacilityDropdown.setEndIconOnClickListener(showFacilityDialog)
                        binding.actvVillageDropdown.apply {
                            if (viewModel.villageList.size == 1) {
                                setText(viewModel.villageList.first())
                                viewModel.setVillage(0)
                            } else {
                                setText(viewModel.selectedVillageName.orEmpty())
                            }
                        }
                        showSelectedVillageDefaults()
                        val showVillageDialog = View.OnClickListener {
                            showSearchableVillageDialog()
                        }
                        binding.actvVillageDropdown.setOnClickListener(showVillageDialog)
                        binding.tilVillageDropdown.setEndIconOnClickListener(showVillageDialog)
                    }
                }
            }
        }
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        // Restoring the text filters the lists down to that one value; show every option again.
        listOf(
            binding.actvResidentialAreaDropdown,
            binding.actvCampXrayDevice,
            binding.actvCampTruenatDevice,
        ).forEach { dropdown -> (dropdown.adapter as? Filterable)?.filter?.filter(null) }
    }

    private fun saveVillageAndContinue() {
        // The village may have changed while the hub call was running.
        if (!dataValid()) {
            incompleteLocationAlert.show()
            return
        }
        if (!villageDefaultsValid()) return
        viewModel.saveCurrentLocation(
            pinCode = binding.etPincode.text.toString().trim(),
            residentialAreaId = getSelectedResidentialAreaId()
        )
        finish()
        startActivity(Intent(this@ServiceLocationActivity, VolunteerActivity::class.java))
    }

    private fun showSwitchWarning(warning: SwitchWarning, change: Pair<CampDeviceModes, CampDeviceModes>) {
        val (title, newOrders) = when {
            warning.xraySwitched && warning.truenatSwitched ->
                R.string.camp_switch_title_both to R.string.camp_switch_body_new_orders_both
            warning.xraySwitched -> R.string.camp_switch_title_xray to R.string.camp_switch_body_new_orders_xray
            else -> R.string.camp_switch_title_truenat to R.string.camp_switch_body_new_orders_truenat
        }
        val message = getString(R.string.camp_switch_body_results) + "\n\n" + getString(newOrders)
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.camp_switch_anyway) { _, _ ->
                lifecycleScope.launch { saveCampDevicesThenVillage(change) }
            }
            .show()
    }

    private fun submitCampDevicesAndVillage() {
        val campChange = viewModel.pendingCampChange()
        if (campChange == null) {
            saveVillageAndContinue()
            return
        }
        val warning = viewModel.switchWarning(campChange)
        if (warning == null) lifecycleScope.launch { saveCampDevicesThenVillage(campChange) }
        else showSwitchWarning(warning, campChange)
    }

    // The last save got no reply, so the hub's value is unknown until it is read again.
    private suspend fun confirmCampConfigThenSubmit() {
        binding.btnContinue.isEnabled = false
        val confirmed = try {
            viewModel.confirmCampConfig()
        } finally {
            _binding?.btnContinue?.isEnabled = true
        }
        if (confirmed) submitCampDevicesAndVillage() else askSaveVillageOnly(R.string.camp_save_failed)
    }

    private suspend fun saveCampDevicesThenVillage(change: Pair<CampDeviceModes, CampDeviceModes>) {
        binding.btnContinue.isEnabled = false
        val result = try {
            viewModel.saveCampDevices(change)
        } finally {
            // The activity may be gone by the time the hub answers.
            _binding?.btnContinue?.isEnabled = true
        }
        when (result) {
            // A device changed again while saving: stay so the new pick can be submitted.
            is CampConfigResult.Loaded -> if (viewModel.pendingCampChange() == null) saveVillageAndContinue()
            is CampConfigResult.Rejected ->
                askSaveVillageOnly(if (result.noVendor) R.string.camp_save_rejected else R.string.camp_save_failed)
            CampConfigResult.NotConfigured, is CampConfigResult.Unavailable -> askSaveVillageOnly(R.string.camp_save_failed)
        }
    }

    private fun askSaveVillageOnly(message: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.camp_save_failed_title)
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.camp_save_village_only) { _, _ -> saveVillageAndContinue() }
            .show()
    }

    private fun setUpCampDevices() {
        binding.cvCampDevices.visibility = if (viewModel.showCampDevices) View.VISIBLE else View.GONE
        if (!viewModel.showCampDevices) return
        val deviceOptions = arrayOf(
            getString(R.string.camp_device_government),
            getString(R.string.camp_device_integrated)
        )
        // Option 0 = Government machines (manual), option 1 = integrated machines.
        for (dropdown in listOf(binding.actvCampXrayDevice, binding.actvCampTruenatDevice)) {
            dropdown.setAdapter(ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, deviceOptions))
        }
        binding.actvCampXrayDevice.setOnItemClickListener { _, _, position, _ -> viewModel.selectXrayDevice(position == 1) }
        binding.actvCampTruenatDevice.setOnItemClickListener { _, _, position, _ -> viewModel.selectTruenatDevice(position == 1) }
        viewModel.campPanel.observe(this) { panel -> renderCampPanel(panel, deviceOptions) }
        viewModel.loadCampDevices()
    }

    private fun renderCampPanel(panel: CampPanelUi, deviceOptions: Array<String>) {
        val offPanel = !panel.editable
        binding.cvCampDevices.setCardBackgroundColor(color(if (offPanel) R.color.camp_panel_off_bg else R.color.dashboard_card_teal))
        binding.cvCampDevices.strokeColor = color(if (offPanel) R.color.camp_panel_off_stroke else R.color.camp_panel_stroke)

        renderChip(panel.chip)

        val stateName = panel.stateName ?: getString(R.string.camp_state_name_fallback)
        binding.tvCampStateDefault.visibility = if (panel.stateDefaultLine != null) View.VISIBLE else View.GONE
        panel.stateDefaultLine?.let { defaults ->
            binding.tvCampStateDefault.text = getString(
                R.string.camp_state_default_line, stateName,
                shortModeLabel(defaults.xrayIntegrated), shortModeLabel(defaults.truenatIntegrated)
            )
        }

        renderDeviceRow(binding.rowCampXray, binding.tilCampXrayDevice, binding.actvCampXrayDevice, binding.tvCampXrayChanged,
            panel.modes?.xrayIntegrated, panel.xrayChanged, panel.editable, deviceOptions)
        renderDeviceRow(binding.rowCampTruenat, binding.tilCampTruenatDevice, binding.actvCampTruenatDevice, binding.tvCampTruenatChanged,
            panel.modes?.truenatIntegrated, panel.truenatChanged, panel.editable, deviceOptions)

        binding.tvCampOfflineNote.visibility = if (panel.showOfflineNote) View.VISIBLE else View.GONE
        binding.tvCampOfflineNote.text = when {
            panel.chip == CampChip.NotConfigured -> getString(R.string.camp_not_configured_note)
            panel.lastSeenAtMs != null -> getString(R.string.camp_offline_note_seen, formatTime(panel.lastSeenAtMs))
            else -> getString(R.string.camp_offline_note_never)
        }
    }

    private fun renderChip(chip: CampChip) {
        val text = when (chip) {
            CampChip.Checking -> getString(R.string.camp_chip_checking)
            CampChip.HubOffline -> getString(R.string.camp_chip_offline)
            CampChip.NotConfigured -> getString(R.string.camp_chip_not_configured)
            CampChip.HubSetting -> getString(R.string.camp_chip_hub_setting)
            is CampChip.StateDefault -> getString(R.string.camp_chip_state_default, chip.stateName ?: getString(R.string.camp_state_name_fallback))
        }
        // Amber for hub problems; teal outline for the state default; grey otherwise.
        val (fill, textColor, stroke) = when (chip) {
            CampChip.HubOffline, CampChip.NotConfigured ->
                Triple(android.R.color.white, R.color.camp_chip_offline_text, R.color.camp_chip_offline_stroke)
            is CampChip.StateDefault -> Triple(android.R.color.white, R.color.md_theme_light_primary, R.color.camp_panel_stroke)
            else -> Triple(android.R.color.white, R.color.dark_grey, R.color.camp_panel_off_stroke)
        }
        binding.tvCampChip.text = text
        binding.tvCampChip.setTextColor(color(textColor))
        binding.tvCampChip.background = (ContextCompat.getDrawable(this, R.drawable.bg_camp_chip)?.mutate() as? GradientDrawable)?.apply {
            setColor(color(fill))
            setStroke((resources.displayMetrics.density).toInt().coerceAtLeast(1), color(stroke))
        }
    }

    private fun renderDeviceRow(
        row: MaterialCardView,
        inputLayout: TextInputLayout,
        dropdown: MaterialAutoCompleteTextView,
        changedTag: View,
        integrated: Boolean?,
        changed: Boolean,
        editable: Boolean,
        deviceOptions: Array<String>,
    ) {
        dropdown.setText(integrated?.let { deviceOptions[if (it) 1 else 0] }.orEmpty(), false)
        inputLayout.isEnabled = editable
        inputLayout.endIconMode = if (editable) TextInputLayout.END_ICON_DROPDOWN_MENU else TextInputLayout.END_ICON_NONE
        row.setCardBackgroundColor(color(if (editable) android.R.color.white else R.color.camp_row_off_bg))
        val showChanged = changed && editable
        changedTag.visibility = if (showChanged) View.VISIBLE else View.GONE
        row.strokeColor = color(if (showChanged) R.color.md_theme_light_primary else R.color.field_row_stroke)
        row.strokeWidth = ((if (showChanged) 1.5f else 1f) * resources.displayMetrics.density).toInt()
    }

    private fun shortModeLabel(integrated: Boolean): String =
        getString(if (integrated) R.string.camp_device_integrated_short else R.string.camp_device_government_short)

    private fun formatTime(epochMs: Long): String =
        android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(epochMs))

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun showMultiSelectDialog(
        title: String,
        labels: Array<String>,
        initiallySelected: Set<Int>,
        onDone: (Set<Int>) -> Unit
    ) {
        if (labels.isEmpty()) return
        // Checked state by original index, so a choice survives the search filter changing the list.
        val checked = BooleanArray(labels.size) { it in initiallySelected }

        // Same search box and look as the village dialog, with checkboxes for multiple choice.
        val density = resources.displayMetrics.density
        val maxListHeightPx = (resources.displayMetrics.heightPixels * 0.58f).toInt()
        val rowHeightPx = (48 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), 0)
        }
        val searchInput = EditText(this).apply {
            hint = getString(R.string.household_search)
            setSingleLine(true)
        }
        val listView = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        container.addView(
            searchInput,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        container.addView(
            listView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0)
        )

        var filteredIndices = labels.indices.toList()

        fun refreshFilteredList(query: String) {
            filteredIndices = labels.indices.filter { labels[it].contains(query, ignoreCase = true) }
            // A new adapter clears the list's checks, so they are set again from [checked].
            listView.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_list_item_multiple_choice,
                filteredIndices.map { labels[it] }
            )
            filteredIndices.forEachIndexed { position, originalIndex ->
                listView.setItemChecked(position, checked[originalIndex])
            }
            listView.layoutParams = listView.layoutParams.apply {
                height = minOf(filteredIndices.size * rowHeightPx, maxListHeightPx)
            }
        }

        refreshFilteredList("")

        listView.setOnItemClickListener { _, _, position, _ ->
            checked[filteredIndices[position]] = listView.isItemChecked(position)
        }
        searchInput.doAfterTextChanged { text -> refreshFilteredList(text?.toString().orEmpty()) }

        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                onDone(checked.indices.filter { checked[it] }.toSet())
            }
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.9f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val buttonPadding = (16 * density).toInt()
        val actionTextColor = ContextCompat.getColor(this, R.color.md_theme_light_primary)
        listOf(AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE).forEach { which ->
            dialog.getButton(which)?.apply {
                background = null
                minWidth = 0
                minimumWidth = 0
                setTextColor(actionTextColor)
                setPadding(buttonPadding, 0, buttonPadding, 0)
            }
        }
    }

    private fun showSearchableVillageDialog() {
        val labels = viewModel.villageList
        if (labels.isEmpty()) return

        val density = resources.displayMetrics.density
        val maxListHeightPx = (resources.displayMetrics.heightPixels * 0.58f).toInt()
        val rowHeightPx = (48 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), 0)
        }
        val searchInput = EditText(this).apply {
            hint = getString(R.string.household_search)
            setSingleLine(true)
        }
        val listView = ListView(this)
        container.addView(
            searchInput,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        container.addView(
            listView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0)
        )

        var filteredIndices = labels.indices.toList()
        lateinit var dialog: AlertDialog

        fun refreshFilteredList(query: String) {
            filteredIndices = labels.indices.filter { labels[it].contains(query, ignoreCase = true) }
            listView.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_list_item_1,
                filteredIndices.map { labels[it] }
            )
            listView.layoutParams = listView.layoutParams.apply {
                height = minOf(filteredIndices.size * rowHeightPx, maxListHeightPx)
            }
        }

        refreshFilteredList("")

        listView.setOnItemClickListener { _, _, position, _ ->
            val originalIndex = filteredIndices[position]
            viewModel.setVillage(originalIndex)
            binding.actvVillageDropdown.setText(labels[originalIndex])
            // A different village has its own Pincode / Residential Area — reset to what's saved for it
            showSelectedVillageDefaults()
            dialog.dismiss()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                refreshFilteredList(s?.toString().orEmpty())
            }
        })

        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.service_type_dd_village_text)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.9f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val buttonPadding = (16 * density).toInt()
        val actionTextColor = ContextCompat.getColor(this, R.color.md_theme_light_primary)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            background = null
            minWidth = 0
            minimumWidth = 0
            setTextColor(actionTextColor)
            setPadding(buttonPadding, 0, buttonPadding, 0)
        }
    }

    private fun dataValid(): Boolean {
        return !(binding.actvStateDropdown.text.isNullOrBlank() ||
                binding.actvDistrictDropdown.text.isNullOrBlank() ||
                (viewModel.isTuRequired() && viewModel.selectedTuCount() == 0) ||
                (viewModel.isHealthFacilityRequired() && viewModel.selectedHealthFacilityIndices().isEmpty()) ||
                binding.actvVillageDropdown.text.isNullOrBlank())

    }

    private fun showSelectedVillageDefaults() {
        val villageDefaults = viewModel.selectedVillageDefaults
        binding.etPincode.setText(villageDefaults?.pinCode.orEmpty())
        binding.actvResidentialAreaDropdown.setText(
            villageDefaults?.residentialAreaId?.let { residentialAreaEntries.getOrNull(it - 1) }.orEmpty(),
            false
        )
        binding.tilPincode.error = null
        binding.tilResidentialAreaDropdown.error = null
        // Values from the backend are master data: shown but not editable
        val masterDefaults = viewModel.selectedVillageMasterDefaults
        binding.tilPincode.isEnabled = masterDefaults?.hasPinCode != true
        binding.tilResidentialAreaDropdown.isEnabled = masterDefaults?.hasResidentialArea != true
    }

    // 1-based, matching how the registration forms store residentialAreaId
    private fun getSelectedResidentialAreaId(): Int =
        residentialAreaEntries.indexOf(binding.actvResidentialAreaDropdown.text?.toString()) + 1

    private fun villageDefaultsValid(): Boolean {
        val pinCode = binding.etPincode.text?.toString()?.trim().orEmpty()
        binding.tilPincode.error = when {
            pinCode.isEmpty() -> getString(R.string.form_input_empty_error)
            pinCode.any { !it.isDigit() } -> getString(R.string.form_input_digit_only_error)
            pinCode.length != PIN_CODE_LENGTH -> getString(R.string.form_input_missing_entry_error, PIN_CODE_LENGTH)
            !VillageDefaults.isValidPinCode(pinCode) -> getString(R.string.form_input_invalid_pincode)
            else -> null
        }
        binding.tilResidentialAreaDropdown.error =
            if (getSelectedResidentialAreaId() <= 0) getString(R.string.form_input_empty_error) else null
        return binding.tilPincode.error == null && binding.tilResidentialAreaDropdown.error == null
    }

    override fun onDestroy() {
        super.onDestroy()
        _binding = null
    }


}
