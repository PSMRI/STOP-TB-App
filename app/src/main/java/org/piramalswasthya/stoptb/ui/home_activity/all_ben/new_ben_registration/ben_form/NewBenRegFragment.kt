package org.piramalswasthya.stoptb.ui.home_activity.all_ben.new_ben_registration.ben_form

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.navigation.fragment.findNavController
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.LinkHouseholdAgeRules
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.adapters.FormInputAdapter
import org.piramalswasthya.stoptb.contracts.SpeechToTextContract
import org.piramalswasthya.stoptb.databinding.AlertConsentBinding
import org.piramalswasthya.stoptb.databinding.FragmentNewBenRegBinding
import org.piramalswasthya.stoptb.databinding.LayoutViewMediaBinding
import org.piramalswasthya.stoptb.helpers.ImageUtils
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.helpers.LocationCaptureHelper
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.LocationState
import org.piramalswasthya.stoptb.model.Permission
import org.piramalswasthya.stoptb.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegViewModel.State
import org.piramalswasthya.stoptb.ui.link_household.LinkHouseholdDialog
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.utils.HelperUtil
import org.piramalswasthya.stoptb.work.WorkerUtils
import timber.log.Timber
import java.io.File

@AndroidEntryPoint
class NewBenRegFragment : Fragment() {

    @Inject
    lateinit var prefDao: PreferenceDao

    @Inject
    lateinit var roleManager: RoleManager

    private var _binding: FragmentNewBenRegBinding? = null
    private val binding get() = _binding!!

    private val viewModel: NewBenRegViewModel by viewModels()

