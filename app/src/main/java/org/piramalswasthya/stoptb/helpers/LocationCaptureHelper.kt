package org.piramalswasthya.stoptb.helpers

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.model.LocationState
import timber.log.Timber

/**
 * GPS capture shared by the New Household and New Beneficiary forms: permission prompt, settings
 * checks, a fresh fix (fused provider with Play Services, LocationManager without), the cached
 * fallback after [GpsDiagnostics.FETCH_TIMEOUT_MS], and the [GpsDiagnostics.MASTER_TIMEOUT_MS]
 * watchdog.
 *
 * Create it as a field of the fragment (it registers the permission launcher). Results go to the
 * fragment's view model through the callbacks. The options keep each form's own behaviour:
 * - [beforeFetch]: runs before each capture (New Beneficiary clears the "GPS unavailable" state).
 * - [skipCachedFallback]: when true at timeout, the cached fallback is skipped (New Household: camp site).
 * - [recheckPermissionBeforeCache]: re-check permission before reading the cached location (New Household).
 * - [trackLocationManagerTimeout]: let [cancel] stop the LocationManager path's timeout (New Household).
 */
class LocationCaptureHelper(
    private val fragment: Fragment,
    private val screenName: String,
    private val isFetching: () -> Boolean,
    private val setFetching: () -> Unit,
    private val onResult: (lat: Double, lon: Double, detail: String?) -> Unit,
    private val onFailed: (reason: LocationState.Failed, detail: String?) -> Unit,
    private val beforeFetch: () -> Unit = {},
    private val skipCachedFallback: () -> Boolean = { false },
    private val recheckPermissionBeforeCache: Boolean = false,
    private val trackLocationManagerTimeout: Boolean = false,
) {

    private var locationManager: LocationManager? = null
    private var gpsWatchdogJob: Job? = null
    private var fetchTimeoutJob: Job? = null
    private var activeLocationListener: LocationListener? = null
    // Fast path — only used when Google Play Services is available (GpsDiagnostics.isPlayServicesAvailable()).
    // Lazily created so it's never touched at all on non-GMS devices.
    private var fusedLocationClient: FusedLocationProviderClient? = null
    private var activeCancellationTokenSource: CancellationTokenSource? = null

    // Bumped by cancel() and by every new fetch. A callback whose fetch is no longer the current one
    // (e.g. a lastLocation request cancel() cannot stop) is dropped instead of overwriting a newer capture.
    private var fetchGeneration = 0

    private val requestLocationPermission =
        fragment.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
                    || grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                checkSettingsAndFetch()
            } else {
                onFailed(LocationState.Failed.PermissionDenied, null)
                val showRationale = fragment.shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)
                if (!showRationale) showOpenSettingsDialog()
            }
        }

    /** Asks for location permission if missing, otherwise checks the settings and fetches a fix. */
    fun capture() {
        if (!hasLocationPermission()) {
            requestLocationPermission.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        } else {
            checkSettingsAndFetch()
        }
    }

    /** Stops a running fetch: watchdog, timeout and location listeners. */
    fun cancel() {
        fetchGeneration++
        gpsWatchdogJob?.cancel()
        fetchTimeoutJob?.cancel()
        stopListeningForLocation()
    }

    private fun locationManager(): LocationManager = locationManager
        ?: (fragment.requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager)
            .also { locationManager = it }

    private fun getString(resId: Int) = fragment.getString(resId)

    private fun checkSettingsAndFetch() {
        beforeFetch()
        setFetching()
        val context = fragment.requireContext()
        GpsDiagnostics.logPreflight(context, screenName)

        if (!GpsDiagnostics.isGpsHardwareAvailable(context)) {
            Timber.tag(GpsDiagnostics.TAG).w("No GPS hardware on this device — failing fast")
            onFailed(LocationState.Failed.NoGpsProvider, getString(R.string.loc_detail_no_gps_hardware))
            return
        }
        if (!hasFineLocationPermission()) {
            Timber.tag(GpsDiagnostics.TAG).w("Only approximate location permission granted — precise location required for offline GPS")
            onFailed(LocationState.Failed.PermissionDenied, getString(R.string.loc_detail_precise_permission_required))
            showOpenSettingsDialog()
            return
        }
        if (!GpsDiagnostics.isGpsProviderEnabled(context)) {
            Timber.tag(GpsDiagnostics.TAG).w("GPS provider disabled — sending user to system Location Settings")
            onFailed(LocationState.Failed.GpsDisabled, getString(R.string.loc_detail_gps_provider_off))
            showEnableLocationDialog()
            return
        }

        fetchLocationNow()
    }

    private fun showEnableLocationDialog() {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(getString(R.string.loc_section_title))
            .setMessage(getString(R.string.loc_msg_enable_location_settings))
            .setPositiveButton(getString(R.string.loc_dialog_open_settings)) { _, _ ->
                fragment.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            .setNegativeButton(getString(R.string.dialog_no), null)
            .show()
    }

    private fun showOpenSettingsDialog() {
        MaterialAlertDialogBuilder(fragment.requireContext())
            .setTitle(getString(R.string.loc_section_title))
            .setMessage(getString(R.string.loc_msg_enable_gps))
            .setPositiveButton(getString(R.string.loc_dialog_open_settings)) { _, _ ->
                fragment.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", fragment.requireContext().packageName, null)
                    }
                )
            }
            .setNegativeButton(getString(R.string.dialog_no), null)
            .show()
    }

    private fun startGpsWatchdog() {
        gpsWatchdogJob?.cancel()
        gpsWatchdogJob = fragment.viewLifecycleOwner.lifecycleScope.launch {
            delay(GpsDiagnostics.MASTER_TIMEOUT_MS)
            // Defensive: only act if we're still Fetching. A terminal state (Captured/Failed)
            // should always cancel this job itself, but this guard means a missed cancellation
            // elsewhere can never clobber an already-resolved result — it's a last resort, not
            // an unconditional override.
            if (!isFetching()) return@launch
            Timber.tag(GpsDiagnostics.TAG).e(
                "GPS watchdog fired — no terminal state after ${GpsDiagnostics.MASTER_TIMEOUT_MS}ms. " +
                        "Forcing UI out of Fetching (likely an OEM battery/background-process throttle, " +
                        "or a hung Play Services task on the fused fast path)."
            )
            onFailed(LocationState.Failed.Timeout, getString(R.string.loc_detail_watchdog_timeout))
        }
    }

    private fun fetchLocationNow() {
        if (!hasLocationPermission()) {
            gpsWatchdogJob?.cancel()
            onFailed(LocationState.Failed.PermissionDenied, null)
            return
        }
        val generation = ++fetchGeneration
        setFetching()
        startGpsWatchdog()

        val fetchStartElapsed = SystemClock.elapsedRealtime()
        if (GpsDiagnostics.isPlayServicesAvailable(fragment.requireContext())) {
            Timber.tag(GpsDiagnostics.TAG).i("Play Services available — using FusedLocationProviderClient fast path")
            fetchLocationViaFusedProvider(fetchStartElapsed, generation)
        } else {
            Timber.tag(GpsDiagnostics.TAG).i("Play Services unavailable — using android.location.LocationManager")
            fetchLocationViaLocationManager(fetchStartElapsed, generation)
        }
    }

    private fun isStale(generation: Int): Boolean {
        if (generation == fetchGeneration) return false
        Timber.tag(GpsDiagnostics.TAG).i("Dropping a location callback from a cancelled or replaced fetch")
        return true
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationViaFusedProvider(fetchStartElapsed: Long, generation: Int) {
        val client = fusedLocationClient
            ?: LocationServices.getFusedLocationProviderClient(fragment.requireActivity()).also { fusedLocationClient = it }
        val cts = CancellationTokenSource()
        activeCancellationTokenSource = cts

        val fetchCancelJob = fragment.viewLifecycleOwner.lifecycleScope.launch {
            delay(GpsDiagnostics.FETCH_TIMEOUT_MS)
            Timber.tag(GpsDiagnostics.TAG).w(
                "Fused fetch exceeded ${GpsDiagnostics.FETCH_TIMEOUT_MS}ms with no fix — cancelling."
            )
            if (isStale(generation)) return@launch
            stopListeningForLocation()
            resolveWithCachedLocation(fetchStartElapsed, generation)
        }
        fetchTimeoutJob = fetchCancelJob

        try {
            client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { location ->
                    // A stale callback must not stop the newer fetch's watchdog / token either
                    if (isStale(generation)) return@addOnSuccessListener
                    fetchCancelJob.cancel()
                    gpsWatchdogJob?.cancel()
                    stopListeningForLocation()
                    if (location != null) {
                        val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                        val detail = GpsDiagnostics.locationUiSummary(location, elapsed, fromCache = false)
                        Timber.tag(GpsDiagnostics.TAG).i("Fused fresh fix in ${elapsed}ms: ${GpsDiagnostics.locationLogLine(location, elapsed)}")
                        onResult(location.latitude, location.longitude, detail)
                    } else {
                        Timber.tag(GpsDiagnostics.TAG).w("Fused getCurrentLocation returned null — trying lastLocation")
                        try {
                            client.lastLocation
                                .addOnSuccessListener { last ->
                                    if (isStale(generation)) return@addOnSuccessListener
                                    val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                                    if (last != null) {
                                        val detail = GpsDiagnostics.locationUiSummary(last, elapsed, fromCache = true)
                                        Timber.tag(GpsDiagnostics.TAG).i("Fused lastLocation: ${GpsDiagnostics.locationLogLine(last, elapsed)}")
                                        onResult(last.latitude, last.longitude, detail)
                                    } else {
                                        onFailed(LocationState.Failed.NoSignal, getString(R.string.loc_detail_no_fix_no_cache))
                                        if (fragment.isAdded) Toast.makeText(fragment.context, getString(R.string.loc_msg_no_signal), Toast.LENGTH_LONG).show()
                                    }
                                }
                                .addOnFailureListener { e ->
                                    if (isStale(generation)) return@addOnFailureListener
                                    Timber.tag(GpsDiagnostics.TAG).e(e, "Fused lastLocation failed: ${GpsDiagnostics.describeFailure(e)}")
                                    onFailed(LocationState.Failed.NoSignal, GpsDiagnostics.describeFailure(e))
                                }
                        } catch (e: SecurityException) {
                            Timber.tag(GpsDiagnostics.TAG).e(e, "lastLocation SecurityException: ${GpsDiagnostics.describeFailure(e)}")
                            onFailed(LocationState.Failed.PermissionDenied, null)
                        }
                    }
                }
                .addOnFailureListener { e ->
                    // Also reached when cancel() cancels this fetch's token — drop it, a newer fetch may be running
                    if (isStale(generation)) return@addOnFailureListener
                    fetchCancelJob.cancel()
                    gpsWatchdogJob?.cancel()
                    stopListeningForLocation()
                    val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                    Timber.tag(GpsDiagnostics.TAG).e(e, "Fused fetch failed after ${elapsed}ms: ${GpsDiagnostics.describeFailure(e)}")
                    if (elapsed >= GpsDiagnostics.FETCH_TIMEOUT_MS) {
                        onFailed(LocationState.Failed.Timeout, getString(R.string.loc_detail_timeout))
                    } else {
                        onFailed(LocationState.Failed.NoSignal, GpsDiagnostics.describeFailure(e))
                    }
                    if (fragment.isAdded) Toast.makeText(fragment.context, getString(R.string.loc_timeout_msg), Toast.LENGTH_LONG).show()
                }
        } catch (e: SecurityException) {
            // Same race as above, but on the initial getCurrentLocation() call itself.
            fetchCancelJob.cancel()
            gpsWatchdogJob?.cancel()
            stopListeningForLocation()
            Timber.tag(GpsDiagnostics.TAG).e(e, "getCurrentLocation SecurityException: ${GpsDiagnostics.describeFailure(e)}")
            onFailed(LocationState.Failed.PermissionDenied, null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocationViaLocationManager(fetchStartElapsed: Long, generation: Int) {
        val fetchCancelJob = fragment.viewLifecycleOwner.lifecycleScope.launch {
            delay(GpsDiagnostics.FETCH_TIMEOUT_MS)
            Timber.tag(GpsDiagnostics.TAG).w(
                "GPS fetch exceeded ${GpsDiagnostics.FETCH_TIMEOUT_MS}ms with no fix — removing listener. " +
                        "Offline cold fixes can legitimately take this long without A-GPS assistance data."
            )
            // Not cancelled by cancel() when trackLocationManagerTimeout is off (New Beneficiary)
            if (isStale(generation)) return@launch
            stopListeningForLocation()
            resolveWithCachedLocation(fetchStartElapsed, generation)
        }
        if (trackLocationManagerTimeout) fetchTimeoutJob = fetchCancelJob

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                fetchCancelJob.cancel()
                gpsWatchdogJob?.cancel()
                stopListeningForLocation()
                val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
                val detail = GpsDiagnostics.locationUiSummary(location, elapsed, fromCache = false)
                Timber.tag(GpsDiagnostics.TAG).i("Fresh fix in ${elapsed}ms: ${GpsDiagnostics.locationLogLine(location, elapsed)}")
                onResult(location.latitude, location.longitude, detail)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {
                Timber.tag(GpsDiagnostics.TAG).w("GPS provider was disabled while waiting for a fix")
            }
        }
        activeLocationListener = listener

        try {
            locationManager().requestLocationUpdates(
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
            onFailed(LocationState.Failed.NoSignal, GpsDiagnostics.describeFailure(e))
        }
    }

    private fun stopListeningForLocation() {
        activeLocationListener?.let { listener -> runCatching { locationManager?.removeUpdates(listener) } }
        activeLocationListener = null
        activeCancellationTokenSource?.let { runCatching { it.cancel() } }
        activeCancellationTokenSource = null
    }

    /** No fresh fix within the fetch timeout — try a cached last-known location (GPS, then network) before giving up. */
    @SuppressLint("MissingPermission")
    private fun resolveWithCachedLocation(fetchStartElapsed: Long, generation: Int) {
        if (isStale(generation)) return
        if (skipCachedFallback()) return
        // This is a terminal outcome (Captured or Failed either way) — the 75s master watchdog
        // must not be allowed to fire later and clobber whatever we're about to set.
        gpsWatchdogJob?.cancel()
        val elapsed = SystemClock.elapsedRealtime() - fetchStartElapsed
        if (recheckPermissionBeforeCache) {
            // Permission can be revoked while the fetch was running.
            val ctx = fragment.context ?: run {
                onFailed(LocationState.Failed.NoSignal, null)
                return
            }
            val canReadLocation = ActivityCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED ||
                    ActivityCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            if (!canReadLocation) {
                onFailed(LocationState.Failed.PermissionDenied, null)
                return
            }
        }
        val manager = locationManager()
        val cached = runCatching { manager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            ?: runCatching { manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()

        if (cached != null) {
            val detail = GpsDiagnostics.locationUiSummary(cached, elapsed, fromCache = true)
            Timber.tag(GpsDiagnostics.TAG).i("Using cached location: ${GpsDiagnostics.locationLogLine(cached, elapsed)}")
            onResult(cached.latitude, cached.longitude, detail)
        } else {
            Timber.tag(GpsDiagnostics.TAG).w("No fresh fix and no cached location available after ${elapsed}ms")
            if (elapsed >= GpsDiagnostics.FETCH_TIMEOUT_MS) {
                onFailed(LocationState.Failed.Timeout, getString(R.string.loc_detail_timeout))
            } else {
                onFailed(LocationState.Failed.NoSignal, getString(R.string.loc_detail_no_fix_no_cache))
            }
            if (fragment.isAdded) Toast.makeText(fragment.context, getString(R.string.loc_msg_no_signal), Toast.LENGTH_LONG).show()
        }
    }

    private fun hasLocationPermission(): Boolean =
        hasFineLocationPermission(fragment.requireContext()) ||
                ActivityCompat.checkSelfPermission(
                    fragment.requireContext(), Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED

    // Deliberately stricter than hasLocationPermission(): COARSE-only is enough to reach this
    // screen without a system permission prompt, but not enough to guarantee an offline-capable
    // fix on either acquisition path — see the check in checkSettingsAndFetch().
    private fun hasFineLocationPermission(): Boolean = hasFineLocationPermission(fragment.requireContext())

    companion object {
        fun hasFineLocationPermission(context: Context): Boolean =
            ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED

        /**
         * The device's last known location (GPS, then network) without waiting for a fix, as the
         * TB Screening and TB Suspected forms read it. Call only with location permission granted.
         */
        @SuppressLint("MissingPermission")
        fun lastKnownLocation(context: Context): Location? {
            val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            return locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }
    }
}
