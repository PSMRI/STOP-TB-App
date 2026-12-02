package org.piramalswasthya.stoptb.ui.home_activity.new_household_registration

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.FormInputAdapter
import org.piramalswasthya.stoptb.contracts.SpeechToTextContract
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.databinding.AlertConsentBinding
import org.piramalswasthya.stoptb.databinding.FragmentNewHouseholdBinding
import org.piramalswasthya.stoptb.helpers.GpsDiagnostics
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.LocationState
import org.piramalswasthya.stoptb.model.Permission
import org.piramalswasthya.stoptb.ui.home_activity.new_household_registration.NewHouseholdViewModel.State
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.utils.scrollToFormValidationError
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

    // Acquired directly from the OS
    private lateinit var locationManager: LocationManager
    private var gpsWatchdogJob: Job? = null
    private var activeLocationListener: LocationListener? = null
    // Fast path — only used when Google Play Services is available (GpsDiagnostics.isPlayServicesAvailable()).
    // Lazily created so it's never touched at all on non-GMS devices.
    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var activeCancellationTokenSource: CancellationTokenSource? = null


    private var fetchTimeoutJob: Job? = null

    // True once the user opts to update the saved location while editing an existing household
    private var updateLocationRequested = false

    private var originalLocationState: LocationState? = null

    private val sttContract = registerForActivityResult(SpeechToTextContract()) { value ->
        viewModel.updateValueByIdAndReturnListIndex(micClickedElementId, value)
            .takeIf { it >= 0 }
            ?.let { binding.form.rvInputForm.adapter?.notifyItemChanged(it) }
    }

    private val requestLocationPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
                    || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                checkSettingsAndFetch()
            } else {
                viewModel.onLocationFailed(LocationState.Failed.PermissionDenied)
                val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
                if (!showRationale) {
                    showOpenSettingsDialog()
                }
            }
        }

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

        locationManager = requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager

        setupFormAdapter()
        setupButtons()
        observeViewModel()

        // Auto-capture on first open (prompts for permission if missing)
        if (viewModel.readRecord.value == false) {
            autoCaptureLocation()
        }
    }

    // ─── Setup ───────────────────────────────────────────────────────────────

    private fun updateSubmitButtonState() {
        val isEditOrNew = viewModel.readRecord.value == false
        val doorLocked = viewModel.isDoorLocked.value
        binding.btnSubmit.isEnabled = isEditOrNew && (
                doorLocked || (viewModel.isTotalMembersValid() && viewModel.isLocationValid())
                )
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
            updateSubmitButtonState()
        }

        // Refresh location
        binding.btnRefreshLocation.setOnClickListener {
            refreshLocation()
        }




        // Edit FAB
        binding.fabEdit.setOnClickListener {
            editMode = true
            viewModel.enableEditMode()
            viewModel.setRecordExists(false)
        }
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
        try {
            binding.tvLocationStatus.setTextColor(android.graphics.Color.parseColor(colorHex))
        } catch (_: Exception) {}
    }





    private fun autoCaptureLocation() {
        if (hasLocationPermission()) {
            checkSettingsAndFetch()
        } else {
            requestLocationPermission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun refreshLocation() {
        when {
            !hasLocationPermission() -> {
                requestLocationPermission.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
            else -> checkSettingsAndFetch()
        }
    }

    private fun checkSettingsAndFetch() {
        viewModel.setFetching()
        GpsDiagnostics.logPreflight(requireContext(), "NewHouseholdFragment")

        if (!GpsDiagnostics.isGpsHardwareAvailable(requireContext())) {
            Timber.tag(GpsDiagnostics.TAG).w("No GPS hardware on this device — failing fast")
            viewModel.onLocationFailed(LocationState.Failed.NoGpsProvider, getString(R.string.loc_detail_no_gps_hardware))
            return
        }
        if (!hasFineLocationPermission()) {
            Timber.tag(GpsDiagnostics.TAG).w("Only approximate location permission granted — precise location required for offline GPS")
            viewModel.onLocationFailed(LocationState.Failed.PermissionDenied, getString(R.string.loc_detail_precise_permission_required))
            showOpenSettingsDialog()
            return
        }
        if (!GpsDiagnostics.isGpsProviderEnabled(requireContext())) {

            Timber.tag(GpsDiagnostics.TAG).w("GPS provider disabled — sending user to system Location Settings")
            viewModel.onLocationFailed(LocationState.Failed.GpsDisabled, getString(R.string.loc_detail_gps_provider_off))
            showEnableLocationDialog()
            return
        }

        fetchLocationNow()
    }

    private fun showEnableLocationDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.loc_section_title))
            .setMessage(getString(R.string.loc_msg_enable_location_settings))
            .setPositiveButton(getString(R.string.loc_dialog_open_settings)) { _, _ ->
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            .setNegativeButton(getString(R.string.dialog_no), null)
            .show()
    }
    private fun startGpsWatchdog() {
        gpsWatchdogJob?.cancel()
        gpsWatchdogJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(GpsDiagnostics.MASTER_TIMEOUT_MS)
            // Defensive: only act if we're still Fetching. A terminal state (Captured/Failed)
            // should always cancel this job itself, but this guard means a missed cancellation
            // elsewhere can never clobber an already-resolved result — it's a last resort, not
            // an unconditional override.
            if (viewModel.locationState.value !is LocationState.Fetching) return@launch
            Timber.tag(GpsDiagnostics.TAG).e(
                "GPS watchdog fired — no terminal state after ${GpsDiagnostics.MASTER_TIMEOUT_MS}ms. " +
                        "Forcing UI out of Fetching (likely an OEM battery/background-process throttle, " +
                        "or a hung Play Services task on the fused fast path)."
            )
            viewModel.onLocationFailed(LocationState.Failed.Timeout, getString(R.string.loc_detail_watchdog_timeout))
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationNow() {
        if (!hasLocationPermission()) {
            gpsWatchdogJob?.cancel()
            viewModel.onLocationFailed(LocationState.Failed.PermissionDenied)
            return
        }
        viewModel.setFetching()
        startGpsWatchdog()

        val fetchStartElapsed = SystemClock.elapsedRealtime()
        if (GpsDiagnostics.isPlayServicesAvailable(requireContext())) {
            Timber.tag(GpsDiagnostics.TAG).i("Play Services available — using FusedLocationProviderClient fast path")
            fetchLocationViaFusedProvider(fetchStartElapsed)
        } else {
            Timber.tag(GpsDiagnostics.TAG).i("Play Services unavailable — using android.location.LocationManager")
            fetchLocationViaLocationManager(fetchStartElapsed)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationViaFusedProvider(fetchStartElapsed: Long) {
        val client = fusedLocationClient
            ?: LocationServices.getFusedLocationProviderClient(requireActivity()).also { fusedLocationClient = it }
        val cts = CancellationTokenSource()
        activeCancellationTokenSource = cts

        val fetchCancelJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(GpsDiagnostics.FETCH_TIMEOUT_MS)
            Timber.tag(GpsDiagnostics.TAG).w(
                "Fused fetch exceeded ${GpsDiagnostics.FETCH_TIMEOUT_MS}ms with no fix — cancelling."
            )
            stopListeningForLocation()
            resolveWithCachedLocation(fetchStartElapsed)
        }
        fetchTimeoutJob = fetchCancelJob

        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { location ->
                    fetchCancelJob.cancel()
                    gpsWatchdogJob?.cancel()
                    stopListeningForLocation()
                    if (location != null) {
                        val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                        val detail = GpsDiagnostics.locationUiSummary(location, elapsed, fromCache = false)
                        Timber.tag(GpsDiagnostics.TAG).i("Fused fresh fix in ${elapsed}ms: ${GpsDiagnostics.locationLogLine(location, elapsed)}")
                        viewModel.onLocationResult(location.latitude, location.longitude, detail)
                    } else {
                        Timber.tag(GpsDiagnostics.TAG).w("Fused getCurrentLocation returned null — trying lastLocation")
                        try {
                            client.lastLocation
                                .addOnSuccessListener { last ->
                                    val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                                    if (last != null) {
                                        val detail = GpsDiagnostics.locationUiSummary(last, elapsed, fromCache = true)
                                        Timber.tag(GpsDiagnostics.TAG).i("Fused lastLocation: ${GpsDiagnostics.locationLogLine(last, elapsed)}")
                                        viewModel.onLocationResult(last.latitude, last.longitude, detail)
                                    } else {
                                        viewModel.onLocationFailed(LocationState.Failed.NoSignal, getString(R.string.loc_detail_no_fix_no_cache))
                                        if (isAdded) Toast.makeText(context, getString(R.string.loc_msg_no_signal), Toast.LENGTH_LONG).show()
                                    }
                                }
                                .addOnFailureListener { e ->
                                    Timber.tag(GpsDiagnostics.TAG).e(e, "Fused lastLocation failed: ${GpsDiagnostics.describeFailure(e)}")
                                    viewModel.onLocationFailed(LocationState.Failed.NoSignal, GpsDiagnostics.describeFailure(e))
                                }
                        } catch (e: SecurityException) {
                            Timber.tag(GpsDiagnostics.TAG).e(e, "lastLocation SecurityException: ${GpsDiagnostics.describeFailure(e)}")
                            viewModel.onLocationFailed(LocationState.Failed.PermissionDenied)
                        }
                    }
                }
                .addOnFailureListener { e ->
                    fetchCancelJob.cancel()
                    gpsWatchdogJob?.cancel()
                    stopListeningForLocation()
                    val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                    Timber.tag(GpsDiagnostics.TAG).e(e, "Fused fetch failed after ${elapsed}ms: ${GpsDiagnostics.describeFailure(e)}")
                    if (elapsed >= GpsDiagnostics.FETCH_TIMEOUT_MS) {
                        viewModel.onLocationFailed(LocationState.Failed.Timeout, getString(R.string.loc_detail_timeout))
                    } else {
                        viewModel.onLocationFailed(LocationState.Failed.NoSignal, GpsDiagnostics.describeFailure(e))
                    }
                    if (isAdded) Toast.makeText(context, getString(R.string.loc_timeout_msg), Toast.LENGTH_LONG).show()
                }
        } catch (e: SecurityException) {
            // Same race as above, but on the initial getCurrentLocation() call itself.
            fetchCancelJob.cancel()
            gpsWatchdogJob?.cancel()
            stopListeningForLocation()
            Timber.tag(GpsDiagnostics.TAG).e(e, "getCurrentLocation SecurityException: ${GpsDiagnostics.describeFailure(e)}")
            viewModel.onLocationFailed(LocationState.Failed.PermissionDenied)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationViaLocationManager(fetchStartElapsed: Long) {
        val fetchCancelJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(GpsDiagnostics.FETCH_TIMEOUT_MS)
            Timber.tag(GpsDiagnostics.TAG).w(
                "GPS fetch exceeded ${GpsDiagnostics.FETCH_TIMEOUT_MS}ms with no fix — removing listener. " +
                        "Offline cold fixes can legitimately take this long without A-GPS assistance data."
            )
            stopListeningForLocation()
            resolveWithCachedLocation(fetchStartElapsed)
        }
        fetchTimeoutJob = fetchCancelJob

        val listener = object : LocationListener {
            override fun onLocationChanged(location: android.location.Location) {
                fetchCancelJob.cancel()
                gpsWatchdogJob?.cancel()
                stopListeningForLocation()
                val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                val detail = GpsDiagnostics.locationUiSummary(location, elapsed, fromCache = false)
                Timber.tag(GpsDiagnostics.TAG).i("Fresh fix in ${elapsed}ms: ${GpsDiagnostics.locationLogLine(location, elapsed)}")
                viewModel.onLocationResult(location.latitude, location.longitude, detail)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {
                Timber.tag(GpsDiagnostics.TAG).w("GPS provider was disabled while waiting for a fix")
            }
        }
        activeLocationListener = listener

        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                listener,
                Looper.getMainLooper()
            )
        } catch (e: Exception) {
            fetchCancelJob.cancel()
            gpsWatchdogJob?.cancel()
            stopListeningForLocation()
            Timber.tag(GpsDiagnostics.TAG).e(e, "requestLocationUpdates failed: ${GpsDiagnostics.describeFailure(e)}")
            viewModel.onLocationFailed(LocationState.Failed.NoSignal, GpsDiagnostics.describeFailure(e))
        }
    }

    private fun stopListeningForLocation() {
        activeLocationListener?.let { runCatching { locationManager.removeUpdates(it) } }
        activeLocationListener = null
        activeCancellationTokenSource?.let { runCatching { it.cancel() } }
        activeCancellationTokenSource = null
    }

    /** No fresh fix within the fetch timeout — try a cached last-known location (GPS, then network) before giving up. */
    private fun resolveWithCachedLocation(fetchStartElapsed: Long) {
        // Camp site selected meanwhile — location is not needed, ignore late timeout.
        if (viewModel.isCampSite.value) return
        // This is a terminal outcome (Captured or Failed either way) — the 75s master watchdog
        // must not be allowed to fire later and clobber whatever we're about to set.
        gpsWatchdogJob?.cancel()
        val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
        // Permission can be revoked while the fetch was running.
        val ctx = context ?: run {
            viewModel.onLocationFailed(LocationState.Failed.NoSignal)
            return
        }
        val canReadLocation = ActivityCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ActivityCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!canReadLocation) {
            viewModel.onLocationFailed(LocationState.Failed.PermissionDenied)
            return
        }
        val cached = runCatching { locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            ?: runCatching { locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()

        if (cached != null) {
            val detail = GpsDiagnostics.locationUiSummary(cached, elapsed, fromCache = true)
            Timber.tag(GpsDiagnostics.TAG).i("Using cached location: ${GpsDiagnostics.locationLogLine(cached, elapsed)}")
            viewModel.onLocationResult(cached.latitude, cached.longitude, detail)
        } else {
            Timber.tag(GpsDiagnostics.TAG).w("No fresh fix and no cached location available after ${elapsed}ms")
            if (elapsed >= GpsDiagnostics.FETCH_TIMEOUT_MS) {
                viewModel.onLocationFailed(LocationState.Failed.Timeout, getString(R.string.loc_detail_timeout))
            } else {
                viewModel.onLocationFailed(LocationState.Failed.NoSignal, getString(R.string.loc_detail_no_fix_no_cache))
            }
            if (isAdded) {
                Toast.makeText(context, getString(R.string.loc_msg_no_signal), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun hasLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
                ActivityCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

    private fun hasFineLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(
            requireContext(), Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

    private fun showOpenSettingsDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.loc_section_title))
            .setMessage(getString(R.string.loc_msg_enable_gps))
            .setPositiveButton(getString(R.string.loc_dialog_open_settings)) { _, _ ->
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", requireContext().packageName, null)
                    }
                )
            }
            .setNegativeButton(getString(R.string.dialog_no), null)
            .show()
    }


    private fun submitForm() {
        activity?.currentFocus?.clearFocus()
        val adapter = binding.form.rvInputForm.adapter as? FormInputAdapter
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
                if (!viewModel.isTotalMembersValid()) return
                if (!validateCurrentPage()) return
                if (!validateLocationSection()) return
            }
            DoorLockSubmit.Result.COMPLETE -> {
                if (!viewModel.isTotalMembersValid()) return
                if (!validateCurrentPage()) return
                if (!validateLocationSection()) return
                if (!viewModel.getIsConsentAgreed()) {
                    consentAlert.show()
                    return
                }
                viewModel.saveForm(asDoorLock = false)
            }
        }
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
            alertDialog.dismiss()
        }
        alertBinding.btnPositive.setOnClickListener {
            if (alertBinding.checkBox.isChecked) {
                viewModel.setConsentAgreed()
                alertDialog.dismiss()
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

    private fun validateCurrentPage(): Boolean {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
        val result = (binding.form.rvInputForm.adapter as? FormInputAdapter)
            ?.validateInput(resources, binding.form.rvInputForm)
        Timber.d("Validation : $result")
        return result == -1
    }

    private fun validateLocationSection(): Boolean {
        if (viewModel.isLocationValid()) return true
        Toast.makeText(context, getString(R.string.loc_err_location_required), Toast.LENGTH_LONG).show()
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
            org.piramalswasthya.stoptb.work.WorkerUtils.triggerAmritPushWorker(requireContext(), "DIRECT_SAVE")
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
        binding.btnRefreshLocation.isEnabled =
            isLocationEditable() && viewModel.locationState.value !is LocationState.Fetching
    }

    private fun onCampSiteToggled(index: Int) {
        Timber.d("CampSite toggled: index=$index")   // check this in logcat
        viewModel.onCampSiteChanged(index == 0)      // 0 = Yes, 1 = No
        if (viewModel.isCampSite.value) {
            cancelLocationFetch()
        } else {
            val s = viewModel.locationState.value
            if (s !is LocationState.Captured && s !is LocationState.Fetching) autoCaptureLocation()
        }
    }

    private fun onUpdateLocationToggled(index: Int) {
        if (index == 0) {   // Yes
            if (originalLocationState == null) originalLocationState = viewModel.locationState.value
            updateLocationRequested = true
            updateLocationControls()
            if (!viewModel.isCampSite.value) autoCaptureLocation()
        } else {            // No → drop any new capture, keep the saved location
            updateLocationRequested = false
            cancelLocationFetch()
            originalLocationState?.let { viewModel.restoreLocationState(it) }
            originalLocationState = null
            updateLocationControls()
            updateSubmitButtonState()
        }
    }

    private fun cancelLocationFetch() {
        gpsWatchdogJob?.cancel()
        fetchTimeoutJob?.cancel()
        stopListeningForLocation()
    }


    override fun onDestroyView() {
        gpsWatchdogJob?.cancel()
        fetchTimeoutJob?.cancel()
        stopListeningForLocation()
        super.onDestroyView()
        _binding = null
    }
}