package org.piramalswasthya.stoptb.ui.service_location_activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceModes

class CampDevicePanelTest {

    private val integratedXrayManualTrueNat = CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false)
    private val allManual = CampDeviceModes(xrayIntegrated = false, truenatIntegrated = false)
    private val config = integratedXrayManualTrueNat

    @Test
    fun `hub on the state default - default chip, no line, no changed tag`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config, 5L, null, integratedXrayManualTrueNat, "Karnataka")
        assertTrue(ui.editable)
        assertEquals(CampChip.StateDefault("Karnataka"), ui.chip)
        assertNull(ui.stateDefaultLine)
        assertFalse(ui.xrayChanged)
        assertFalse(ui.truenatChanged)
        assertFalse(ui.showOfflineNote)
    }

    @Test
    fun `hub differs from the state default - hub chip and default line, nothing tagged`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, allManual, 5L, null, integratedXrayManualTrueNat, "Karnataka")
        assertEquals(CampChip.HubSetting, ui.chip)
        assertEquals(integratedXrayManualTrueNat, ui.stateDefaultLine)
        assertFalse(ui.xrayChanged)
    }

    @Test
    fun `unsaved pick is tagged against the hub value`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config, 5L, allManual, integratedXrayManualTrueNat, "Karnataka")
        assertEquals(allManual, ui.modes)
        assertTrue(ui.xrayChanged)
        assertFalse(ui.truenatChanged)
        assertEquals(integratedXrayManualTrueNat, ui.stateDefaultLine)
        // The chip describes the hub's saved value, not the pick.
        assertEquals(CampChip.StateDefault("Karnataka"), ui.chip)
    }

    @Test
    fun `unknown state default - hub chip, no line`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config, 5L, allManual)
        assertEquals(CampChip.HubSetting, ui.chip)
        assertNull(ui.stateDefaultLine)
        assertTrue(ui.xrayChanged)
    }

    @Test
    fun `offline shows cached values read-only with last seen time`() {
        val ui = CampDevicePanel.build(CampHubState.OFFLINE, allManual, 1234L, integratedXrayManualTrueNat)
        assertFalse(ui.editable)
        assertEquals(CampChip.HubOffline, ui.chip)
        assertEquals(allManual, ui.modes) // a pick made earlier is not shown
        assertTrue(ui.showOfflineNote)
        assertEquals(1234L, ui.lastSeenAtMs)
        assertFalse(ui.xrayChanged)
    }

    @Test
    fun `offline with nothing cached`() {
        val ui = CampDevicePanel.build(CampHubState.OFFLINE, null, null, null)
        assertNull(ui.modes)
        assertNull(ui.lastSeenAtMs)
        assertTrue(ui.showOfflineNote)
    }

    @Test
    fun `loading and not configured`() {
        assertEquals(CampChip.Checking, CampDevicePanel.build(CampHubState.LOADING, config, 1L, null).chip)
        assertFalse(CampDevicePanel.build(CampHubState.LOADING, config, 1L, null).editable)
        val notConfigured = CampDevicePanel.build(CampHubState.NOT_CONFIGURED, null, null, null)
        assertEquals(CampChip.NotConfigured, notConfigured.chip)
        assertTrue(notConfigured.showOfflineNote)
    }

    @Test
    fun `save needed only when the pick differs`() {
        assertFalse(CampDevicePanel.needsSave(config, null))
        assertFalse(CampDevicePanel.needsSave(config, integratedXrayManualTrueNat))
        assertTrue(CampDevicePanel.needsSave(config, allManual))
        assertFalse(CampDevicePanel.needsSave(null, allManual))
    }

    @Test
    fun `warning only when a test switches to government machines`() {
        val bothIntegrated = CampDeviceModes(true, true)
        assertEquals(SwitchWarning(xraySwitched = true, truenatSwitched = false),
            CampDevicePanel.switchWarning(integratedXrayManualTrueNat, allManual))
        assertEquals(SwitchWarning(xraySwitched = true, truenatSwitched = true),
            CampDevicePanel.switchWarning(bothIntegrated, allManual))
        // Switching to integrated, or no change, never warns.
        assertNull(CampDevicePanel.switchWarning(allManual, integratedXrayManualTrueNat))
        assertNull(CampDevicePanel.switchWarning(allManual, allManual))
    }
}
