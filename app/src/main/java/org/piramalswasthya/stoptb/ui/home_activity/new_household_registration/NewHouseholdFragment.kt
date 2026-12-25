package org.piramalswasthya.stoptb.ui.home_activity.new_household_registration

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.FormInputAdapter
import org.piramalswasthya.stoptb.contracts.SpeechToTextContract
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.databinding.AlertConsentBinding
import org.piramalswasthya.stoptb.databinding.FragmentNewHouseholdBinding
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.helpers.LocationCaptureHelper
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.LocationState
import org.piramalswasthya.stoptb.model.Permission
import org.piramalswasthya.stoptb.ui.home_activity.new_household_registration.NewHouseholdViewModel.State
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.utils.HelperUtil
import org.piramalswasthya.stoptb.utils.scrollToFormValidationError
import org.piramalswasthya.stoptb.work.WorkerUtils
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class NewHouseholdFragment : Fragment() {

    @Inject
    lateinit var prefDao: PreferenceDao

    @Inject
    lateinit var roleManager: RoleManager

    private var _binding: FragmentNewHouseholdBinding? = null
    private val binding get() = _binding!!

    private val viewModel: NewHouseholdViewModel by viewModels()

    private var micClickedElementId: Int = -1
    private var editMode: Boolean = false

    // True once the user opts to update the saved location while editing an existing household
    private var updateLocationRequested = false

    private var originalLocationState: LocationState? = null

    // GPS Unavailable checkbox + reason when "update location = Yes" was chosen, restored on "No"
    private var originalGpsUnavailable: Pair<Boolean, String?>? = null

    // Reasons shown in the user's language; the English one is saved (like the camp-site reason)
    private val gpsReasons by lazy { resources.getStringArray(R.array.loc_gps_unavailable_reasons) }
    private val gpsReasonsEnglish by lazy {
        HelperUtil.getLocalizedResources(requireContext(), Languages.ENGLISH)
            .getStringArray(R.array.loc_gps_unavailable_reasons)
    }

    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        viewModel.updateValueByIdAndReturnListIndex(micClickedElementId, value)
            .takeIf { it >= 0 }
            ?.let { binding.form.rvInputForm.adapter?.notifyItemChanged(it) }
    }

    private val locationCapture = LocationCaptureHelper(
        fragment = this,
        screenName = "NewHouseholdFragment",
        isFetching = { viewModel.locationState.value is LocationState.Fetching },
        setFetching = { viewModel.setFetching() },
        onResult = { lat, lon, detail -> viewModel.onLocationResult(lat, lon, detail) },
        onFailed = { reason, detail -> viewModel.onLocationFailed(reason, detail) },
        // Camp site selected meanwhile — location is not needed, ignore late timeout.
        skipCachedFallback = { viewModel.isCampSite.value },
        recheckPermissionBeforeCache = true,
        trackLocationManagerTimeout = true,
    )

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNewHouseholdBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        updateActionBarTitle(getString(R.string.frag_nhhr_title))
    }

    private fun updateActionBarTitle(title: String) {
        when (val host = activity) {
            is VolunteerActivity -> host.updateActionBar(R.drawable.ic__hh, title)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupFormAdapter()
        setupButtons()
        setupReasonDropdown()
        observeViewModel()

        // Auto-capture on first open (prompts for permission if missing)
        if (viewModel.readRecord.value == false) {
            autoCaptureLocation()
        }
    }

    // ─── Setup ───────────────────────────────────────────────────────────────

    // Always tappable while editing: submitForm() says what is missing (a disabled button can't).
    private fun updateSubmitButtonState() {
        binding.btnSubmit.isEnabled = viewModel.readRecord.value == false
    }

    private fun setupFormAdapter() {
        val adapter = FormInputAdapter(
            formValueListener = FormInputAdapter.FormValueListener { formId, index ->
                when (index) {
                    Konstants.micClickIndex -> {
                        micClickedElementId = formId
                        sttContract.launch(Unit)
                    }
                    else -> {
                        viewModel.updateListOnValueChanged(formId, index)
                        hardCodedListUpdate(formId)
                        if (formId == 22) onCampSiteToggled(index)
                        if (formId == 1060) onUpdateLocationToggled(index)   // <-- add
                        updateSubmitButtonState()
                    }
                }
            },
            isEnabled = true
        )
        binding.form.rvInputForm.adapter = adapter
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.formList.collect { list ->
                if (list.isNotEmpty()) {
                    adapter.submitList(list)
                    updateSubmitButtonState()
                }
            }
        }
    }

    private fun setupButtons() {
        // Cancel — show "Are you Sure?" dialog
        binding.btnCancel.setOnClickListener {
            showCancelDialog()
        }

        // Submit
        binding.btnSubmit.setOnClickListener {
            submitForm()
        }

        binding.cbDoorLocked.setOnCheckedChangeListener { _, checked ->
            viewModel.onDoorLockedToggled(checked)
            // 0 members is allowed for a locked door, so an error from an earlier Submit no longer applies.
            if (checked) clearTotalMembersError()
            updateSubmitButtonState()
        }

        // Refresh location
        binding.btnRefreshLocation.setOnClickListener {
            refreshLocation()
        }

        // GPS Unavailable checkbox (camp site = No only — its section is hidden for camp site = Yes)
        binding.cbGpsUnavailable.setOnCheckedChangeListener { _, checked ->
            if (checked == viewModel.isGpsUnavailable.value) return@setOnCheckedChangeListener
            if (checked) cancelLocationFetch()
            viewModel.onGpsUnavailableToggled(checked)
            binding.tilReason.error = null
            if (!checked) autoCaptureLocation()
        }



        // Edit FAB
        // Consent first; declining leaves the household in view mode
        binding.fabEdit.setOnClickListener {
            if (viewModel.getIsConsentAgreed()) enterEditMode()
            else showConsent { enterEditMode() }
        }
    }

    private fun enterEditMode() {
        editMode = true
        viewModel.enableEditMode()
        viewModel.setRecordExists(false)
    }

    private fun observeViewModel() {
        // Record exists → drives view/edit mode
        viewModel.readRecord.observe(viewLifecycleOwner) { recordExists ->
            updateActionBarTitle(
                if (recordExists) getString(R.string.view_household_information)
                else getString(R.string.frag_nhhr_title)
            )
            // Edit FAB is the only way back into edit mode — hide it below full permission.
            val canEditHousehold = roleManager.privilegesUnion().householdPermission == Permission.FULL
            binding.fabEdit.visibility = if (recordExists && canEditHousehold) View.VISIBLE else View.GONE
            binding.btnSubmit.visibility = if (!recordExists) View.VISIBLE else View.GONE
            updateSubmitButtonState()
            binding.btnCancel.visibility = if (!recordExists) View.VISIBLE else View.GONE
            binding.cbDoorLocked.isEnabled = !recordExists
            updateLocationControls()


            val adapter = binding.form.rvInputForm.adapter as? FormInputAdapter
            adapter?.isEnabled = !recordExists
            adapter?.notifyDataSetChanged()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isDoorLocked.collect { checked ->
                if (binding.cbDoorLocked.isChecked != checked) {
                    binding.cbDoorLocked.isChecked = checked
                }
                updateSubmitButtonState()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isCampSite.collect { camp ->
                binding.llGpsSection.visibility = if (camp) View.GONE else View.VISIBLE
                binding.llCampSite.visibility = if (camp) View.VISIBLE else View.GONE
                if (camp) cancelLocationFetch()
                updateLocationControls()
                updateSubmitButtonState()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isGpsUnavailable.collect { unavailable ->
                if (binding.cbGpsUnavailable.isChecked != unavailable) {
                    binding.cbGpsUnavailable.isChecked = unavailable
                }
                updateLocationControls()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.gpsUnavailableReason.collect { reason ->
                val shown = displayedGpsReason(reason)
                if (binding.acvReason.text.toString() != shown) binding.acvReason.setText(shown, false)
            }
        }

        // Save state
        viewModel.state.observe(viewLifecycleOwner) { s ->
            when (s) {
                State.IDLE -> Unit
                State.SAVING -> {
                    binding.llContent.visibility = View.GONE
                    binding.pbForm.visibility = View.VISIBLE
                }
                State.SAVE_SUCCESS -> {
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                    val (doorLockSave, promptMembers) = viewModel.consumeSaveNavigation()
                    // Upload now instead of waiting up to 15 min for the heartbeat (debounced by the sync gate)
                    if (viewModel.consumeUploadAfterSave()) {
                        WorkerUtils.triggerAmritPushWorker(requireContext().applicationContext, "DIRECT_SAVE")
                    }
                    Toast.makeText(
                        context,
                        getString(
                            when {
                                doorLockSave -> R.string.door_lock_saved
                                !editMode -> R.string.registration_successful
                                else -> R.string.save_successful
                            }
                        ),
                        Toast.LENGTH_LONG
                    ).show()
                    viewModel.resetState()
                    when {
                        doorLockSave -> findNavController().navigateUp()
                        promptMembers -> {
                            if (!editMode) viewModel.setRecordExists(true)
                            showNextScreenAlert()
                        }
                        else -> findNavController().navigateUp()
                    }
                }
                State.SAVE_FAILED -> {
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                    Toast.makeText(
                        context,
                        getString(R.string.something_wend_wong_contact_testing),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        // Loading state
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isLoading.collect { loading ->
                if (loading) {
                    binding.llContent.visibility = View.GONE
                    binding.llLoading.visibility = View.VISIBLE
                } else {
                    binding.llContent.visibility = View.VISIBLE
                    binding.llLoading.visibility = View.GONE
                }
            }
        }

        // Location state
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.locationState.collect { state ->
                updateLocationUI(state)
            }
        }

        // Location diagnostic detail — why the status above is what it is
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.locationDetail.collect { detail ->
                if (detail.isNullOrBlank()) {
                    binding.tvLocationDetail.visibility = View.GONE
                } else {
                    binding.tvLocationDetail.text = detail
                    binding.tvLocationDetail.visibility = View.VISIBLE
                }
            }
        }


    }


    // Refresh only the row whose value the dataset changed. notifyDataSetChanged() here rebinds every
    // row and reshuffles recycled views between fields; a focused EditText then keeps showing another
    // field's text (e.g. village name inside Mobile No).
    private fun hardCodedListUpdate(formId: Int) {
        val targetIds = when (formId) {
            23 -> listOf(24, 25, 8) // villageHamlet changed → address auto-filled, pincode & residential area reset
            1002 -> listOf(2)   // mobileNotAvailable toggled → mobileNoHeadOfFamily cleared/enabled/disabled
            else -> return // address (24) edits: its own watcher already shows the validation error
        }
        requireActivity().currentFocus?.clearFocus()
        val rv = binding.form.rvInputForm
        if (formId == 1002) {
            // Toggling "Mobile Number Not Available" must never leave a keyboard open.
            (requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(rv.windowToken, 0)
        }
        rv.post {
            val adapter = rv.adapter as? FormInputAdapter ?: return@post
            targetIds.forEach { targetId ->
                val position = adapter.currentList.indexOfFirst { it.id == targetId }
                if (position >= 0) adapter.notifyItemChanged(position)
            }
        }
    }

    private fun updateLocationUI(state: LocationState) {
        binding.pbLocation.visibility = if (state is LocationState.Fetching) View.VISIBLE else View.GONE
        updateLocationControls()

        when (state) {
            is LocationState.Idle -> {
                setStatusText("", "#FF9800")
                binding.etDigipin.setText("")
            }
            is LocationState.Fetching -> {
                setStatusText(getString(R.string.loc_status_fetching), "#FF9800")
                binding.etDigipin.setText("")
            }
            is LocationState.Captured -> {
                setStatusText(getString(R.string.loc_status_captured), "#4CAF50")
                binding.etDigipin.setText(formatDigiPin(state.digipin))
            }
            is LocationState.Failed.PermissionDenied -> failedUi(getString(R.string.loc_status_permission_denied))
            is LocationState.Failed.GpsDisabled -> failedUi(getString(R.string.loc_status_gps_disabled))
            is LocationState.Failed.NoSignal -> failedUi(getString(R.string.loc_status_failed))
            is LocationState.Failed.OutsideIndia -> {
                failedUi(getString(R.string.loc_status_failed))
                Toast.makeText(context, getString(R.string.loc_msg_outside_india), Toast.LENGTH_LONG).show()
            }
            is LocationState.Failed.NoGpsProvider -> failedUi(getString(R.string.loc_status_no_gps_provider))
            is LocationState.Failed.Timeout -> failedUi(getString(R.string.loc_status_timeout))
        }
        updateSubmitButtonState()
    }

    private fun failedUi(text: String) {
        setStatusText(text, "#F44336")
        binding.etDigipin.setText("")
    }
    private fun formatDigiPin(pin: String): String {
        val clean = pin.replace("-", "")
        if (clean.length == 10) {
            return "${clean.substring(0, 4)}-${clean.substring(4, 8)}-${clean.substring(8, 10)}"
        }
        return pin
    }

    private fun formatEpochToDateTime(epochStr: String): String {
        return epochStr.toLongOrNull()?.let {
            try {
                java.text.SimpleDateFormat("dd-MM-yyyy HH:mm:ss", java.util.Locale.ENGLISH)
                    .format(java.util.Date(it))
            } catch (e: Exception) {
                epochStr
            }
        } ?: epochStr
    }

    private fun setStatusText(text: String, colorHex: String) {
        binding.tvLocationStatus.text = text
        // An empty chip still draws its background as a small dot
        binding.tvLocationStatus.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        try {
            binding.tvLocationStatus.setTextColor(android.graphics.Color.parseColor(colorHex))
        } catch (_: Exception) {}
    }





    private fun autoCaptureLocation() = locationCapture.capture()

    private fun refreshLocation() = locationCapture.capture()


    private fun submitForm() {
        activity?.currentFocus?.clearFocus()
        val adapter = binding.form.rvInputForm.adapter as? FormInputAdapter
        // An error from an earlier Submit would otherwise block a door-locked save.
        clearTotalMembersError()
        val emptyError = getString(R.string.form_input_empty_error)
        val formatError = adapter?.firstFormatErrorIndex(emptyError) ?: -1
        val mandatoryComplete = viewModel.isTotalMembersValid()
                && viewModel.isLocationValid()
                && adapter?.hasEmptyRequired() != true
                && formatError == -1
        when (DoorLockSubmit.resolve(viewModel.isDoorLocked.value, mandatoryComplete)) {
            DoorLockSubmit.Result.DOOR_LOCK -> {
                if (formatError != -1) {
                    adapter?.notifyItemChanged(formatError)
                    binding.form.rvInputForm.scrollToFormValidationError(formatError)
                    return
                }
                viewModel.saveForm(asDoorLock = true)
            }
            DoorLockSubmit.Result.BLOCKED -> {
                if (!validateTotalMembers()) return
                if (!validateCurrentPage()) return
                if (!validateLocationSection()) return
            }
            DoorLockSubmit.Result.COMPLETE -> {
                if (!validateTotalMembers()) return
                if (!validateCurrentPage()) return
                if (!validateLocationSection()) return
                if (!viewModel.getIsConsentAgreed()) {
                    // Agree saves straight away, no second Submit
                    showConsent { viewModel.saveForm(asDoorLock = false) }
                    return
                }
                viewModel.saveForm(asDoorLock = false)
            }
        }
    }

    // Runs once when the user agrees; cleared on decline
    private var onConsentAgreed: (() -> Unit)? = null

    private fun showConsent(onAgreed: () -> Unit) {
        if (consentAlert.isShowing) return
        onConsentAgreed = onAgreed
        consentAlert.show()
    }

    private val consentAlert by lazy {
        val alertBinding = AlertConsentBinding.inflate(layoutInflater, binding.root, false)
        alertBinding.textView4.text = getString(R.string.consent_alert_title)
        alertBinding.scrollableText.text = getString(R.string.consent_text)
        alertBinding.scrollableText.movementMethod = android.text.method.ScrollingMovementMethod()

        val alertDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(alertBinding.root)
            .setCancelable(false)
            .create()

        alertBinding.scrollableText.setOnClickListener {
            alertBinding.checkBox.isChecked = !alertBinding.checkBox.isChecked
        }
        alertBinding.btnNegative.setOnClickListener {
            onConsentAgreed = null
            alertDialog.dismiss()
        }
        alertBinding.btnPositive.setOnClickListener {
            if (alertBinding.checkBox.isChecked) {
                viewModel.setConsentAgreed()
                alertDialog.dismiss()
                val pendingAction = onConsentAgreed
                onConsentAgreed = null
                pendingAction?.invoke()
            } else {
                Toast.makeText(
                    context,
                    getString(R.string.please_tick_the_checkbox),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        alertDialog
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
    }

    private fun validateCurrentPage(): Boolean {
        hideKeyboard()
        val result = (binding.form.rvInputForm.adapter as? FormInputAdapter)
            ?.validateInput(resources, binding.form.rvInputForm)
        Timber.d("Validation : $result")
        return result == -1
    }

    private fun clearTotalMembersError() {
        val position = viewModel.clearTotalMembersError()
        if (position >= 0) binding.form.rvInputForm.adapter?.notifyItemChanged(position)
    }

    private fun validateTotalMembers(): Boolean {
        if (viewModel.isTotalMembersValid()) return true
        hideKeyboard()
        val position = viewModel.setTotalMembersError()
        if (position >= 0) {
            val rv = binding.form.rvInputForm
            rv.adapter?.notifyItemChanged(position)
            rv.scrollToFormValidationError(position)
            // The scroll ends by focusing the number box, and TalkBack reading that box would cut this off.
            // Read the error only then: the user may have corrected it or ticked Door locked meanwhile.
            rv.postDelayed({
                viewModel.formList.value.getOrNull(position)?.errorText?.let(rv::announceForAccessibility)
            }, ERROR_ANNOUNCEMENT_DELAY_MS)
        }
        return false
    }

    private fun validateLocationSection(): Boolean {
        if (viewModel.isLocationValid()) return true
        if (viewModel.isGpsUnavailable.value) {
            binding.tilReason.error = getString(R.string.loc_err_reason_required)
        } else {
            Toast.makeText(context, getString(R.string.loc_err_location_required), Toast.LENGTH_LONG).show()
        }
        binding.nestedScroll.post {
            binding.nestedScroll.smoothScrollTo(0, binding.cardLocation.top)
        }
        return false
    }


    private fun showCancelDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.dialog_cancel_title))
            .setMessage(getString(R.string.dialog_cancel_message))
            .setCancelable(false)
            .setPositiveButton(getString(R.string.dialog_yes)) { dialog, _ ->
                dialog.dismiss()
                if (isAdded) {
                    findNavController().popBackStack(R.id.volunteerHomeFragment, false)
                }
            }
            .setNegativeButton(getString(R.string.dialog_no)) { dialog, _ ->
                dialog.dismiss()
                // Do nothing — preserve all form data
            }
            .show()
    }

    private fun showNextScreenAlert() {
        if (!isAdded) return
        if (viewModel.linkBenId != 0L) {
            android.widget.Toast.makeText(requireContext(), "Beneficiary linked as Head of Family successfully", android.widget.Toast.LENGTH_SHORT).show()
            val popped = findNavController().popBackStack(R.id.nonHHFragment, false)
            if (!popped) findNavController().navigateUp()
        } else {
            MaterialAlertDialogBuilder(requireContext())
                .setMessage(getString(R.string.proceed_to_register_hof))
                .setCancelable(false)
                .setPositiveButton(getString(R.string.yes)) { dialog, _ ->
                    dialog.dismiss()
                    if (isAdded) {
                        findNavController().navigate(
                            NewHouseholdFragmentDirections.actionNewHouseholdFragmentToNewBenRegFragment(
                                 hhId = viewModel.getHHId(),
                                relToHeadId = 18
                            )
                        )
                    }
                }
                .setNegativeButton(getString(R.string.no)) { dialog, _ ->
                    dialog.dismiss()
                    if (isAdded) findNavController().navigateUp()
                }
                .show()
        }
    }

    private fun isLocationEditable(): Boolean {
        val editing = viewModel.readRecord.value == false
        return editing && (!editMode
                || updateLocationRequested
                || viewModel.locationState.value !is LocationState.Captured)
    }

    private fun updateLocationControls() {
        if (_binding == null) return
        val editable = isLocationEditable()
        val gpsUnavailable = viewModel.isGpsUnavailable.value
        binding.btnRefreshLocation.isEnabled =
            editable && !gpsUnavailable && viewModel.locationState.value !is LocationState.Fetching
        // Lives inside the GPS section, so camp site = Yes hides it with that section
        binding.cbGpsUnavailable.visibility = if (editable || gpsUnavailable) View.VISIBLE else View.GONE
        binding.cbGpsUnavailable.isEnabled = editable
        binding.llGpsReason.visibility = if (gpsUnavailable) View.VISIBLE else View.GONE
        binding.tilDigipin.visibility = if (gpsUnavailable) View.GONE else View.VISIBLE
        binding.tilReason.isEnabled = editable
        binding.acvReason.isEnabled = editable
    }

    private fun setupReasonDropdown() {
        binding.acvReason.setAdapter(
            ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, gpsReasons)
        )
        binding.acvReason.setOnItemClickListener { _, _, position, _ ->
            viewModel.onGpsUnavailableReasonSelected(gpsReasonsEnglish.getOrNull(position) ?: gpsReasons[position])
            binding.tilReason.error = null
            updateSubmitButtonState()
        }
    }

    // Saved English reason → the same reason in the user's language (any other stored text is shown as is)
    private fun displayedGpsReason(reason: String?): String {
        if (reason.isNullOrBlank()) return ""
        val index = gpsReasonsEnglish.indexOf(reason)
        return if (index >= 0) gpsReasons.getOrNull(index) ?: reason else reason
    }

    private fun onCampSiteToggled(index: Int) {
        Timber.d("CampSite toggled: index=$index")   // check this in logcat
        viewModel.onCampSiteChanged(index == 0)      // 0 = Yes, 1 = No
        if (viewModel.isCampSite.value) {
            cancelLocationFetch()
        } else if (!viewModel.isGpsUnavailable.value) {
            val s = viewModel.locationState.value
            if (s !is LocationState.Captured && s !is LocationState.Fetching) autoCaptureLocation()
        }
    }

    private fun onUpdateLocationToggled(index: Int) {
        if (index == 0) {   // Yes
            if (originalLocationState == null) {
                originalLocationState = viewModel.locationState.value
                originalGpsUnavailable = viewModel.isGpsUnavailable.value to viewModel.gpsUnavailableReason.value
            }
            updateLocationRequested = true
            updateLocationControls()
            if (!viewModel.isCampSite.value && !viewModel.isGpsUnavailable.value) autoCaptureLocation()
        } else {            // No → drop any new capture, keep the saved location
            updateLocationRequested = false
            cancelLocationFetch()
            originalGpsUnavailable?.let { (checked, reason) -> viewModel.restoreGpsUnavailable(checked, reason) }
            originalGpsUnavailable = null
            originalLocationState?.let { viewModel.restoreLocationState(it) }
            originalLocationState = null
            updateLocationControls()
            updateSubmitButtonState()
        }
    }

    private fun cancelLocationFetch() = locationCapture.cancel()


    override fun onDestroyView() {
        locationCapture.cancel()
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        // Longer than the scroll helper needs to focus the row, including its 150 ms retry.
        const val ERROR_ANNOUNCEMENT_DELAY_MS = 500L
    }
}