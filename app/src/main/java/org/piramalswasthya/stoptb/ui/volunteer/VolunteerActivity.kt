package org.piramalswasthya.stoptb.ui.volunteer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.core.view.GravityCompat
import androidx.core.view.MenuProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.NavigationUI
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import org.piramalswasthya.stoptb.BuildConfig
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.database.shared_preferences.SyncRetryStore
import org.piramalswasthya.stoptb.databinding.ActivityVolunteerBinding
import org.piramalswasthya.stoptb.helpers.AutoFlowBackNavigationHost
import org.piramalswasthya.stoptb.helpers.ImageUtils
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.helpers.MyContextWrapper
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.helpers.TapjackingProtectionHelper
import org.piramalswasthya.stoptb.helpers.TokenExpiryManager
import org.piramalswasthya.stoptb.model.AppRole
import timber.log.Timber
import org.piramalswasthya.stoptb.ui.abha_id_activity.AbhaIdActivity
import org.piramalswasthya.stoptb.ui.home_activity.sync.SyncBottomSheetFragment
import org.piramalswasthya.stoptb.ui.login_activity.LoginActivity
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceConfigRepo
import org.piramalswasthya.stoptb.ui.service_location_activity.ServiceLocationActivity
import org.piramalswasthya.stoptb.ui.volunteer.fragment.VolunteerViewModel
import org.piramalswasthya.stoptb.work.WorkerUtils
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch


/** Process-wide: whether the last VolunteerActivity was destroyed for a configuration change. */
@Volatile private var lastDestroyWasConfigChange = false

@AndroidEntryPoint
class VolunteerActivity : AppCompatActivity(), AutoFlowBackNavigationHost {

    private var autoFlowBackNavigationBlocked: Boolean = false
    private var refreshMenuItem: MenuItem? = null
    private var showQuickRefreshAction: Boolean = false
    private var quickRefreshActionEnabled: Boolean = true
    private var hasRoleBottomNavTabs: Boolean = false
    private var isHomeTabSelected: Boolean = true

