package org.piramalswasthya.stoptb.ui.service_location_activity

import org.piramalswasthya.stoptb.model.PendingDeviceOrderCounts
import org.piramalswasthya.stoptb.repositories.tb.CampConfigSource
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceConfig
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceModes

enum class CampHubState { LOADING, ONLINE, OFFLINE, NOT_CONFIGURED }

sealed class CampChip {
    object Checking : CampChip()
    object HubOffline : CampChip()
    object NotConfigured : CampChip()
    data class StateDefault(val stateName: String?) : CampChip()
    data class SetBy(val name: String?, val atMs: Long?) : CampChip()
    object HubDefault : CampChip()
}

/** What the Camp Devices panel shows. */
data class CampPanelUi(
    val editable: Boolean,
    /** null when nothing is known yet (no answer and nothing cached). */
    val modes: CampDeviceModes?,
    val chip: CampChip,
    /** The state's default, shown only when today's values differ from it. */
    val stateDefaultLine: CampDeviceModes?,
    val stateName: String?,
    val xrayChanged: Boolean,
    val truenatChanged: Boolean,
    /** Read-only note: when the values were last seen (null = never), shown when the hub can't be used. */
    val showOfflineNote: Boolean,
    val lastSeenAtMs: Long?,
)

/** Orders that keep waiting for the integrated machine when a test is switched to Government machines. */
/** Pending orders per switched test, and which tests the save moves to Government machines. */
data class SwitchWarning(
    val xrayCount: Int,
    val truenatCount: Int,
    val xraySwitched: Boolean = xrayCount > 0,
    val truenatSwitched: Boolean = truenatCount > 0,
)

object CampDevicePanel {

    /**
     * [config] is the hub's answer, or the cached one while loading / offline. [selected] is what
     * the user picked on this screen (null = not touched).
     */
    fun build(
        hubState: CampHubState,
        config: CampDeviceConfig?,
        lastSeenAtMs: Long?,
        selected: CampDeviceModes?,
    ): CampPanelUi {
        val editable = hubState == CampHubState.ONLINE && config != null
        val modes = (if (editable) selected else null) ?: config?.modes
        val stateDefault = config?.stateDefault
        val baseline = stateDefault ?: config?.modes
        val chip = when (hubState) {
            CampHubState.LOADING -> CampChip.Checking
            CampHubState.OFFLINE -> CampChip.HubOffline
            CampHubState.NOT_CONFIGURED -> CampChip.NotConfigured
            CampHubState.ONLINE -> when (config?.source) {
                CampConfigSource.CAMP -> CampChip.SetBy(config.updatedBy, config.updatedAtMs)
                CampConfigSource.STATE -> CampChip.StateDefault(config.stateName)
                else -> CampChip.HubDefault
            }
        }
        return CampPanelUi(
            editable = editable,
            modes = modes,
            chip = chip,
            stateDefaultLine = stateDefault?.takeIf { modes != null && modes != it },
            stateName = config?.stateName,
            xrayChanged = modes != null && baseline != null && modes.xrayIntegrated != baseline.xrayIntegrated,
            truenatChanged = modes != null && baseline != null && modes.truenatIntegrated != baseline.truenatIntegrated,
            showOfflineNote = hubState == CampHubState.OFFLINE || hubState == CampHubState.NOT_CONFIGURED,
            lastSeenAtMs = lastSeenAtMs?.takeIf { config != null && it > 0L },
        )
    }

    /** Whether the user's picks differ from the hub's current setup, i.e. a save is needed. */
    fun needsSave(config: CampDeviceConfig?, selected: CampDeviceModes?): Boolean =
        config != null && selected != null && selected != config.modes

    /**
     * Warning before switching a test from integrated to Government machines while this tablet
     * still has orders waiting for that machine; null when there is nothing to warn about.
     */
    fun switchWarning(config: CampDeviceModes, selected: CampDeviceModes, pending: PendingDeviceOrderCounts): SwitchWarning? {
        val xray = if (config.xrayIntegrated && !selected.xrayIntegrated) pending.xray else 0
        val truenat = if (config.truenatIntegrated && !selected.truenatIntegrated) pending.truenat else 0
        if (xray == 0 && truenat == 0) return null
        val (xraySwitched, truenatSwitched) = switchedToManual(config, selected)
        return SwitchWarning(xray, truenat, xraySwitched, truenatSwitched)
    }

    /** Tests that a save switches to Government machines (drives the dialog title). */
    fun switchedToManual(config: CampDeviceModes, selected: CampDeviceModes): Pair<Boolean, Boolean> =
        (config.xrayIntegrated && !selected.xrayIntegrated) to (config.truenatIntegrated && !selected.truenatIntegrated)
}
