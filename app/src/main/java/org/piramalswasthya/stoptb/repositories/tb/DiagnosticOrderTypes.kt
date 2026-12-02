package org.piramalswasthya.stoptb.repositories.tb

import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache

/**
 * One place for "which order type is this and which TB_DIAGNOSTICS fields belong to it".
 *
 * Local code uses the wire values of [DiagnosticOrderType] (XRAY_CHEST, SPUTUM_TRUENAT, MDR_RIF).
 * The server calls the TrueNat order MTB; RIF is a result of the MTB order, not an order of its own.
 */
object DiagnosticOrderTypes {
    const val XRAY = "XRAY_CHEST"
    const val TRUENAT = "SPUTUM_TRUENAT"
    const val RIF = "MDR_RIF"
    const val API_MTB = "MTB"

    /** Order type as the backend expects it in order/push. */
    fun apiOrderType(testType: String): String =
        if (testType.equals(TRUENAT, ignoreCase = true)) API_MTB else testType

    fun isXray(testType: String?): Boolean = testType.equals(XRAY, ignoreCase = true)

    fun isRif(testType: String?): Boolean = testType.equals(RIF, ignoreCase = true)

    /** AllBen list source for each card: 6 = X-ray, 7 = TrueNat. */
    fun listSourceFor(orderType: DiagnosticOrderType): Int =
        if (orderType == DiagnosticOrderType.XRAY_CHEST) 6 else 7
}

/** A real server order id: not null, blank or the "N/A" placeholder. */
fun String?.isRealOrderId(): Boolean =
    !isNullOrBlank() && !trim().equals("N/A", ignoreCase = true)

/** Order id stored for [testType] (anything not X-ray or RIF is the TrueNat/MTB order). */
fun TBDiagnosticsCache.orderIdFor(testType: String): String? = when {
    DiagnosticOrderTypes.isXray(testType) -> xrayOrderId
    DiagnosticOrderTypes.isRif(testType) -> rifOrderId
    else -> trueNatOrderId
}

/** Order status stored for [testType]. */
fun TBDiagnosticsCache.orderStatusFor(testType: String): String? = when {
    DiagnosticOrderTypes.isXray(testType) -> xrayOrderStatus
    DiagnosticOrderTypes.isRif(testType) -> rifOrderStatus
    else -> trueNatOrderStatus
}

/** Error message stored for [testType]. */
fun TBDiagnosticsCache.orderErrorFor(testType: String): String? = when {
    DiagnosticOrderTypes.isXray(testType) -> errorMsgXray
    DiagnosticOrderTypes.isRif(testType) -> errorMsgRif
    else -> errorMsgTrueNat
}