    /** Reacts to camp-hub connection changes: refreshes the offline banner and, when camp mode
     *  is on and the hub is connected, resets sync backoff and triggers push + quick pull. */
    private val campHubPrefListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == pref.getCampHubConnectedKey()) {
                runOnUiThread {
                    if (isFinishing || isDestroyed || _binding == null) return@runOnUiThread
                    refreshCampHubOfflineBanner()
                    if (pref.isCampModeEnabled() && pref.isCampHubConnected()) {
                        syncRetryStore.resetBackoff()
                        WorkerUtils.triggerAmritPushWorker(applicationContext, "AUTO_RECONNECT")
                        WorkerUtils.triggerCampQuickPullAsync(applicationContext, pref, force = true)
                    }
                }
            }
        }

    // ── WiFi / NetworkCallback ────────────────────────────────────────────────

    private var isNetworkCallbackRegistered = false
    private var campHubReconnectJob: Job? = null

    private val connectivityManager: ConnectivityManager by lazy {
        getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    /**
     * Detects WiFi loss/availability at OS level — fires instantly when WiFi
     * disconnects even if no HTTP request has been made to the camp hub.
     *
     * onLost  → mark camp hub disconnected + show banner immediately
     * onAvailable → ping camp hub; reconnect only if it responds
     */
    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            campHubReconnectJob?.cancel()
            campHubReconnectJob = null
            // WiFi dropped — if camp mode was active, mark disconnected at once
            if (pref.isCampModeEnabled() && pref.isCampHubConnected()) {
                org.piramalswasthya.stoptb.helpers.CampConnectionDiagnostics.observe(applicationContext, pref.getCampHubUrl(), false, "WIFI_UNAVAILABLE", "WIFI_CALLBACK")
                pref.setCampHubConnected(false)
                runOnUiThread { refreshCampHubOfflineBannerIfActive() }
            }
        }

        override fun onAvailable(network: Network) {
            startCampHubReconnect()
        }
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WrapperEntryPoint {
        val pref: PreferenceDao
    }

    @Inject
    lateinit var pref: PreferenceDao

    @Inject
    lateinit var syncRetryStore: SyncRetryStore

    @Inject
    lateinit var roleManager: RoleManager

    @Inject
    lateinit var tokenExpiryManager: TokenExpiryManager

    @Inject
    lateinit var campDeviceConfigRepo: CampDeviceConfigRepo

    private var sessionExpiredDialog: androidx.appcompat.app.AlertDialog? = null

    private var _binding: ActivityVolunteerBinding? = null
    private val binding: ActivityVolunteerBinding
        get() = _binding!!

    private val viewModel: VolunteerViewModel by viewModels()

    private val syncBottomSheet: SyncBottomSheetFragment by lazy {
        SyncBottomSheetFragment()
    }

    var lastClickTime: Long = 0L
    private var campAutoPullJob: Job? = null
    private val onClickTitleBar = android.view.View.OnClickListener {
        finishAndStartServiceLocationActivity()
    }

    private val logoutAlert by lazy {
        MaterialAlertDialogBuilder(this)
            .setTitle(resources.getString(R.string.logout))
            .setMessage(resources.getString(R.string.are_you_sure_to_logout))
            .setPositiveButton(resources.getString(R.string.yes)) { dialog, _ ->
                viewModel.logout()
                ImageUtils.removeAllBenImages(this)
                WorkerUtils.cancelAllWork(this)
                dialog.dismiss()
            }
            .setNegativeButton(resources.getString(R.string.no)) { dialog, _ ->
                dialog.dismiss()
            }.create()
    }

    private val langChooseAlert by lazy {
        val currentLanguageIndex = when (pref.getCurrentLanguage()) {
            Languages.ENGLISH -> 0
            Languages.HINDI -> 1
            Languages.ASSAMESE -> 2
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(resources.getString(R.string.choose_application_language))
            .setSingleChoiceItems(
                arrayOf(
                    resources.getString(R.string.english),
                    resources.getString(R.string.hindi),
//                    resources.getString(R.string.assamese)
                ), currentLanguageIndex
            ) { di, checkedItemIndex ->
                val checkedLanguage = when (checkedItemIndex) {
                    0 -> Languages.ENGLISH
                    1 -> Languages.HINDI
//                    2 -> Languages.ASSAMESE
                    else -> throw IllegalStateException("Unknown language index $checkedItemIndex")
                }
                if (checkedItemIndex == currentLanguageIndex) {
                    di.dismiss()
                } else {
                    pref.saveSetLanguage(checkedLanguage)
                    val restart = Intent(this, VolunteerActivity::class.java)
                    finish()
                    startActivity(restart)
                }
            }.create()
    }

    private val navController by lazy {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment_volunteer) as NavHostFragment
        navHostFragment.navController
    }
    private lateinit var appBarConfiguration: AppBarConfiguration

    override fun attachBaseContext(newBase: Context) {
        val pref = EntryPointAccessors.fromApplication(
            newBase, WrapperEntryPoint::class.java
        ).pref
        super.attachBaseContext(
            MyContextWrapper.wrap(
                newBase,
                newBase.applicationContext,
                pref.getCurrentLanguage().symbol
            )
        )
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        return if (TapjackingProtectionHelper.isTouchAllowed(this, ev)) {
            super.dispatchTouchEvent(ev)
        } else {
            false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        TapjackingProtectionHelper.applyWindowSecurity(this)
        super.onCreate(savedInstanceState)
        if (pref.isReauthenticationRequired()) {
            startActivity(Intent(this, LoginActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            })
            finish()
            return
        }
        WorkerUtils.scheduleSyncHeartbeat(applicationContext)
        // Opening the app (including right after login) retries waiting records now.
        syncRetryStore.resetBackoff()
        // ...and actually starts that retry: records left unsynced by an app that was killed or
        // force-stopped otherwise waited for the next save or the 15-min heartbeat (UAT 2026-11-11).
        // Goes through the debounced gate, which checks the hub itself. Runs on every create except
        // the one right after a configuration change: a fresh start, a restore after the process
        // was killed, and a restore after only the activity was destroyed all retry.
        val recreatedForConfigChange = savedInstanceState != null && lastDestroyWasConfigChange
        lastDestroyWasConfigChange = false
        if (!recreatedForConfigChange) WorkerUtils.triggerAmritPushWorker(applicationContext)
        // Resolve assigned/active role for this cold start. Always resets to the first
        // assigned role — no persistence across app restarts, by design.
        roleManager.initializeFromLoggedInUser()
        _binding = ActivityVolunteerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        TapjackingProtectionHelper.enableTouchFiltering(this)
        setUpActionBar()
        setUpNavHeader()
        setUpMenu()
        setUpRoleBottomNav()
        askForPermissions()
        binding.tvCampHubOffline.setOnClickListener {
            openCampHubConnect()
        }
        refreshCampHubOfflineBanner()

        binding.versionName.text = getString(R.string.login_app_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)


        viewModel.navigateToLoginPage.observe(this) {
            if (it) {
                startActivity(Intent(this, LoginActivity::class.java))
                viewModel.navigateToLoginPageComplete()
                finish()
            }
        }

        observeTokenExpiry()

        // Redirect to ServiceLocationActivity if location not set (multi-village users), or if the
        // selected village's Pincode / Residential Area haven't been captured yet (incl. auto-set single-village users)
        // In camp mode the screen is also shown once a day per user to confirm the camp devices.
        val selectedVillageId = pref.getLocationRecord()?.village?.id
        val campSetupDue = pref.isCampModeEnabled() &&
                pref.getLoggedInUser()?.let { user -> !campDeviceConfigRepo.isConfirmedToday(user.userId) } == true
        if (selectedVillageId == null || pref.getVillageDefaults(selectedVillageId)?.isComplete != true || campSetupDue) {
            val intent = Intent(this, ServiceLocationActivity::class.java)
            intent.putExtra("fromVolunteer", true)
            startActivity(intent)
            finish()
            return
        }

        // Auto-trigger sync on first launch (when full pull hasn't completed yet)
        if (!pref.isFullPullComplete) {
            WorkerUtils.triggerAmritPullWorkerAsync(this)
        }
        WorkerUtils.triggerCampQuickPullAsync(this, pref)
    }

    private fun observeTokenExpiry() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                tokenExpiryManager.loginRequired.collect { required ->
                    if (!required || sessionExpiredDialog?.isShowing == true) return@collect
                    sessionExpiredDialog = MaterialAlertDialogBuilder(this@VolunteerActivity)
                        .setTitle(R.string.session_expired_title)
                        .setMessage(R.string.session_expired_message)
                        .setCancelable(false)
                        .setPositiveButton(R.string.ok) { dialog, _ ->
                            dialog.dismiss()
                            tokenExpiryManager.logoutExpiredSession()
                            startActivity(Intent(this@VolunteerActivity, LoginActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            })
                            finish()
                        }
                        .create()
                    sessionExpiredDialog?.show()
                }
            }
        }
    }

    /**
     * Wires the role-switcher bottom nav: one tab per role actually assigned to this user
     * (Registrar/Nurse/Counseling only — VOLUNTEER intentionally has no tab, see below),
     * tapping a tab updates [RoleManager.activeRole], which every migrated screen already
     * reads via [RoleManager.privilegesForActiveRole].
     *
     * Only shown on the Home page of volunteerHomeFragment — role switching only affects
     * Home-page content, and most other screens read [RoleManager.privilegesForActiveRole]
     * once at build time rather than reactively, so leaving the bar visible elsewhere would
     * let a role switch silently go stale on whatever screen the user is looking at.
     */
    private fun setUpRoleBottomNav() {
        val roleToItemId = mapOf(
            AppRole.REGISTRAR to R.id.roleTabRegistrar,
            AppRole.NURSE to R.id.roleTabNurse,
            AppRole.COUNSELING to R.id.roleTabCounseling,
            AppRole.LAB_TECHNICIAN to R.id.roleTabLabTechnician
        )
        val itemIdToRole = roleToItemId.entries.associate { (role, id) -> id to role }
        val visibleRoles = roleManager.assignedRoles.filter { it in roleToItemId }
        hasRoleBottomNavTabs = visibleRoles.isNotEmpty()
        Timber.d("RoleManager: bottomNav visibleTabs=$visibleRoles, activeRole=${roleManager.activeRole.value}")

        binding.bottomNavRole.menu.let { menu ->
            roleToItemId.forEach { (role, id) ->
                menu.findItem(id)?.isVisible = role in visibleRoles
            }
        }
        if (!hasRoleBottomNavTabs) {
            binding.bottomNavRole.visibility = View.GONE
            return
        }

        val initialRole = if (roleManager.activeRole.value in visibleRoles) {
            roleManager.activeRole.value
        } else {
            visibleRoles.firstOrNull() ?: AppRole.VOLUNTEER
        }
        roleToItemId[initialRole]?.let { itemId ->
            binding.bottomNavRole.selectedItemId = itemId
        }

        binding.bottomNavRole.setOnItemSelectedListener { item ->
            itemIdToRole[item.itemId]?.let { roleManager.setActiveRole(it) }
            true
        }

        // Observes the role rather than the click so a Counselling start tab (selected before the
        // listener is attached) is checked too.
        lifecycleScope.launch {
            roleManager.activeRole.collect { role ->
                if (role == AppRole.COUNSELING) viewModel.checkFormVersions()
            }
        }

        // The Home and Dashboard pages share one destination, so page selection is checked too.
        // addOnDestinationChangedListener fires immediately for the initial destination.
        navController.addOnDestinationChangedListener { _, destination, _ ->
            updateRoleBottomNavVisibility(destination.id)
            // Back on Home from any in-app module: re-check form versions, so a single-role
            // Counselling user (who never switches tabs) still picks up a server-side upgrade.
            if (destination.id == R.id.volunteerHomeFragment && roleManager.activeRole.value == AppRole.COUNSELING) {
                viewModel.checkFormVersions()
            }
        }
    }

    fun setHomeTabSelected(selected: Boolean) {
        isHomeTabSelected = selected
        updateRoleBottomNavVisibility()
    }

    private fun updateRoleBottomNavVisibility(destinationId: Int? = navController.currentDestination?.id) {
        binding.bottomNavRole.visibility =
            if (hasRoleBottomNavTabs && destinationId == R.id.volunteerHomeFragment && isHomeTabSelected) {
                View.VISIBLE
            } else {
                View.GONE
            }
    }

    private fun askForPermissions() {
        val permissions = arrayOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.INTERNET,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )

        ActivityCompat.requestPermissions(
            this,
            permissions,
            1010
        )
    }

    private fun setUpMenu() {
        addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.home_toolbar, menu)
                menu.findItem(R.id.toolbar_menu_home)?.isVisible = false
                menu.findItem(R.id.toolbar_menu_language)?.isVisible = true
                refreshMenuItem = menu.findItem(R.id.toolbar_menu_refresh)
                refreshMenuItem?.isVisible = showQuickRefreshAction
                refreshMenuItem?.isEnabled = quickRefreshActionEnabled
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                when (menuItem.itemId) {
                    R.id.toolbar_menu_language -> {
                        langChooseAlert.show()
                        return true
                    }
                    R.id.toolbar_menu_refresh -> {
                        findVolunteerHomeFragment()?.requestQuickRefresh()
                        return true
                    }
                    R.id.sync_status -> {
                        if (!syncBottomSheet.isVisible)
                            syncBottomSheet.show(
                                supportFragmentManager,
                                resources.getString(R.string.sync)
                            )
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun setUpNavHeader() {
        val headerView = binding.navView.getHeaderView(0)
        viewModel.currentUser?.let {
            headerView.findViewById<TextView>(R.id.tv_nav_name).text =
                resources.getString(R.string.nav_item_1_text, it.name)
            headerView.findViewById<TextView>(R.id.tv_nav_team).apply {
                text = resources.getString(R.string.nav_item_team_text, it.teamName.orEmpty())
                visibility = if (it.teamName.isNullOrBlank()) View.GONE else View.VISIBLE
            }
            headerView.findViewById<TextView>(R.id.tv_nav_role).text =
                resources.getString(R.string.nav_item_2_text, it.userName)

            val englishId = String.format(Locale.ENGLISH, "%s", it.userId)
            val formatted = HtmlCompat.fromHtml(
                getString(R.string.nav_item_3_text, englishId),
                HtmlCompat.FROM_HTML_MODE_LEGACY
            )
            headerView.findViewById<TextView>(R.id.tv_nav_id).text = formatted
        }
    }

    private fun setUpActionBar() {
        setSupportActionBar(binding.toolbar)
        binding.navView.setupWithNavController(navController)

        appBarConfiguration = AppBarConfiguration.Builder(
            setOf(R.id.volunteerHomeFragment)
        ).setOpenableLayout(binding.drawerLayout).build()

        NavigationUI.setupWithNavController(binding.toolbar, navController, appBarConfiguration)
        NavigationUI.setupActionBarWithNavController(this, navController, appBarConfiguration)


        // Fix toolbar title appearing beside back button
        navController.addOnDestinationChangedListener { _, _, _ ->
            binding.toolbar.title = ""
            supportActionBar?.setDisplayShowTitleEnabled(false)
        }

        // ── Logout ──────────────────────────────────────────────────────
        binding.navView.menu.findItem(R.id.menu_logout)?.setOnMenuItemClickListener {
            logoutAlert.show()
            true
        }

        // ── Sync Records ─────────────────────────────────────────────────
        binding.navView.menu.findItem(R.id.sync_pending_records)?.setOnMenuItemClickListener {
            if (SystemClock.elapsedRealtime() - lastClickTime < 900000L) {
                Toast.makeText(this, "Please wait Syncing in Progress", Toast.LENGTH_SHORT).show()
                return@setOnMenuItemClickListener true
            }
            lastClickTime = SystemClock.elapsedRealtime()
            WorkerUtils.triggerAmritPushWorker(this, "MANUAL_REFRESH")
            if (!pref.isFullPullComplete)
                WorkerUtils.triggerAmritPullWorkerAsync(this, triggerSource = "MANUAL_REFRESH")
            binding.drawerLayout.close()
            true
        }

        binding.navView.menu.findItem(R.id.menu_connect_camp_hub)?.setOnMenuItemClickListener {
            binding.drawerLayout.close()
            openCampHubConnect()
            true
        }

        binding.navView.menu.findItem(R.id.syncDashboardFragment)?.setOnMenuItemClickListener {
            navController.navigate(R.id.syncDashboardFragment)
            binding.drawerLayout.close()
            true
        }

        // ── Create ABHA ID ───────────────────────────────────────────────
        refreshCampHubDrawerItem()

        binding.navView.menu.findItem(R.id.abha_id_activity)?.setOnMenuItemClickListener {
            startActivity(Intent(this, AbhaIdActivity::class.java))
            binding.drawerLayout.close()
            true
        }

        // ── Support ──────────────────────────────────────────────────────
        binding.navView.menu.findItem(R.id.menu_support)?.setOnMenuItemClickListener {
            val url = "https://forms.cloud.microsoft/r/dBUUKz8jwx"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            binding.drawerLayout.close()
            true
        }

        // ── Request to Delete Account ────────────────────────────────────
        binding.navView.menu.findItem(R.id.menu_delete_account)?.setOnMenuItemClickListener {
//            val url = "https://forms.office.com/Pages/ResponsePage.aspx?id=jQ49md0HKEGgbxRJvtPnRISY9UjAA01KtsFKYKhp1nNURUpKQzNJUkE1OUc0SllXQ0IzRFVJNlM2SC4u"
            val url = "https://forms.cloud.microsoft/r/iVtay7Kf6V"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            binding.drawerLayout.close()
            true
        }
    }

    fun updateActionBar(icon: Int, title: String) {
        binding.ivToolbar.setImageResource(icon)
        val toolbarIconPadding = if (icon == R.drawable.ic_game_village_toolbar) {
            resources.getDimensionPixelSize(R.dimen.padding_small)
        } else {
            resources.getDimensionPixelSize(R.dimen.padding_normal)
        }
        binding.ivToolbar.setPadding(
            toolbarIconPadding,
            toolbarIconPadding,
            toolbarIconPadding,
            toolbarIconPadding
        )
//        binding.toolbar.title = null
        val titleName = title.substringBefore("(").trim()
        binding.toolbar.title = ""
        supportActionBar?.setDisplayShowTitleEnabled(false)
        binding.tvToolbar.text = titleName
    }

    fun addClickListenerToHomepageActionBarTitle() {
        binding.toolbar.setOnClickListener(onClickTitleBar)
    }

    fun removeClickListenerToHomepageActionBarTitle() {
        binding.toolbar.setOnClickListener(null)
        binding.toolbar.subtitle = null
    }

    private fun finishAndStartServiceLocationActivity() {
        val serviceLocationActivity = Intent(this, ServiceLocationActivity::class.java)
            .putExtra("fromVolunteer", true)
            .putExtra(ServiceLocationActivity.EXTRA_FROM_HOME_SWITCH, true)
        finish()
        startActivity(serviceLocationActivity)
    }

    fun restoreToolbarNavigation() {
        if (!::appBarConfiguration.isInitialized) return
        NavigationUI.setupWithNavController(binding.toolbar, navController, appBarConfiguration)
        NavigationUI.setupActionBarWithNavController(this, navController, appBarConfiguration)

        // Fix toolbar title appearing beside back button
        navController.addOnDestinationChangedListener { _, _, _ ->
            binding.toolbar.title = ""
            supportActionBar?.setDisplayShowTitleEnabled(false)
        }
    }

    override fun setAutoFlowBackNavigationBlocked(blocked: Boolean) {
        autoFlowBackNavigationBlocked = blocked
        if (blocked) {
            binding.toolbar.navigationIcon = null
            binding.toolbar.setNavigationOnClickListener(null)
            supportActionBar?.setDisplayHomeAsUpEnabled(false)
        } else if (::appBarConfiguration.isInitialized) {
            restoreToolbarNavigation()
        }
    }

    fun setToolbarNavigationVisible(visible: Boolean) {
        if (!visible || autoFlowBackNavigationBlocked) {
            binding.toolbar.navigationIcon = null
            binding.toolbar.setNavigationOnClickListener(null)
            supportActionBar?.setDisplayHomeAsUpEnabled(false)
        } else {
            restoreToolbarNavigation()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        if (autoFlowBackNavigationBlocked) return false
        return navController.navigateUp() || super.onSupportNavigateUp()
    }

    override fun onPause() {
        super.onPause()
        pref.removeOnPreferenceChangeListener(campHubPrefListener)
        campHubReconnectJob?.cancel()
        campHubReconnectJob = null
        campAutoPullJob?.cancel()
        campAutoPullJob = null
        if (isNetworkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(wifiNetworkCallback)
            } catch (_: Exception) { }
            isNetworkCallbackRegistered = false
        }
        window.decorView.alpha = 0f
    }

    override fun onResume() {
        super.onResume()
        pref.addOnPreferenceChangeListener(campHubPrefListener)

        // Back from a form screen, another app or screen-off: re-check form versions for Counselling.
        if (roleManager.activeRole.value == AppRole.COUNSELING) viewModel.checkFormVersions()

        // If WiFi was lost while the app was in the background, the NetworkCallback
        // couldn't fire (it was unregistered). Catch that case here on resume.
        if (pref.isCampModeEnabled() && pref.isCampHubConnected()) {
            val hasWifi = connectivityManager.activeNetwork?.let {
                connectivityManager.getNetworkCapabilities(it)
                    ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            } ?: false
            if (!hasWifi) {
                org.piramalswasthya.stoptb.helpers.CampConnectionDiagnostics.observe(applicationContext, pref.getCampHubUrl(), false, "WIFI_UNAVAILABLE", "RESUME_NETWORK_CHECK")
                pref.setCampHubConnected(false)
            }
        }

        // Register WiFi callback (guard against double-registration)
        if (!isNetworkCallbackRegistered) {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivityManager.registerNetworkCallback(request, wifiNetworkCallback)
            isNetworkCallbackRegistered = true
        }

        // A WiFi restore while the activity was paused does not produce a callback,
        // so retry the saved Camp Hub URL when the user returns to the app.
        if (pref.isCampModeEnabled() && !pref.isCampHubConnected() && isWifiAvailable()) {
            startCampHubReconnect()
        }

        window.decorView.alpha = 1f
        refreshCampHubOfflineBanner()
        refreshCampHubDrawerItem()
        WorkerUtils.triggerCampQuickPullAsync(this, pref)
        startCampAutoPullLoop()
    }

    private fun startCampAutoPullLoop() {
        if (campAutoPullJob?.isActive == true) return
        campAutoPullJob = lifecycleScope.launch {
            while (isActive) {
                // Queries WorkManager's DB synchronously: off the main thread, and in order with
                // the other triggers so the first-sync DIRECT pull from onCreate registers first.
                WorkerUtils.triggerCampQuickPullInOrder(applicationContext, pref)
                delay(WorkerUtils.campAutoPullIntervalMs)
            }
        }
    }

    private fun isWifiAvailable(): Boolean = connectivityManager.activeNetwork?.let {
        connectivityManager.getNetworkCapabilities(it)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    } ?: false

    private fun startCampHubReconnect() {
        if (!pref.isCampModeEnabled() || pref.isCampHubConnected() ||
            campHubReconnectJob?.isActive == true
        ) return

        campHubReconnectJob = lifecycleScope.launch(Dispatchers.IO) {
            while (isActive && pref.isCampModeEnabled() && !pref.isCampHubConnected()) {
                if (isWifiAvailable() && pingCampHub()) {
                    pref.setCampHubConnected(true)
                    WorkerUtils.triggerDiagnosticResultPollWorker(applicationContext)
                    runOnUiThread { refreshCampHubOfflineBannerIfActive() }
                    return@launch
                }
                delay(3_000L)
            }
        }
    }

    private fun refreshCampHubOfflineBanner() {
        // Async callbacks (pref listener, WiFi onLost, reconnect job) can land after
        // onDestroy has cleared the binding; skip the UI update in that case.
        val binding = _binding ?: return
        val isConnected = pref.isCampHubConnected()
        binding.tvCampHubOffline.visibility = View.VISIBLE
        binding.tvCampHubOffline.text =
            if (isConnected) getString(R.string.camp_hub_connected)
            else getString(R.string.camp_hub_offline)
        binding.tvCampHubOffline.setBackgroundColor(
            ContextCompat.getColor(
                this,
                if (isConnected) android.R.color.holo_green_dark else android.R.color.holo_red_dark
            )
        )
        binding.tvCampHubOffline.isClickable = !isConnected
        binding.tvCampHubOffline.isFocusable = !isConnected
    }

    private fun refreshCampHubOfflineBannerIfActive() {
        if (isFinishing || isDestroyed || _binding == null) return
        refreshCampHubOfflineBanner()
    }

    private fun refreshCampHubDrawerItem() {
        binding.navView.menu.findItem(R.id.menu_connect_camp_hub)?.isVisible = true
    }

    fun setQuickRefreshProgressVisible(visible: Boolean) {
        binding.pbQuickRefreshTop.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) {
            binding.pbQuickRefreshTop.progress = 0
        }
    }

    fun setQuickRefreshActionVisible(visible: Boolean) {
        showQuickRefreshAction = visible
        refreshMenuItem?.isVisible = visible
    }

    fun setQuickRefreshActionEnabled(enabled: Boolean) {
        quickRefreshActionEnabled = enabled
        refreshMenuItem?.isEnabled = enabled
    }

    private fun findVolunteerHomeFragment() =
        (supportFragmentManager.findFragmentById(R.id.nav_host_fragment_volunteer) as? NavHostFragment)
            ?.childFragmentManager
            ?.fragments
            ?.filterIsInstance<org.piramalswasthya.stoptb.ui.volunteer.fragment.VolunteerHomeFragment>()
            ?.firstOrNull()

    fun updateQuickRefreshProgress(progress: Int) {
        binding.pbQuickRefreshTop.progress = progress.coerceIn(0, 100)
    }

    private fun openCampHubConnect() {
        startActivity(
            Intent(this, LoginActivity::class.java)
                .putExtra(LoginActivity.EXTRA_OPEN_CAMP_CONNECT, true)
        )
    }

    // Same reachability rule as the sign-in screen, interceptor and sync gate
    // (GET /common-api/health, 2xx). Blocking: call off the main thread.
    private fun pingCampHub(): Boolean =
        org.piramalswasthya.stoptb.helpers.CampConnectionDiagnostics.checkReachability(applicationContext, pref.getCampHubUrl(), "RECONNECT_CHECK")

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (binding.drawerLayout.isDrawerOpen(GravityCompat.START))
            binding.drawerLayout.closeDrawer(GravityCompat.START)
        else super.onBackPressed()
    }

    override fun onDestroy() {
        lastDestroyWasConfigChange = isChangingConfigurations
        campHubReconnectJob?.cancel()
        campHubReconnectJob = null
        campAutoPullJob?.cancel()
        campAutoPullJob = null
        pref.removeOnPreferenceChangeListener(campHubPrefListener)
        if (isNetworkCallbackRegistered) {
            runCatching { connectivityManager.unregisterNetworkCallback(wifiNetworkCallback) }
            isNetworkCallbackRegistered = false
        }
        refreshMenuItem = null
        super.onDestroy()
        _binding = null
    }
}
