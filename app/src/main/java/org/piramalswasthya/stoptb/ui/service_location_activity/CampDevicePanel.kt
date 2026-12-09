package org.piramalswasthya.stoptb.ui.service_location_activity

import org.piramalswasthya.stoptb.repositories.tb.CampDeviceModes

enum class CampHubState { LOADING, ONLINE, OFFLINE, NOT_CONFIGURED }

sealed class CampChip {
    object Checking : CampChip()
    object HubOffline : CampChip()
    object NotConfigured : CampChip()
    /** The hub's setup is the state's default. */
    data class StateDefault(val stateName: String?) : CampChip()
    /** The hub's setup differs from the state's default, or the default is not known. */
    object HubSetting : CampChip()
}

/** What the Camp Devices panel shows. */
data class CampPanelUi(
    val editable: Boolean,
    /** null when nothing is known yet (no answer and nothing cached). */
    val modes: CampDeviceModes?,
    val chip: CampChip,
    /** The state's default, shown only when the values shown differ from it. */
    val stateDefaultLine: CampDeviceModes?,
    val stateName: String?,
    /** The user's pick differs from the hub's setup (not saved yet). */
    val xrayChanged: Boolean,
    val truenatChanged: Boolean,
    /** Read-only note: when the values were last seen (null = never), shown when the hub can't be used. */
    val showOfflineNote: Boolean,
    val lastSeenAtMs: Long?,
)

/** Which tests the save moves from integrated to Government machines. */
data class SwitchWarning(val xraySwitched: Boolean, val truenatSwitched: Boolean)

object CampDevicePanel {

    /**
     * [config] is the hub's setup, or the cached one while loading / offline. [selected] is what
     * the user picked on this screen (null = not touched). [stateDefault] comes from the hub's
     * Government-states list for the user's state; null when unknown.
     */
    fun build(
        hubState: CampHubState,
        config: CampDeviceModes?,
        lastSeenAtMs: Long?,
        selected: CampDeviceModes?,
        stateDefault: CampDeviceModes? = null,
        stateName: String? = null,
    ): CampPanelUi {
        val editable = hubState == CampHubState.ONLINE && config != null
        val pick = if (editable) selected else null
        val modes = pick ?: config
        val chip = when (hubState) {
            CampHubState.LOADING -> CampChip.Checking
            CampHubState.OFFLINE -> CampChip.HubOffline
            CampHubState.NOT_CONFIGURED -> CampChip.NotConfigured
            CampHubState.ONLINE ->
                if (stateDefault != null && config == stateDefault) CampChip.StateDefault(stateName) else CampChip.HubSetting
        }
        return CampPanelUi(
            editable = editable,
            modes = modes,
            chip = chip,
            stateDefaultLine = stateDefault?.takeIf { modes != null && modes != it },
            stateName = stateName,
            xrayChanged = pick != null && config != null && pick.xrayIntegrated != config.xrayIntegrated,
            truenatChanged = pick != null && config != null && pick.truenatIntegrated != config.truenatIntegrated,
            showOfflineNote = hubState == CampHubState.OFFLINE || hubState == CampHubState.NOT_CONFIGURED,
            lastSeenAtMs = lastSeenAtMs?.takeIf { config != null && it > 0L },
        )
    }

    /** Whether the user's picks differ from the hub's current setup, i.e. a save is needed. */
    fun needsSave(config: CampDeviceModes?, selected: CampDeviceModes?): Boolean =
        config != null && selected != null && selected != config

    /** Warning before switching a test from integrated to Government machines; null if none is. */
    fun switchWarning(config: CampDeviceModes, selected: CampDeviceModes): SwitchWarning? {
        val xraySwitched = config.xrayIntegrated && !selected.xrayIntegrated
        val truenatSwitched = config.truenatIntegrated && !selected.truenatIntegrated
        return if (xraySwitched || truenatSwitched) SwitchWarning(xraySwitched, truenatSwitched) else null
    }
}