    // ─── Speech to text ──────────────────────────────────────────────────
    private var micClickedElementId: Int = -1
    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        if (_binding == null || !isAdded) return@registerForActivityResult
        val formatted = value.uppercase()
        viewModel.updateValueByIdAndReturnListIndex(micClickedElementId, formatted)
            .takeIf { it >= 0 }
            ?.let { binding.form.rvInputForm.adapter?.notifyItemChanged(it) }
    }

    // ─── Camera ──────────────────────────────────────────────────────────
    private var latestTmpUri: Uri? = null
    private var continuePreviewAfterPhoto = false
    private val takePicture = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            latestTmpUri?.let { uri -> validateFaceAndAcceptPhoto(uri) }
        } else {
            continuePreviewAfterPhoto = false
        }
    }

    // ─── Location (standalone only) ──────────────────────────────────────
    private var suppressRadioCallbacks = false

    // GPS Unavailable reasons shown in the user's language; the English one is saved (like the camp-site reason)
    private val gpsReasons by lazy { resources.getStringArray(R.array.loc_gps_unavailable_reasons) }
    private val gpsReasonsEnglish by lazy {
        HelperUtil.getLocalizedResources(requireContext(), Languages.ENGLISH)
            .getStringArray(R.array.loc_gps_unavailable_reasons)
    }

    private val locationCapture = LocationCaptureHelper(
        fragment = this,
        screenName = "NewBenRegFragment",
        isFetching = { viewModel.locationState.value is LocationState.Fetching },
        setFetching = { viewModel.setFetching() },
        onResult = { lat, lon, detail -> viewModel.onLocationResult(lat, lon, detail) },
        onFailed = { reason, detail -> viewModel.onLocationFailed(reason, detail) },
        // A new capture replaces any legacy "GPS unavailable" state so the captured location is saved.
        beforeFetch = { viewModel.onGpsUnavailableToggled(false) },
    )

    // ─── Inflate ─────────────────────────────────────────────────────────
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNewBenRegBinding.inflate(layoutInflater, container, false)
        return binding.root
    }

    override fun onResume() {
        super.onResume()
    }

    // ─── onViewCreated ───────────────────────────────────────────────────
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)



        // Back press — show discard dialog in edit mode
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val isEditMode = viewModel.recordExists.value == false
                    if (isEditMode) showDiscardDialog()
                    else {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )

        // Toolbar back arrow — same discard logic as back press
        activity?.let { act ->
            val toolbar = when (act) {
                is VolunteerActivity -> act.findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
                else -> null
            }
            toolbar?.setNavigationOnClickListener {
                if (!isAdded) return@setNavigationOnClickListener
                val isEditMode = viewModel.recordExists.value == false
                if (isEditMode) showDiscardDialog()
                else {
                    try { findNavController().popBackStack() }
                    catch (e: Exception) { Timber.e(e); requireActivity().onBackPressedDispatcher.onBackPressed() }
                }
            }
        }

        binding.cvPatientInformation.visibility = View.GONE

        // Location section
        binding.cardLocation.visibility = View.VISIBLE
        setupLocationSection()
        if (viewModel.isStandalone && viewModel.recordExists.value == false
            && !viewModel.isEditingExisting && viewModel.getIsConsentAgreed()) {
            captureLocationSilently()
        }

        // Submit button
        binding.btnSubmit.setOnClickListener {
            if (validateCurrentPage() && validateGpsUnavailableReason()) {
                showPreview()
            }
        }

        binding.btnLinkHousehold.setOnClickListener {
            triggerLinkHouseholdFlow(viewModel.benIdFromArgs)
        }

        binding.btnCancel.setOnClickListener {
            val isEditMode = viewModel.recordExists.value == false
            if (isEditMode) showDiscardDialog()
            else {
                findNavController().popBackStack()
            }
        }

        // Death badge visibility
        viewModel.isDeath.observe(viewLifecycleOwner) { isDeath ->
            val recordExists = viewModel.recordExists.value ?: false
            // Can fire after the recordExists observer below — needs the same permission gate,
            // or it silently re-shows the Edit FAB once isDeath loads.
            binding.fabEdit.visibility =
                if (isDeath || !recordExists || !canEditRecord()) View.GONE else View.VISIBLE
        }

        // Set up adapter
        val adapter = FormInputAdapter(
            imageClickListener = FormInputAdapter.ImageClickListener {
                viewModel.setCurrentImageFormId(it)
                takeImage()
            },
            formValueListener = FormInputAdapter.FormValueListener { formId, index ->
                when (index) {
                    Konstants.micClickIndex -> {
                        micClickedElementId = formId
                        sttContract.launch(Unit)
                    }
                    else -> {
                        viewModel.updateListOnValueChanged(formId, index)
                        hardCodedListUpdate(formId)
                        if (formId == 1060) onUpdateLocationToggled(index)

                    }
                }
            },
            sendOtpClickListener = FormInputAdapter.SendOtpClickListener { _, _, _, _, _, _, _ -> },
            selectImageClickListener = FormInputAdapter.SelectUploadImageClickListener { },
            viewDocumentListner = FormInputAdapter.ViewDocumentOnClick { },
            pencilEditClickListener = FormInputAdapter.PencilEditClickListener { formId ->
                val idx = viewModel.enableFieldEditAndGetIndex(formId)
                if (idx >= 0) binding.form.rvInputForm.adapter?.notifyItemChanged(idx)
            },
            isEnabled = true,
        )
        binding.form.rvInputForm.adapter = adapter
        binding.form.rvInputForm.itemAnimator = null

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.formList.collect {
                if (it.isNotEmpty()) adapter.submitList(it)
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

        // Record exists observer
        viewModel.recordExists.observe(viewLifecycleOwner) { recordExists ->
            // Edit FAB is the only way back into edit mode — hide it below full permission.
            binding.fabEdit.visibility = if (recordExists && canEditRecord()) View.VISIBLE else View.GONE
            binding.btnSubmit.visibility = if (recordExists) View.GONE else View.VISIBLE
            binding.btnLinkHousehold.visibility = if (!recordExists && viewModel.showLinkHouseholdButton) View.VISIBLE else View.GONE
            adapter.isEnabled = !recordExists
            updateLocationControls()
            updateCampSiteBox()
            updateCampSiteBox()
            updateSubmitButtonState()
            if (!recordExists && !viewModel.getIsConsentAgreed()) consentAlert.show()
        }

        // State observer
        viewModel.state.observe(viewLifecycleOwner) { state ->
            when (state!!) {
                State.IDLE -> { }
                State.SAVING -> {
                    binding.llContent.visibility = View.GONE
                    binding.pbForm.visibility = View.VISIBLE
                }
                State.SAVE_SUCCESS -> {
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                    val toastMessageResId =
                        if (viewModel.isDataUpdateFlow) R.string.data_update_successful else R.string.registration_successful
                    Toast.makeText(context, resources.getString(toastMessageResId), Toast.LENGTH_LONG).show()
                    try {
                        if (viewModel.isDataUpdateFlow.not()) {
                            WorkerUtils.triggerAmritPushWorker(requireContext(), "DIRECT_SAVE")
                        }
                        if (viewModel.isNonHHArg) {
                            val popped = findNavController().popBackStack(R.id.nonHHFragment, false)
                            if (!popped) findNavController().navigateUp()
                        } else if (viewModel.relToHeadId == 18) {
                            val popped = findNavController().popBackStack(R.id.allHouseholdFragment, false)
                            if (!popped) findNavController().navigateUp()
                        } else {
                            findNavController().navigateUp()
                        }
                    } catch (e: Exception) { Timber.e(e) }
                }
                State.SAVE_FAILED -> {
                    binding.llContent.visibility = View.VISIBLE
                    binding.pbForm.visibility = View.GONE
                    Toast.makeText(context, resources.getString(R.string.something_wend_wong_contact_testing), Toast.LENGTH_LONG).show()
                }
            }
        }

        // Edit FAB
        binding.fabEdit.setOnClickListener {
            fabEditClickEvent()
            adapter.isEnabled = true
            adapter.notifyDataSetChanged()
        }

        // Also runs for a view recreated mid-edit: the session lives in the ViewModel, so this
        // only restores the controls and keeps a location update already in progress.
        if (viewModel.isDataUpdateFlow || viewModel.isEditingExisting) {
            viewLifecycleOwner.lifecycleScope.launch {
                viewModel.isLoading.first { !it }
                fabEditClickEvent()
                adapter.isEnabled = true
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun fabEditClickEvent() {
        viewModel.startEditSession()

        suppressRadioCallbacks = true
        if (viewModel.locationOverridden) binding.rbUpdateYes.isChecked = true
        else binding.rbUpdateNo.isChecked = true
        // Equals the original camp-site choice until the user picks "update = Yes" and changes it
        binding.rgCampSite.check(if (viewModel.isCampSite.value) R.id.rb_camp_yes else R.id.rb_camp_no)
        suppressRadioCallbacks = false
        viewModel.setRecordExist(false)
        viewModel.enableEditMode()
        binding.fabEdit.visibility = View.GONE
        binding.btnSubmit.visibility = View.VISIBLE
    }

    // Both fabEdit observers must call this rather than recompute their own check — isDeath
    // and recordExists are independent LiveData that can fire in either order.
    private fun canEditRecord(): Boolean {
        val union = roleManager.privilegesUnion()
        return if (viewModel.isNonHHArg) {
            union.nonHouseholdPermission == Permission.FULL
        } else {
            union.beneficiaryPermission == Permission.FULL
        }
    }

    // ─── Location section setup (standalone only) ─────────────────────────
    private fun setupLocationSection() {
        binding.btnRefreshLocation.setOnClickListener { refreshLocation() }

        binding.rgUpdateLocation.setOnCheckedChangeListener { _, checkedId ->
            if (!suppressRadioCallbacks) onUpdateLocationChanged(checkedId == R.id.rb_update_yes)
        }
        binding.rgCampSite.setOnCheckedChangeListener { _, checkedId ->
            if (!suppressRadioCallbacks) onCampSiteChoiceChanged(checkedId == R.id.rb_camp_yes)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.locationState.collect { state -> updateLocationUI(state) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.locationDetail.collect { detail -> updateLocationDetailText(detail) }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isCampSite.collect {
                updateCampSiteBox()
                updateLocationControls()
                updateSubmitButtonState()
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.gpsUnavailableReason.collect { reason ->
                updateCampSiteBox()
                val shown = displayedGpsReason(reason)
                if (binding.acvReason.text.toString() != shown) binding.acvReason.setText(shown, false)
                updateSubmitButtonState()
            }
        }

        // GPS Unavailable checkbox (camp site = No only — its section is hidden for camp site = Yes)
        binding.cbGpsUnavailable.setOnCheckedChangeListener { _, checked ->
            if (checked == viewModel.isGpsUnavailable.value) return@setOnCheckedChangeListener
            if (checked) cancelLocationFetch()
            viewModel.onGpsUnavailableToggled(checked)
            binding.tilReason.error = null
            if (!checked) captureLocationSilently()
        }
        binding.acvReason.setAdapter(
            ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, gpsReasons)
        )
        binding.acvReason.setOnItemClickListener { _, _, position, _ ->
            viewModel.onGpsUnavailableReasonSelected(gpsReasonsEnglish.getOrNull(position) ?: gpsReasons[position])
            binding.tilReason.error = null
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isGpsUnavailable.collect { unavailable ->
                if (binding.cbGpsUnavailable.isChecked != unavailable) {
                    binding.cbGpsUnavailable.isChecked = unavailable
                }
                updateLocationControls()
                updateSubmitButtonState()
            }
        }
    }

    // Saved English reason → the same reason in the user's language (any other stored text is shown as is)
    private fun displayedGpsReason(reason: String?): String {
        if (reason.isNullOrBlank()) return ""
        val index = gpsReasonsEnglish.indexOf(reason)
        return if (index >= 0) gpsReasons.getOrNull(index) ?: reason else reason
    }


    // Shows the "registration done at camp site" box instead of the DIGIPIN section when the
    // record has no GPS (camp site / unavailable) and the user is not actively editing it.
    private fun updateCampSiteBox() {
        if (_binding == null) return
        val showBox = viewModel.isCampSite.value
        binding.llGpsSection.visibility = if (showBox) View.GONE else View.VISIBLE
        binding.llCampSite.visibility = if (showBox) View.VISIBLE else View.GONE
        if (showBox) {
            binding.tvCampSiteMsg.text = viewModel.gpsUnavailableReason.value
                ?.takeIf { it.isNotBlank() }
                ?: getString(R.string.loc_camp_site_msg)
        }
    }

    private fun isLocationEditable(): Boolean {
        if (viewModel.recordExists.value != false) return false
        return if (viewModel.isEditingExisting) viewModel.locationOverridden && !viewModel.isCampSite.value
        else viewModel.isStandalone
    }

    private fun updateLocationControls() {
        if (_binding == null) return
        val editing = viewModel.recordExists.value == false
        binding.llUpdateLocation.visibility =
            if (editing && viewModel.isEditingExisting) View.VISIBLE else View.GONE
        binding.llCampSiteChoice.visibility =
            if (editing && viewModel.isEditingExisting && viewModel.locationOverridden) View.VISIBLE else View.GONE
        // A new member of a household inherits the household location, so no refresh there
        binding.btnRefreshLocation.visibility =
            if (viewModel.isStandalone || viewModel.isEditingExisting) View.VISIBLE else View.GONE
        val locationEditable = isLocationEditable()
        val gpsUnavailable = viewModel.isGpsUnavailable.value
        binding.btnRefreshLocation.isEnabled =
            locationEditable && !gpsUnavailable && viewModel.locationState.value !is LocationState.Fetching
        // Lives inside the GPS section, so camp site = Yes hides it with that section
        binding.cbGpsUnavailable.visibility =
            if (locationEditable || gpsUnavailable) View.VISIBLE else View.GONE
        binding.cbGpsUnavailable.isEnabled = locationEditable
        binding.llGpsReason.visibility = if (gpsUnavailable) View.VISIBLE else View.GONE
        binding.tilDigipin.visibility = if (gpsUnavailable) View.GONE else View.VISIBLE
        binding.tilReason.isEnabled = locationEditable
        binding.acvReason.isEnabled = locationEditable
    }

    private fun updateSubmitButtonState() {
        if (_binding == null) return
        val locationOk = when {
            viewModel.isEditingExisting && !viewModel.locationOverridden -> true
            // GPS Unavailable ticked: stays tappable so a missing reason is reported on Submit
            viewModel.isStandalone || viewModel.isEditingExisting ->
                viewModel.isLocationValid() || viewModel.isGpsUnavailable.value
            else -> true
        }
        binding.btnSubmit.isEnabled = locationOk
    }

    private fun validateGpsUnavailableReason(): Boolean {
        if (!isLocationEditable() || viewModel.isCampSite.value || !viewModel.isGpsUnavailable.value) return true
        if (!viewModel.gpsUnavailableReason.value.isNullOrBlank()) return true
        binding.tilReason.error = getString(R.string.loc_err_reason_required)
        binding.nestedScroll.post { binding.nestedScroll.smoothScrollTo(0, binding.cardLocation.top) }
        return false
    }

    private fun onUpdateLocationToggled(index: Int) {
        onUpdateLocationChanged(index == 0)
    }

    private fun cancelLocationFetch() = locationCapture.cancel()

    private fun onUpdateLocationChanged(yes: Boolean) {
        if (yes == viewModel.locationOverridden) return
        viewModel.setLocationOverridden(yes)
        if (yes) {
            suppressRadioCallbacks = true
            binding.rgCampSite.check(
                if (viewModel.isCampSite.value) R.id.rb_camp_yes else R.id.rb_camp_no
            )
            suppressRadioCallbacks = false
            if (!viewModel.isCampSite.value && !viewModel.isGpsUnavailable.value) captureLocationSilently()
        } else {
            cancelLocationFetch()
            viewModel.onCampSiteChanged(viewModel.originalCampSite)
            viewModel.restoreOriginalGpsUnavailable()
            viewModel.originalLocationState?.let { viewModel.restoreLocationState(it) }
        }
        updateCampSiteBox()
        updateLocationControls()
        updateSubmitButtonState()
    }

    private fun onCampSiteChoiceChanged(camp: Boolean) {
        if (camp == viewModel.isCampSite.value) return
        viewModel.onCampSiteChanged(camp)
        if (camp) {
            cancelLocationFetch()
        } else if (!viewModel.isGpsUnavailable.value) {
            val s = viewModel.locationState.value
            if (s !is LocationState.Captured && s !is LocationState.Fetching) captureLocationSilently()
        }
        updateCampSiteBox()
        updateLocationControls()
        updateSubmitButtonState()
    }



    // ─── Location UI updates ─────────────────────────────────────────────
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

    private fun updateLocationDetailText(detail: String?) {
        if (detail.isNullOrBlank()) {
            binding.tvLocationDetail.visibility = View.GONE
        } else {
            binding.tvLocationDetail.text = detail
            binding.tvLocationDetail.visibility = View.VISIBLE
        }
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
        try { binding.tvLocationStatus.setTextColor(android.graphics.Color.parseColor(colorHex)) }
        catch (_: Exception) {}
    }

    // ─── Location capture ─────────────────────────────────────────────────
    private fun captureLocationSilently() = locationCapture.capture()

    private fun refreshLocation() = locationCapture.capture()

    // ─── Location validation (standalone only) ───────────────────────────
    private fun validateLocationSection(): Boolean {
        if (viewModel.isLocationValid()) return true
        Toast.makeText(context, getString(R.string.loc_err_location_required), Toast.LENGTH_LONG).show()
        binding.nestedScroll.post { binding.nestedScroll.smoothScrollTo(0, binding.cardLocation.top) }
        return false
    }

    // ─── onStart ──────────────────────────────────────────────────────────
    override fun onStart() {
        super.onStart()
        val isNonHH = viewModel.isNonHHArg || (viewModel.benIdFromArgs != 0L && viewModel.showLinkHouseholdButton)
        val title = when {
            viewModel.isDataUpdateFlow -> getString(R.string.beneficiary_details)
            isNonHH                     -> getString(R.string.title_new_non_hh_reg)
            viewModel.relToHeadId == 18 -> getString(R.string.title_new_ben_reg_hof)
            viewModel.relToHeadId > 0   -> getString(R.string.title_new_ben_reg_non_hof)
            else                        -> getString(R.string.frag_new_ben_reg_type_title)
        }
        val icon = if (viewModel.relToHeadId == 18) R.drawable.ic__hh else R.drawable.ic__ben
        activity?.let {
            when (it) {
                is VolunteerActivity -> it.updateActionBar(icon, title)
            }
        }
    }

    // ─── Consent popup ───────────────────────────────────────────────────
    private val consentAlert by lazy {
        val alertBinding = AlertConsentBinding.inflate(layoutInflater, binding.root, false)
        alertBinding.textView4.text = resources.getString(R.string.consent_alert_title)
        alertBinding.scrollableText.text = resources.getString(R.string.consent_text)
        alertBinding.scrollableText.movementMethod = android.text.method.ScrollingMovementMethod()

        val alertDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(alertBinding.root)
            .setCancelable(false)
            .create()

        alertBinding.scrollableText.setOnClickListener {
            alertBinding.checkBox.isChecked = !alertBinding.checkBox.isChecked
        }
        alertBinding.btnNegative.setOnClickListener {
            alertDialog.dismiss()
            try { findNavController().navigateUp() } catch (e: Exception) { alertDialog.dismiss() }
        }
        alertBinding.btnPositive.setOnClickListener {
            if (alertBinding.checkBox.isChecked) {
                viewModel.setConsentAgreed()
                alertDialog.dismiss()
                if (viewModel.isStandalone && viewModel.recordExists.value == false && !viewModel.isEditingExisting) {
                    captureLocationSilently()
                }
            } else {
                Toast.makeText(context, resources.getString(R.string.please_tick_the_checkbox), Toast.LENGTH_SHORT).show()
            }
        }
        alertDialog
    }

    // ─── Cancel confirmation ─────────────────────────────────────────────
    private fun showDiscardDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.discard_changes_title))
            .setMessage(getString(R.string.discard_changes_message))
            .setCancelable(false)
            .setPositiveButton(getString(R.string.discard)) { dialog, _ ->
                dialog.dismiss()
                if (viewModel.isDataUpdateFlow) {
                    findNavController().popBackStack()
                } else if (isAdded) {
                    findNavController().popBackStack(R.id.volunteerHomeFragment, false)
                }
            }
            .setNegativeButton(getString(R.string.stay)) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    // ─── Preview bottom sheet ────────────────────────────────────────────
    private fun showPreview() {
        viewLifecycleOwner.lifecycleScope.launch {
            val previewItems = try {
                viewModel.getFormPreviewData()
            } catch (e: Exception) {
                Toast.makeText(requireContext(), getString(R.string.something_wend_wong_contact_testing), Toast.LENGTH_SHORT).show()
                return@launch
            }
            val sheet = PreviewBottomSheet()
            sheet.setData(previewItems)
            sheet.setCallbacks(
                onEdit   = { },
                onSubmit = { if (validateCurrentPage()) viewModel.saveForm() }
            )
            sheet.show(parentFragmentManager, "ben_preview_sheet")
        }
    }

    private fun handlePhotoReminderBeforePreview() {

        if (viewModel.isDeathSelected()) {
            showPreview()
            return
        }

        if (viewModel.hasBeneficiaryPhoto()) {
            showPreview()
            return
        }
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(getString(R.string.do_you_like_to_take_photo))
            .setPositiveButton(android.R.string.yes) { dialog, _ ->
                dialog.dismiss()
                continuePreviewAfterPhoto = true
                takeImage()
            }
            .setNegativeButton(android.R.string.no) { dialog, _ ->
                dialog.dismiss()
                showPreview()
            }
            .show()
    }

    // ─── Validation ──────────────────────────────────────────────────────
    private fun validateCurrentPage(): Boolean {
        val result = (binding.form.rvInputForm.adapter as? FormInputAdapter)
            ?.validateInput(resources, binding.form.rvInputForm) ?: -1
        return result == -1
    }

    // ─── Hard-coded adapter refresh for specific formIds ─────────────────
    private fun hardCodedListUpdate(formId: Int) {
        binding.form.rvInputForm.adapter?.apply {
            when (formId) {
                1008 -> notifyDataSetChanged()
                1012 -> { if (viewModel.getAgeAtMarriageLength() >= 2) notifyDataSetChanged() }
                9    -> notifyDataSetChanged()
                115  -> notifyDataSetChanged()
                12   -> notifyDataSetChanged()
                1052 -> notifyDataSetChanged()
                1040 -> notifyDataSetChanged() // village → Pincode / Residential Area reset (may switch locked/editable)
            }
        }
    }

    // ─── Camera ──────────────────────────────────────────────────────────
    private fun takeImage() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.withStarted {
                latestTmpUri = getTmpFileUri()
                takePicture.launch(latestTmpUri)
            }
        }
    }

    private fun validateFaceAndAcceptPhoto(uri: Uri) {
        val image = runCatching { InputImage.fromFilePath(requireContext(), uri) }
            .getOrElse {
                Timber.e(it, "Unable to read captured beneficiary photo")
                Toast.makeText(requireContext(), getString(R.string.unable_to_validate_photo), Toast.LENGTH_SHORT).show()
                continuePreviewAfterPhoto = false
                return
            }

        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build()
        )

        detector.process(image)
            .addOnSuccessListener { faces ->
                if (_binding == null || !isAdded) return@addOnSuccessListener
                if (faces.isNotEmpty()) {
                    val context = requireContext()
                    viewLifecycleOwner.lifecycleScope.launch {
                        val finalUri = withContext(Dispatchers.IO) { compressPhoto(context, uri) } ?: uri
                        viewModel.setImageUriToFormElement(finalUri)
                        binding.form.rvInputForm.adapter?.notifyItemChanged(0)
                        if (continuePreviewAfterPhoto) {
                            continuePreviewAfterPhoto = false
                            showPreview()
                        }
                    }
                } else {
                    val shouldContinueAfterRetake = continuePreviewAfterPhoto
                    continuePreviewAfterPhoto = false
                    showFaceNotDetectedDialog(shouldContinueAfterRetake)
                }
            }
            .addOnFailureListener {
                if (_binding == null || !isAdded) return@addOnFailureListener
                Timber.e(it, "Beneficiary face detection failed")
                Toast.makeText(requireContext(), getString(R.string.unable_to_validate_photo), Toast.LENGTH_SHORT).show()
                continuePreviewAfterPhoto = false
            }
            .addOnCompleteListener { detector.close() }
    }

    private fun showFaceNotDetectedDialog(continueAfterRetake: Boolean) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(getString(R.string.human_face_not_detected))
            .setPositiveButton(getString(R.string.retake)) { dialog, _ ->
                dialog.dismiss()
                continuePreviewAfterPhoto = continueAfterRetake
                takeImage()
            }
            .setNegativeButton(android.R.string.cancel) { dialog, _ -> dialog.dismiss() }
            .show()
    }


    /** Shrinks a camera photo to at most 400 KB without stretching it. Returns null on failure. */
    private fun compressPhoto(context: Context, uri: Uri): Uri? {
        val file = File.createTempFile(Konstants.tempBenImagePrefix, ".jpg", context.cacheDir)
        return if (ImageUtils.compressToJpeg(context, uri, file)) {
            FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        } else {
            file.delete()
            Timber.e("Photo compression failed")
            null
        }
    }

    private fun getTmpFileUri(): Uri {
        val tmpFile = File.createTempFile(Konstants.tempBenImagePrefix, null, requireActivity().cacheDir)
            .apply { createNewFile() }
        return FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.provider", tmpFile)
    }

    // ─── View image ──────────────────────────────────────────────────────
    private fun viewImage(imageUri: Uri) {
        val viewImageBinding = LayoutViewMediaBinding.inflate(layoutInflater, binding.root, false)
        val alertDialog = MaterialAlertDialogBuilder(requireContext())
            .setView(viewImageBinding.root)
            .setCancelable(true)
            .create()
        Glide.with(this).load(imageUri).placeholder(R.drawable.ic_person).into(viewImageBinding.viewImage)
        viewImageBinding.btnClose.setOnClickListener { alertDialog.dismiss() }
        alertDialog.show()
    }

    override fun onDestroyView() {
        locationCapture.cancel()
        activity?.let { act ->
            when (act) {
                is VolunteerActivity -> act.restoreToolbarNavigation()
            }
        }
        _binding = null
        super.onDestroyView()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    private fun triggerLinkHouseholdFlow(benId: Long) {
        LinkHouseholdDialog.showOptions(
            requireContext(),
            onLinkExisting = { showExistingHouseholdSelectionDialog(benId) },
            onCreateNew = {
                lifecycleScope.launch {
                    val ben = viewModel.getBenFromId(benId) ?: return@launch
                    if (!LinkHouseholdAgeRules.canBeHeadOfFamily(LinkHouseholdAgeRules.knownDob(ben.dob))) {
                        LinkHouseholdDialog.showHofMinAgeAlert(requireContext())
                        return@launch
                    }
                    findNavController().navigate(
                        NewBenRegFragmentDirections.actionNewBenRegFragmentToNewHouseholdFragment(
                            hhId = 0L,
                            isAshaFamily = "No",
                            linkBenId = benId
                        )
                    )
                }
            },
        )
    }

    private fun showExistingHouseholdSelectionDialog(benId: Long) {
        viewLifecycleOwner.lifecycleScope.launch {
            val hhList = viewModel.hhList.firstOrNull()
            if (hhList.isNullOrEmpty()) {
                Toast.makeText(requireContext(), "No existing households found in this village", Toast.LENGTH_SHORT).show()
                return@launch
            }
            LinkHouseholdDialog.showHouseholdPicker(
                requireContext(),
                LinkHouseholdDialog.searchItems(hhList),
                searchHint = "Search by name or ID...",
            ) { hhId -> showRelationshipSelectionDialog(benId, hhId) }
        }
    }

    private fun showRelationshipSelectionDialog(benId: Long, hhId: Long) {
        viewLifecycleOwner.lifecycleScope.launch {
            val ben = viewModel.getBenFromId(benId) ?: return@launch
            val isFemale = ben.genderId == 2 || ben.gender?.name?.equals("FEMALE", ignoreCase = true) == true

            val (hof, hofSpouse) = LinkHouseholdAgeRules.headAndSpouse(viewModel.getHouseholdMembers(hhId))
            // Relations the beneficiary's age doesn't fit are hidden; "Other" is always offered.
            val relations = LinkHouseholdAgeRules.allowedRelations(isFemale, LinkHouseholdAgeRules.knownDob(ben.dob), hof, hofSpouse)

            LinkHouseholdDialog.showRelationshipPicker(requireContext(), relations) { selected ->
                viewModel.linkBenToHousehold(hhId, selected.relationPos, selected.label)
                Toast.makeText(requireContext(), "Linked to household successfully", Toast.LENGTH_SHORT).show()
                org.piramalswasthya.stoptb.work.WorkerUtils.triggerAmritPushWorker(requireContext(), "DIRECT_SAVE")
                findNavController().navigateUp()
            }
        }
    }
}
