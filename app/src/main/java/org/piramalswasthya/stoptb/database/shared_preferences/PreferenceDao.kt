package org.piramalswasthya.stoptb.database.shared_preferences

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.qualifiers.ApplicationContext
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.model.VillageDefaults
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PreferenceDao @Inject constructor(@ApplicationContext private val context: Context) {

    private val pref = PreferenceManager.getInstance(context)

    private companion object {
        private const val LAST_RESULT_CHECK_TIME = "last_result_check_time"
        private const val LEGACY_LAST_CHECKED_PRUNED = "legacy_last_checked_time_pruned"
        const val REAUTHENTICATION_REQUIRED = "reauthentication_required"
        const val CHANGES_FEED_TOKEN = "changes_feed_token"
        const val COUNSELLING_SCHEMA_STORE_FORMAT_KEY = "counselling_schema_store_format"
        const val CHANGES_FEED_SCOPE = "changes_feed_scope"
        const val MASTERS_REFRESHED_AT = "masters_refreshed_at"
        const val CHANGES_FEED_ACTIVE = "changes_feed_active"
        const val PENDING_NEWEST_FIRST = "pending_newest_first_"
        const val VILLAGE_DEFAULTS_KEY = "village_defaults_by_village_id"
        const val VILLAGE_MASTER_DEFAULTS_KEY = "village_master_defaults_by_village_id"
        const val FEED_SKIPPED_ORDERS = "feed_skipped_orders"
        const val CAMP_DEVICE_CONFIG = "camp_device_config"
        const val CAMP_DEVICE_CONFIG_SEEN_AT = "camp_device_config_seen_at"
        const val CAMP_DEVICE_CONFIG_HUB = "camp_device_config_hub"
        const val CAMP_SETUP_CONFIRMED = "camp_setup_confirmed"
        const val CAMP_HUB_RECONNECTED_AT = "camp_hub_reconnected_at"
        const val CAMP_HUB_DISCONNECTED_AT = "camp_hub_disconnected_at"
        const val RECENT_SCREENING_UPLOADS = "recent_screening_uploads"
    }

    fun deleteAmritToken() {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_D2D_API_KEY)
        editor.remove(prefKey)
        editor.apply()
    }

    fun deleteJWTToken() {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_JWT_API_KEY)
        editor.remove(prefKey)
        editor.apply()
    }

    fun getAmritToken(): String? {
        val prefKey = context.getString(R.string.PREF_primary_API_KEY)
        return pref.getString(prefKey, null)
    }

    fun registerAmritToken(token: String) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_API_KEY)
        editor.putString(prefKey, token)
        editor.apply()
    }


    fun getJWTAmritToken(): String? {
        val prefKey = context.getString(R.string.PREF_primary_JWT_API_KEY)
        return pref.getString(prefKey, null)
    }

    /** Lowest temp (negative) beneficiary ID issued so far; 0 if none. */
    fun getLastTempBenId(): Long {
        return pref.getLong("last_temp_ben_id", 0L)
    }

    fun setLastTempBenId(benId: Long) {
        pref.edit().putLong("last_temp_ben_id", benId).commit()
    }

    /** Server benId that replaced temp [tempBenId] on push; 0 if not recorded. */
    fun getFinalBenId(tempBenId: Long): Long {
        return pref.getLong("final_ben_id_$tempBenId", 0L)
    }

    fun setFinalBenId(tempBenId: Long, finalBenId: Long) {
        pref.edit().putLong("final_ben_id_$tempBenId", finalBenId).commit()
    }

    fun registerJWTAmritToken(token: String) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_JWT_API_KEY)
        editor.putString(prefKey, token)
        editor.apply()
    }

    fun registerRefreshToken(token: String) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_primary_REFRESH_TOKEN)
        editor.putString(prefKey, token)
        editor.apply()
    }

    fun getRefreshToken(): String? {
        val prefKey = context.getString(R.string.PREF_primary_REFRESH_TOKEN)
        return pref.getString(prefKey, null)
    }

    fun registerLoginCred(userName: String, password: String) {
        val editor = pref.edit()
        val prefUserKey = context.getString(R.string.PREF_rem_me_uname)
        val prefUserPwdKey = context.getString(R.string.PREF_rem_me_pwd)
//        val prefUserStateKey = context.getString(R.string.PREF_rem_me_state)
        editor.putString(prefUserKey, userName)
        editor.putString(prefUserPwdKey, password)
//        editor.putString(prefUserStateKey, state)
        editor.apply()
    }

    fun deleteForLogout() {
        val logs = org.piramalswasthya.stoptb.helpers.interactiveSyncLogSession
        synchronized(logs) {
            logs.reset(signedIn = false)
            pref.edit().clear().apply()
        }
    }

    fun isReauthenticationRequired(): Boolean =
        pref.getBoolean(REAUTHENTICATION_REQUIRED, false)

    fun setReauthenticationRequired(required: Boolean) {
        pref.edit().putBoolean(REAUTHENTICATION_REQUIRED, required).commit()
    }

    /** End the expired session without deleting the current user's unsynced records or cursors. */
    fun clearAuthenticationForReauthentication() {
        pref.edit()
            .remove(context.getString(R.string.PREF_primary_API_KEY))
            .remove(context.getString(R.string.PREF_primary_JWT_API_KEY))
            .remove(context.getString(R.string.PREF_primary_REFRESH_TOKEN))
            .remove(context.getString(R.string.PREF_rem_me_pwd))
            .putBoolean(REAUTHENTICATION_REQUIRED, true)
            .commit()
    }

    fun deleteLoginCred() {
        val editor = pref.edit()
        val prefUserKey = context.getString(R.string.PREF_rem_me_uname)
        val prefUserPwdKey = context.getString(R.string.PREF_rem_me_pwd)
        editor.remove(prefUserKey)
        editor.remove(prefUserPwdKey)
        editor.apply()
    }

    /** After logout: keep remembered username but drop password so user must re-enter it. */
    fun clearRememberedPasswordKeepUsername() {
        val editor = pref.edit()
        val prefUserPwdKey = context.getString(R.string.PREF_rem_me_pwd)
        editor.remove(prefUserPwdKey)
        editor.apply()
    }

    /** After full pref clear on logout: restore only username for next login (no password stored). */
    fun setRememberedUsernameOnly(userName: String) {
        val editor = pref.edit()
        val prefUserKey = context.getString(R.string.PREF_rem_me_uname)
        val prefUserPwdKey = context.getString(R.string.PREF_rem_me_pwd)
        editor.putString(prefUserKey, userName.trim())
        editor.remove(prefUserPwdKey)
        editor.apply()
    }

    fun getRememberedUserName(): String? {
        val key = context.getString(R.string.PREF_rem_me_uname)
        return pref.getString(key, null)
    }

    fun getRememberedPassword(): String? {
        val key = context.getString(R.string.PREF_rem_me_pwd)
        return pref.getString(key, null)
    }

    fun getRememberedState(): String? {
        val key = context.getString(R.string.PREF_rem_me_state)
        return pref.getString(key, null)
    }

    fun saveLocationRecord(locationRecord: LocationRecord) {
        val oldVillageId = getLocationRecord()?.village?.id
        val newVillageId = locationRecord.village.id
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_location_record_entry)
        val locationRecordJson = Gson().toJson(locationRecord)
        editor.putString(prefKey, locationRecordJson)
        // Village changed — reset sync page counter so pull starts from page 0 for new village
        if (oldVillageId != null && oldVillageId != newVillageId) {
            editor.putInt(context.getString(R.string.PREF_first_pull_amrit_last_synced_page), 0)
            // The missing-data resume page belongs to the old village too; a pull interrupted
            // there must not make the new village's pull skip its first pages.
            editor.putInt(context.getString(R.string.PREF_first_pull_missing_data_last_synced_page), 0)
            editor.putLong(context.getString(R.string.PREF_full_load_pull_progress), Konstants.defaultTimeStamp)
        }
        editor.apply()
    }

    fun getLocationRecord(): LocationRecord? {
        val prefKey = context.getString(R.string.PREF_location_record_entry)
        val json = pref.getString(prefKey, null)
        return Gson().fromJson(json, LocationRecord::class.java)
    }

    fun saveSelectedTuAndFacilityIds(tuIds: Set<Int>, facilityIds: Set<Int>) {
        pref.edit()
            .putStringSet("selected_tu_ids", tuIds.map(Int::toString).toSet())
            .putStringSet("selected_health_facility_ids", facilityIds.map(Int::toString).toSet())
            .apply()
    }

    fun getSelectedTuIds(): Set<Int> = pref.getStringSet("selected_tu_ids", emptySet())
        .orEmpty().mapNotNull(String::toIntOrNull).toSet()

    fun getSelectedHealthFacilityIds(): Set<Int> = pref.getStringSet("selected_health_facility_ids", emptySet())
        .orEmpty().mapNotNull(String::toIntOrNull).toSet()

    /**
     * Pincode / Residential Area for a village: the backend master value (getUserDetail) where it has one,
     * otherwise the value captured on the device.
     */
    fun getVillageDefaults(villageId: Int): VillageDefaults? {
        val capturedDefaults = getVillageDefaultsByVillageId(VILLAGE_DEFAULTS_KEY)[villageId.toString()]
        val masterDefaults = getVillageMasterDefaults(villageId) ?: return capturedDefaults
        return VillageDefaults(
            pinCode = masterDefaults.pinCode?.takeIf { masterDefaults.hasPinCode } ?: capturedDefaults?.pinCode,
            residentialAreaId = masterDefaults.residentialAreaId.takeIf { masterDefaults.hasResidentialArea }
                ?: capturedDefaults?.residentialAreaId ?: 0
        )
    }

    /** Backend master Pincode / Residential Area for a village, or null when the backend sent none. */
    fun getVillageMasterDefaults(villageId: Int): VillageDefaults? =
        getVillageDefaultsByVillageId(VILLAGE_MASTER_DEFAULTS_KEY)[villageId.toString()]

    /** Replaces the backend master values with those from the latest getUserDetail. */
    fun saveVillageMasterDefaults(masterDefaultsByVillageId: Map<Int, VillageDefaults>) {
        val json = Gson().toJson(masterDefaultsByVillageId.mapKeys { (villageId, _) -> villageId.toString() })
        pref.edit().putString(VILLAGE_MASTER_DEFAULTS_KEY, json).apply()
    }

    /** Saves the values entered on the device for a village (used where the backend has none). */
    fun saveVillageDefaults(villageId: Int, villageDefaults: VillageDefaults) {
        val defaultsByVillageId = getVillageDefaultsByVillageId(VILLAGE_DEFAULTS_KEY).toMutableMap()
        defaultsByVillageId[villageId.toString()] = villageDefaults
        pref.edit().putString(VILLAGE_DEFAULTS_KEY, Gson().toJson(defaultsByVillageId)).apply()
    }

    /**
     * Remembers values captured in a registration form for a village that had none saved yet.
     * Never overwrites a value already saved for the village.
     */
    fun saveVillageDefaultsIfMissing(villageId: Int, capturedDefaults: VillageDefaults) {
        if (villageId <= 0) return
        val savedDefaults = getVillageDefaults(villageId)
        val mergedDefaults = VillageDefaults(
            pinCode = savedDefaults?.pinCode?.takeIf { savedDefaults.hasPinCode }
                ?: capturedDefaults.pinCode?.trim()?.takeIf { it.isNotEmpty() },
            residentialAreaId = savedDefaults?.residentialAreaId?.takeIf { savedDefaults.hasResidentialArea }
                ?: capturedDefaults.residentialAreaId
        )
        if (mergedDefaults != savedDefaults) saveVillageDefaults(villageId, mergedDefaults)
    }

    private fun getVillageDefaultsByVillageId(prefKey: String): Map<String, VillageDefaults> {
        val json = pref.getString(prefKey, null) ?: return emptyMap()
        return runCatching {
            Gson().fromJson<Map<String, VillageDefaults>>(
                json,
                object : TypeToken<Map<String, VillageDefaults>>() {}.type
            )
        }.getOrNull() ?: emptyMap()
    }

    fun getCounsellingSchemaStoreFormat(): Int = pref.getInt(COUNSELLING_SCHEMA_STORE_FORMAT_KEY, 0)

    fun setCounsellingSchemaStoreFormat(format: Int) {
        pref.edit().putInt(COUNSELLING_SCHEMA_STORE_FORMAT_KEY, format).apply()
    }

    fun setLastSyncedTimeStamp(lastSaved: Long) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_full_load_pull_progress)
        editor.putLong(prefKey, lastSaved)
        editor.apply()
    }

    fun getLastSyncedTimeStamp(): Long {
        val prefKey = context.getString(R.string.PREF_full_load_pull_progress)
        return pref.getLong(prefKey, Konstants.defaultTimeStamp)
    }

    // Changes feed position. The scope (service, villages, record types) is stored with it: a token is
    // only valid for the scope it was issued for, so a different scope starts a new full download.
    fun getChangesFeedToken(scope: String): String? =
        if (pref.getString(CHANGES_FEED_SCOPE, null) == scope) pref.getString(CHANGES_FEED_TOKEN, null) else null

    fun setChangesFeedToken(scope: String, token: String?) {
        pref.edit().putString(CHANGES_FEED_SCOPE, scope).putString(CHANGES_FEED_TOKEN, token).apply()
    }

    // True after a pull completed through the changes feed, false when the server has no feed.
    // Screens and workers that used to call the per-dataset endpoints read local data instead
    // while it is true.
    /** Pending List X-ray / NAAT sort, remembered per list (source id): newest referral first. */
    fun isPendingNewestFirst(source: Int): Boolean = pref.getBoolean(PENDING_NEWEST_FIRST + source, false)

    fun setPendingNewestFirst(source: Int, newestFirst: Boolean) {
        pref.edit().putBoolean(PENDING_NEWEST_FIRST + source, newestFirst).apply()
    }

    fun isChangesFeedActive(): Boolean = pref.getBoolean(CHANGES_FEED_ACTIVE, false)

    fun setChangesFeedActive(active: Boolean) {
        pref.edit().putBoolean(CHANGES_FEED_ACTIVE, active).apply()
    }


    // Orders whose changes-feed row was skipped, as "benId|orderType", written by older builds.
    // Nothing adds entries now; they are only cleared.
    @Synchronized
    fun getFeedSkippedOrders(): Set<String> =
        pref.getStringSet(FEED_SKIPPED_ORDERS, null)?.toSet() ?: emptySet()

    @Synchronized
    fun removeFeedSkippedOrders(entries: Collection<String>) {
        if (entries.isEmpty()) return
        val current = getFeedSkippedOrders()
        val remaining = current - entries.toSet()
        if (remaining.size != current.size) pref.edit().putStringSet(FEED_SKIPPED_ORDERS, remaining).apply()
    }

    // When visit categories, chief complaints and drug masters were last downloaded. Cleared at
    // logout with everything else, so the first pull after login always refreshes them.
    fun getMastersRefreshedAt(): Long = pref.getLong(MASTERS_REFRESHED_AT, 0L)

    fun setMastersRefreshedAt(time: Long) {
        pref.edit().putLong(MASTERS_REFRESHED_AT, time).apply()
    }

    fun setFirstSyncLastSyncedPage(page: Int) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_first_pull_amrit_last_synced_page)
        editor.putInt(prefKey, page)
        editor.apply()
    }

    fun getFirstSyncLastSyncedPage(): Int {
        val prefKey = context.getString(R.string.PREF_first_pull_amrit_last_synced_page)
        return pref.getInt(prefKey, 0)
    }

    fun setFirstSyncMissingDataLastSyncedPage(page: Int) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_first_pull_missing_data_last_synced_page)
        editor.putInt(prefKey, page)
        editor.apply()
    }

    fun getFirstSyncMissingDataLastSyncedPage(): Int {
        val prefKey = context.getString(R.string.PREF_first_pull_missing_data_last_synced_page)
        return pref.getInt(prefKey, 0)
    }


    fun saveSetLanguage(language: Languages) {
        val key = context.getString(R.string.PREF_current_saved_language)
        val editor = pref.edit()
        editor.putString(key, language.symbol)
        editor.apply()
    }

    fun getCurrentLanguage(): Languages {
        val key = context.getString(R.string.PREF_current_saved_language)
        return when (pref.getString(key, null)) {
            Languages.ASSAMESE.symbol -> Languages.ASSAMESE
            Languages.HINDI.symbol -> Languages.HINDI
            Languages.ENGLISH.symbol -> Languages.ENGLISH
            else -> Languages.ENGLISH
        }
    }

    fun saveProfilePicUri(uri: Uri?) {

        val key = context.getString(R.string.PREF_current_dp_uri)
        val editor = pref.edit()
        editor.putString(key, uri?.toString())
        editor.apply()
        Timber.d("Saving profile pic @ $uri")
    }

    fun getProfilePicUri(): Uri? {
        val key = context.getString(R.string.PREF_current_dp_uri)
        val uriString = pref.getString(key, null)
        return uriString?.let { Uri.parse(it) }
    }

    fun setCampModeEnabled(enabled: Boolean) {
        val key = context.getString(R.string.PREF_camp_mode_enabled)
        pref.edit().putBoolean(key, enabled).commit()
    }

    fun isCampModeEnabled(): Boolean {
        val key = context.getString(R.string.PREF_camp_mode_enabled)
        return pref.getBoolean(key, false)
    }

    fun setCampHubUrl(url: String) {
        val key = context.getString(R.string.PREF_camp_hub_url)
        val previous = runCatching { pref.getString(key, null) }.getOrNull()
        val editor = pref.edit().putString(key, url)
        if (editor.commit()) {
            org.piramalswasthya.stoptb.helpers.CampConnectionDiagnostics.addressChanged(context, previous, url)
        }
    }

    fun getCampHubUrl(): String {
        val key = context.getString(R.string.PREF_camp_hub_url)
        return pref.getString(key, null) ?: defaultCampHubUrl()
    }

    /** URL baked into this build. Blank outside the UAT flavor. */
    fun configuredCampHubUrl(): String =
        context.getString(R.string.camp_hub_default_url).trim()

    fun defaultCampHubUrl(): String =
        configuredCampHubUrl().ifBlank { "http://192.168.137.1:8080/" }

    fun getStoredCampHubUrl(): String? {
        val key = context.getString(R.string.PREF_camp_hub_url)
        return pref.getString(key, null)
    }

    fun setCampHubConnected(connected: Boolean) {
        val key = context.getString(R.string.PREF_camp_hub_connected)
        val wasConnected = pref.getBoolean(key, false)
        val editor = pref.edit().putBoolean(key, connected)
        // When the hub last dropped and came back, so the cards can give the hub its full
        // order-creation window after an outage.
        if (connected && !wasConnected) editor.putLong(CAMP_HUB_RECONNECTED_AT, System.currentTimeMillis())
        if (!connected && wasConnected) editor.putLong(CAMP_HUB_DISCONNECTED_AT, System.currentTimeMillis())
        editor.commit()
        if (connected != wasConnected) campHubStateVersion++
    }

    /** Bumped whenever the hub connects or drops, so cached card values are re-read at once. */
    @Volatile
    var campHubStateVersion = 0
        private set

    /** "benId:uploadedAt" pairs for screenings uploaded in the last hub window. */
    fun getRecentScreeningUploads(): String? = pref.getString(RECENT_SCREENING_UPLOADS, null)

    fun setRecentScreeningUploads(value: String) {
        pref.edit().putString(RECENT_SCREENING_UPLOADS, value).apply()
    }

    fun getCampHubReconnectedAt(): Long = pref.getLong(CAMP_HUB_RECONNECTED_AT, 0L)
    fun getCampHubDisconnectedAt(): Long = pref.getLong(CAMP_HUB_DISCONNECTED_AT, 0L)

    fun isCampHubConnected(): Boolean {
        val key = context.getString(R.string.PREF_camp_hub_connected)
        return pref.getBoolean(key, false)
    }

    /** Raw preference key for the camp-hub-connected flag (needed for change listeners). */
    fun getCampHubConnectedKey(): String = context.getString(R.string.PREF_camp_hub_connected)

    /**
     * Register a listener that is notified whenever any preference changes.
     * Use [getCampHubConnectedKey] to filter for the camp-hub-connected flag.
     * The callback may be invoked on a background thread — always marshal UI
     * updates with runOnUiThread.
     */
    fun addOnPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        pref.registerOnSharedPreferenceChangeListener(listener)
    }

    fun removeOnPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) {
        pref.unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun savePublicKeyForAbha(publicKey: String) {
        val key = "AUTH_CERT"
        val editor = pref.edit()
        editor.putString(key, publicKey)
        editor.apply()
    }

    fun getPublicKeyForAbha(): String? {
        val key = "AUTH_CERT"
        return pref.getString(key, null)
    }

    fun registerUser(user: User) {
        val editor = pref.edit()
        val prefKey = context.getString(R.string.PREF_user_entry)
        val userJson = Gson().toJson(user)
        editor.putString(prefKey, userJson)
        val logs = org.piramalswasthya.stoptb.helpers.interactiveSyncLogSession
        synchronized(logs) {
            logs.reset(signedIn = false)
            editor.apply()
            logs.reset(signedIn = true)
        }
    }

    fun getLoggedInUser(): User? {
        val prefKey = context.getString(R.string.PREF_user_entry)
        val json = pref.getString(prefKey, null)
        return Gson().fromJson(json, User::class.java)
    }

    fun lastUpdatedAmritToken(currentTimeMillis: Long) {

    }

    var isFullPullComplete: Boolean
        get() = pref.getBoolean("FIRST TIME FULL PULL DONE", false)
        set(value) {
            pref.edit().putBoolean("FIRST TIME FULL PULL DONE", value).apply()
        }

    var isDevModeEnabled: Boolean
        get() = pref.getBoolean("DEV-MODE", false)
        set(value) {
            pref.edit().putBoolean("DEV-MODE", value).apply()
        }

    var lastAmritTokenFetchTimestamp: Long
        get() = pref.getLong("last amrit token timestamp ", 0L)
        set(value) {
            pref.edit().putLong("last amrit token timestamp ", value).apply()
        }

    var lastIncentivePullTimestamp: Long
        get() = pref.getLong("last incentive update timestamp ", Konstants.defaultTimeStamp)
        set(value) {
            pref.edit().putLong("last incentive update timestamp ", value).apply()
        }

    var lastAshaPullTimestamp: Long
        get() = pref.getLong("last asha update timestamp ", Konstants.defaultTimeStamp)
        set(value) {
            pref.edit().putLong("last asha update timestamp ", value).apply()
        }

    var lastQuickRefreshTimestamp: Long
        get() = pref.getLong("last quick refresh timestamp", 0L)
        set(value) {
            pref.edit().putLong("last quick refresh timestamp", value).apply()
        }

    /** Last camp device setup read from the hub (raw JSON), when, and from which hub. */
    fun saveCampDeviceConfig(json: String, seenAtMs: Long, hubUrl: String?) {
        pref.edit()
            .putString(CAMP_DEVICE_CONFIG, json)
            .putLong(CAMP_DEVICE_CONFIG_SEEN_AT, seenAtMs)
            .putString(CAMP_DEVICE_CONFIG_HUB, hubUrl)
            .apply()
    }

    fun getCampDeviceConfigJson(): String? = pref.getString(CAMP_DEVICE_CONFIG, null)
    fun getCampDeviceConfigSeenAt(): Long = pref.getLong(CAMP_DEVICE_CONFIG_SEEN_AT, 0L)
    fun getCampDeviceConfigHub(): String? = pref.getString(CAMP_DEVICE_CONFIG_HUB, null)

    /** "yyyy-MM-dd|userId" of the last camp setup confirmed on this tablet. */
    var campSetupConfirmed: String?
        get() = pref.getString(CAMP_SETUP_CONFIRMED, null)
        set(value) {
            pref.edit().putString(CAMP_SETUP_CONFIRMED, value).apply()
        }

    /**
     * When order results were last checked, shown as the "Last checked" caption on pending
     * orders. One value for all orders: every poll cycle checks all pending orders at once (the
     * changes feed or the fallback sweep). It used to be one encrypted key per order and test,
     * rewritten for every pending order every cycle and never removed.
     */
    @Suppress("UNUSED_PARAMETER")
    fun getLastCheckedTime(benId: Long, orderType: String): Long =
        pref.getLong(LAST_RESULT_CHECK_TIME, 0L)

    fun setLastResultCheckTime(time: Long) {
        pref.edit().putLong(LAST_RESULT_CHECK_TIME, time).apply()
    }

    /** Removes the old per-order "last_checked_time_*" keys (once; they are no longer read). */
    fun pruneLegacyLastCheckedTimes() {
        if (pref.getBoolean(LEGACY_LAST_CHECKED_PRUNED, false)) return
        val editor = pref.edit()
        pref.all.keys.filter { key -> key.startsWith("last_checked_time_") }.forEach { key -> editor.remove(key) }
        editor.putBoolean(LEGACY_LAST_CHECKED_PRUNED, true).apply()
    }

    /**
     * The result the user entered by hand for a test (XRAY_CHEST / SPUTUM_TRUENAT / MDR_RIF), in the
     * server's wording; a different server result later shows "Updated by device". Null if none.
     */
    fun getManualEnteredResult(benId: Long, orderType: String): String? =
        pref.getString("manual_entered_result_${benId}_${orderType}", null)

    fun setManualEnteredResult(benId: Long, orderType: String, result: String?) {
        val key = "manual_entered_result_${benId}_${orderType}"
        pref.edit().apply { if (result == null) remove(key) else putString(key, result) }.apply()
    }

    fun getRifNotConductedReason(benId: Long): String? {
        return pref.getString("rif_not_conducted_reason_$benId", null)
    }

    fun setRifNotConductedReason(benId: Long, reason: String) {
        pref.edit().putString("rif_not_conducted_reason_$benId", reason).apply()
    }
}
