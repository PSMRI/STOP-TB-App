package org.piramalswasthya.stoptb.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.network.RetestRequestDto

class CxrRetestTest {

    @Test
    fun orderTypeFor_mapsServerOrderTypesToTheAppsCreateOrderTypes() {
        assertEquals(DiagnosticOrderType.XRAY_CHEST, CxrRetest.orderTypeFor("XRAY_CHEST", "XRAY"))
        // The server names the NAAT order MTB; createOrder() takes SPUTUM_TRUENAT and sends MTB.
        assertEquals(DiagnosticOrderType.SPUTUM_TRUENAT, CxrRetest.orderTypeFor("MTB", "NAAT"))
        assertEquals(DiagnosticOrderType.SPUTUM_TRUENAT, CxrRetest.orderTypeFor("SPUTUM_TRUENAT", null))
        assertEquals(DiagnosticOrderType.SPUTUM_TRUENAT, CxrRetest.orderTypeFor(" mtb ", null))
    }

    @Test
    fun orderTypeFor_fallsBackToTestTypeAndIsNullWhenNeitherSays() {
        assertEquals(DiagnosticOrderType.XRAY_CHEST, CxrRetest.orderTypeFor(null, "XRAY"))
        assertEquals(DiagnosticOrderType.SPUTUM_TRUENAT, CxrRetest.orderTypeFor("UNKNOWN", "naat"))
        assertNull(CxrRetest.orderTypeFor(null, null))
        assertNull(CxrRetest.orderTypeFor("MDR_RIF", "RIF"))
    }

    @Test
    fun recommendationLabel_followsTestType() {
        assertEquals(R.string.cxr_recommended_xray, CxrRetest.recommendationLabelRes("XRAY", "XRAY_CHEST"))
        assertEquals(R.string.cxr_recommended_truenat, CxrRetest.recommendationLabelRes("NAAT", "SPUTUM_TRUENAT"))
        // No test type: the order type decides.
        assertEquals(R.string.cxr_recommended_truenat, CxrRetest.recommendationLabelRes(null, "SPUTUM_TRUENAT"))
        // Not a CXR Assessment row.
        assertNull(CxrRetest.recommendationLabelRes(null, null))
    }

    @Test
    fun toEntity_storesTheAppOrderType() {
        val row = CxrRetest.toEntity(
            RetestRequestDto(
                retestRequestId = 19, beneficiaryId = 968867300412, testType = "NAAT",
                orderType = "MTB", requestedAt = "2026-08-18T15:30:00.000+00:00"
            )
        )
        assertEquals(
            CxrRetestRequest(
                retestRequestId = 19,
                retestBenId = 968867300412,
                retestTestType = "NAAT",
                retestOrderType = "SPUTUM_TRUENAT",
                retestRequestedAt = "2026-08-18T15:30:00.000+00:00"
            ),
            row
        )
    }

    @Test
    fun toEntity_fillsAMissingTestTypeFromTheOrderType() {
        val row = CxrRetest.toEntity(
            RetestRequestDto(retestRequestId = 1, beneficiaryId = 5, testType = null, orderType = "XRAY_CHEST")
        )
        assertEquals("XRAY", row?.retestTestType)
    }

    @Test
    fun toEntity_skipsRequestsThatCannotBeShownOrOrdered() {
        assertNull(CxrRetest.toEntity(RetestRequestDto(retestRequestId = null, beneficiaryId = 5, orderType = "MTB")))
        assertNull(CxrRetest.toEntity(RetestRequestDto(retestRequestId = 1, beneficiaryId = null, orderType = "MTB")))
        assertNull(CxrRetest.toEntity(RetestRequestDto(retestRequestId = 1, beneficiaryId = 0, orderType = "MTB")))
        assertNull(CxrRetest.toEntity(RetestRequestDto(retestRequestId = 1, beneficiaryId = 5, testType = "RIF", orderType = "MDR_RIF")))
    }

    @Test
    fun orderCardSource_staysOnCreateNewOrderUntilTheNewOrderIsUnderWay() {
        val xray = DiagnosticOrderType.XRAY_CHEST
        // No order yet, or the earlier one finished: the CXR card offers Create New Order.
        assertEquals(12, CxrRetest.orderCardSource(xray, null, null))
        assertEquals(12, CxrRetest.orderCardSource(xray, "COMPLETED", null))
        assertEquals(12, CxrRetest.orderCardSource(xray, "CLOSED", null))
        // Unknown order type: nothing to reuse.
        assertEquals(12, CxrRetest.orderCardSource(null, "PENDING", "PENDING"))
    }

    @Test
    fun orderCardSource_reusesTheXrayOrTrueNatCardOnceTheOrderIsUnderWay() {
        val xray = DiagnosticOrderType.XRAY_CHEST
        val naat = DiagnosticOrderType.SPUTUM_TRUENAT
        for (status in listOf("PENDING", "MANUAL_ENTRY", "FAILED", "INVALID", " pending ")) {
            assertEquals(status, 6, CxrRetest.orderCardSource(xray, status, null))
            assertEquals(status, 7, CxrRetest.orderCardSource(naat, null, status))
        }
        // Each card reads its own order type's status only.
        assertEquals(12, CxrRetest.orderCardSource(xray, null, "PENDING"))
        assertEquals(12, CxrRetest.orderCardSource(naat, "PENDING", "COMPLETED"))
    }

    @Test
    fun newOrderKey_isPerBeneficiaryAndOrderType() {
        val xrayKey = CxrRetest.newOrderKey(276044160064, DiagnosticOrderType.XRAY_CHEST)
        val naatKey = CxrRetest.newOrderKey(276044160064, DiagnosticOrderType.SPUTUM_TRUENAT)
        assertTrue(xrayKey != naatKey)
        assertTrue(xrayKey.startsWith("276044160064:"))
    }
}
