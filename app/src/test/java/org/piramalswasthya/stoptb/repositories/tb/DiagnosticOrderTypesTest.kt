package org.piramalswasthya.stoptb.repositories.tb

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.piramalswasthya.stoptb.database.room.dao.TbCaseSql
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache

class DiagnosticOrderTypesTest {

    private val diag = TBDiagnosticsCache(
        benId = 1L,
        xrayOrderId = "X1", xrayOrderStatus = "PENDING", errorMsgXray = "xray error",
        trueNatOrderId = "T1", trueNatOrderStatus = "COMPLETED", errorMsgTrueNat = "truenat error",
        rifOrderId = "R1", rifOrderStatus = "CLOSED", errorMsgRif = "rif error"
    )

    @Test
    fun apiOrderTypeSendsTrueNatAsMtb() {
        assertThat(DiagnosticOrderTypes.apiOrderType("SPUTUM_TRUENAT")).isEqualTo("MTB")
        assertThat(DiagnosticOrderTypes.apiOrderType("sputum_truenat")).isEqualTo("MTB")
        assertThat(DiagnosticOrderTypes.apiOrderType("XRAY_CHEST")).isEqualTo("XRAY_CHEST")
        assertThat(DiagnosticOrderTypes.apiOrderType("MDR_RIF")).isEqualTo("MDR_RIF")
    }

    @Test
    fun isRealOrderIdRejectsBlankAndPlaceholder() {
        assertThat(null.isRealOrderId()).isFalse()
        assertThat("".isRealOrderId()).isFalse()
        assertThat("   ".isRealOrderId()).isFalse()
        assertThat("N/A".isRealOrderId()).isFalse()
        assertThat("n/a".isRealOrderId()).isFalse()
        assertThat(" N/A ".isRealOrderId()).isFalse()
        assertThat("ORD-42".isRealOrderId()).isTrue()
    }

    @Test
    fun orderIdForPicksEachTypesField() {
        assertThat(diag.orderIdFor("XRAY_CHEST")).isEqualTo("X1")
        assertThat(diag.orderIdFor("SPUTUM_TRUENAT")).isEqualTo("T1")
        assertThat(diag.orderIdFor("MDR_RIF")).isEqualTo("R1")
        // Anything that is not X-ray or RIF is the TrueNat/MTB order.
        assertThat(diag.orderIdFor("MTB")).isEqualTo("T1")
    }

    @Test
    fun orderStatusAndErrorForPickEachTypesField() {
        assertThat(diag.orderStatusFor("xray_chest")).isEqualTo("PENDING")
        assertThat(diag.orderStatusFor("SPUTUM_TRUENAT")).isEqualTo("COMPLETED")
        assertThat(diag.orderStatusFor("MDR_RIF")).isEqualTo("CLOSED")
        assertThat(diag.orderErrorFor("XRAY_CHEST")).isEqualTo("xray error")
        assertThat(diag.orderErrorFor("SPUTUM_TRUENAT")).isEqualTo("truenat error")
        assertThat(diag.orderErrorFor("MDR_RIF")).isEqualTo("rif error")
    }

    @Test
    fun positiveNaatSetMatchesTheSqlList() {
        val sqlValues = TbCaseSql.POSITIVE_NAAT_VALUES.removeSurrounding("(", ")")
            .split(",").map { value -> value.trim().removeSurrounding("'") }.toSet()
        assertThat(TbCaseSql.POSITIVE_NAAT_RESULTS).isEqualTo(sqlValues)
    }

    @Test
    fun declineIsResentOnlyForAFailedDecline() {
        val failedDecline = org.piramalswasthya.stoptb.model.TBDiagnosticsCache(
            benId = 1L, isReferredForSputum = false, reasonForDenialSputum = "Patient refused", trueNatOrderStatus = "FAILED"
        )
        assertThat(failedDecline.declineToResendFor("SPUTUM_TRUENAT")).isEqualTo("Patient refused")
        assertThat(failedDecline.copy(trueNatOrderStatus = "CLOSED").declineToResendFor("SPUTUM_TRUENAT")).isNull()
        assertThat(failedDecline.copy(isReferredForSputum = true).declineToResendFor("SPUTUM_TRUENAT")).isNull()
        assertThat(failedDecline.declineToResendFor("XRAY_CHEST")).isNull()
        assertThat(failedDecline.declineToResendFor("MDR_RIF")).isNull()
    }
}
