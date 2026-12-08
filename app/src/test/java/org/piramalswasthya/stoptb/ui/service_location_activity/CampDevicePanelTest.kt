package org.piramalswasthya.stoptb.ui.service_location_activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.model.PendingDeviceOrderCounts
import org.piramalswasthya.stoptb.repositories.tb.CampConfigSource
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceConfig
import org.piramalswasthya.stoptb.repositories.tb.CampDeviceModes

class CampDevicePanelTest {

    private val integratedXrayManualTrueNat = CampDeviceModes(xrayIntegrated = true, truenatIntegrated = false)
    private val allManual = CampDeviceModes(xrayIntegrated = false, truenatIntegrated = false)

    private fun config(
        modes: CampDeviceModes = integratedXrayManualTrueNat,
        source: CampConfigSource = CampConfigSource.STATE,
        stateDefault: CampDeviceModes? = integratedXrayManualTrueNat,
    ) = CampDeviceConfig(modes, source, if (source == CampConfigSource.CAMP) 2 else 0,
        if (source == CampConfigSource.CAMP) "Ravi" else null, if (source == CampConfigSource.CAMP) 1_000L else null,
        "Karnataka", stateDefault, "2026-12-08")

    @Test
    fun `morning state default - no default line, no changed tag`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config(), 5L, null)
        assertTrue(ui.editable)
        assertEquals(CampChip.StateDefault("Karnataka"), ui.chip)
        assertNull(ui.stateDefaultLine)
        assertFalse(ui.xrayChanged)
        assertFalse(ui.truenatChanged)
        assertFalse(ui.showOfflineNote)
    }

    @Test
    fun `changed today on the hub - set-by chip, default line, X-ray tagged`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config(modes = allManual, source = CampConfigSource.CAMP), 5L, null)
        assertEquals(CampChip.SetBy("Ravi", 1_000L), ui.chip)
        assertEquals(integratedXrayManualTrueNat, ui.stateDefaultLine)
        assertTrue(ui.xrayChanged)
        assertFalse(ui.truenatChanged)
    }

    @Test
    fun `local pick differing from the default is tagged`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config(), 5L, allManual)
        assertEquals(allManual, ui.modes)
        assertTrue(ui.xrayChanged)
        assertEquals(integratedXrayManualTrueNat, ui.stateDefaultLine)
    }

    @Test
    fun `hub default without state default compares with the loaded value`() {
        val ui = CampDevicePanel.build(CampHubState.ONLINE, config(source = CampConfigSource.ENV, stateDefault = null), 5L, allManual)
        assertEquals(CampChip.HubDefault, ui.chip)
        assertNull(ui.stateDefaultLine)
        assertTrue(ui.xrayChanged)
    }

    @Test
    fun `offline shows cached values read-only with last seen time`() {
        val ui = CampDevicePanel.build(CampHubState.OFFLINE, config(modes = allManual), 1234L, integratedXrayManualTrueNat)
        assertFalse(ui.editable)
        assertEquals(CampChip.HubOffline, ui.chip)
        assertEquals(allManual, ui.modes) // a pick made earlier is not shown
        assertTrue(ui.showOfflineNote)
        assertEquals(1234L, ui.lastSeenAtMs)
        assertFalse(ui.xrayChanged && ui.editable)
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
        assertEquals(CampChip.Checking, CampDevicePanel.build(CampHubState.LOADING, config(), 1L, null).chip)
        assertFalse(CampDevicePanel.build(CampHubState.LOADING, config(), 1L, null).editable)
        val notConfigured = CampDevicePanel.build(CampHubState.NOT_CONFIGURED, null, null, null)
        assertEquals(CampChip.NotConfigured, notConfigured.chip)
        assertTrue(notConfigured.showOfflineNote)
    }

    @Test
    fun `save needed only when the pick differs`() {
        assertFalse(CampDevicePanel.needsSave(config(), null))
        assertFalse(CampDevicePanel.needsSave(config(), integratedXrayManualTrueNat))
        assertTrue(CampDevicePanel.needsSave(config(), allManual))
        assertFalse(CampDevicePanel.needsSave(null, allManual))
    }

    @Test
    fun `warning only for tests switched to government machines with pending orders`() {
        val pending = PendingDeviceOrderCounts(xray = 4, truenat = 2)
        assertEquals(SwitchWarning(4, 0), CampDevicePanel.switchWarning(integratedXrayManualTrueNat, allManual, pending))
        // Switching to integrated never warns.
        assertNull(CampDevicePanel.switchWarning(allManual, integratedXrayManualTrueNat, pending))
        // Nothing pending, nothing to warn about.
        assertNull(CampDevicePanel.switchWarning(integratedXrayManualTrueNat, allManual, PendingDeviceOrderCounts(0, 9)))
        val bothIntegrated = CampDeviceModes(true, true)
        assertEquals(SwitchWarning(4, 2), CampDevicePanel.switchWarning(bothIntegrated, allManual, pending))
        assertEquals(true to true, CampDevicePanel.switchedToManual(bothIntegrated, allManual))
    }

    @Test
    fun `warning names every switched test, also one with nothing pending`() {
        val bothIntegrated = CampDeviceModes(true, true)
        val warning = CampDevicePanel.switchWarning(bothIntegrated, allManual, PendingDeviceOrderCounts(xray = 0, truenat = 3))
        assertEquals(SwitchWarning(0, 3, xraySwitched = true, truenatSwitched = true), warning)
    }
}
