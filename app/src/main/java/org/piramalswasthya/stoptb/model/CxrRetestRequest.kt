package org.piramalswasthya.stoptb.model

import androidx.annotation.StringRes
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.network.RetestRequestDto

/**
 * One row of the CXR Assessment list, kept in step with the changes feed's `cxrAssessment`
 * items (added / updated on upsert, removed on delete). Keyed by the request, not the
 * beneficiary: one beneficiary can have an X-ray and a NAAT request, and each is its own card.
 *
 * Column names carry a `retest` prefix because the list query selects them next to every
 * BEN_BASIC_CACHE column, and none may clash with those.
 */
@Entity(
    tableName = "CXR_RETEST_REQUEST",
    indices = [Index(value = ["retestBenId"])]
)
data class CxrRetestRequest(
    @PrimaryKey
    val retestRequestId: Long,
    val retestBenId: Long,
    /** As the server sent it (XRAY / NAAT); drives the card label. */
    val retestTestType: String,
    /** The app's [DiagnosticOrderType.wireValue] for "Create New Order". */
    val retestOrderType: String,
    /** ISO time the specialist asked for the retest; the list shows the newest first. */
    val retestRequestedAt: String? = null
)

/** A CXR Assessment list row: the beneficiary plus the request the card is for. */
data class CxrRetestListRow(
    @Embedded val ben: BenBasicCache,
    val retestRequestId: Long,
    val retestTestType: String,
    val retestOrderType: String
) {
    fun asBasicDomainModel(): BenBasicDomain = ben.asBasicDomainModel().copy(
        retestRequestId = retestRequestId,
        retestTestType = retestTestType,
        retestOrderType = retestOrderType
    )
}

object CxrRetest {

    /** Changes-feed type of these records (request `types` and each item's `type`). */
    const val FEED_TYPE = "cxrAssessment"

    /** Only these roles have the CXR Assessment card (STOP-891). */
    val ALLOWED_ROLES = setOf(AppRole.NURSE, AppRole.COUNSELING)

    fun isAllowed(roleManager: RoleManager): Boolean =
        ALLOWED_ROLES.any { roleManager.hasAssignedRole(it) }

    const val TEST_TYPE_XRAY = "XRAY"
    const val TEST_TYPE_NAAT = "NAAT"

    /**
     * The order "Create New Order" raises for a request. The server names the NAAT order `MTB`;
     * the app's create-order flow calls it SPUTUM_TRUENAT (and sends MTB itself). Falls back
     * to [testType] when [orderType] is missing or unknown; null when neither says.
     */
    fun orderTypeFor(orderType: String?, testType: String?): DiagnosticOrderType? {
        val order = orderType?.trim()?.uppercase().orEmpty()
        when (order) {
            "XRAY_CHEST" -> return DiagnosticOrderType.XRAY_CHEST
            "MTB", "SPUTUM_TRUENAT" -> return DiagnosticOrderType.SPUTUM_TRUENAT
        }
        return when (testType?.trim()?.uppercase()) {
            TEST_TYPE_XRAY -> DiagnosticOrderType.XRAY_CHEST
            TEST_TYPE_NAAT -> DiagnosticOrderType.SPUTUM_TRUENAT
            else -> null
        }
    }

    /**
     * The CXR Assessment list's source number (BenListAdapter.CXR_ASSESSMENT_SOURCE).
     * 12 is ATT Beneficiaries (BenListAdapter.ATT_BENEFICIARIES_SOURCE, release-2.5).
     */
    const val CXR_LIST_SOURCE = 13

    /** Digital Chest X-ray / TrueNat referral lists, whose order card the CXR card reuses. */
    const val XRAY_LIST_SOURCE = 6
    const val TRUENAT_LIST_SOURCE = 7

    /** The order is under way (or needs a retry): the referral list shows its actions, not "Create New Order". */
    private val ORDER_IN_PROGRESS = setOf(
        OrderStatus.PENDING, OrderStatus.MANUAL_ENTRY, OrderStatus.FAILED, OrderStatus.INVALID
    ).map { it.name }

    /**
     * Which list's order card a CXR Assessment card shows. Once the order of [orderType] is under
     * way (status [xrayOrderStatus] / [trueNatOrderStatus]), the card is exactly the X-ray (6) or
     * TrueNat (7) list's card: Enter Result, Not Conducted, Retry Referral, the status pill...
     * Otherwise (no order yet, or the earlier one completed / closed) it stays on the CXR card,
     * which offers "Create New Order".
     */
    fun orderCardSource(
        orderType: DiagnosticOrderType?,
        xrayOrderStatus: String?,
        trueNatOrderStatus: String?
    ): Int {
        val (listSource, status) = when (orderType) {
            DiagnosticOrderType.XRAY_CHEST -> XRAY_LIST_SOURCE to xrayOrderStatus
            DiagnosticOrderType.SPUTUM_TRUENAT -> TRUENAT_LIST_SOURCE to trueNatOrderStatus
            else -> return CXR_LIST_SOURCE
        }
        return if (status?.trim()?.uppercase() in ORDER_IN_PROGRESS) listSource else CXR_LIST_SOURCE
    }

    /** One card's "Create New Order" in flight: a beneficiary can have an X-ray and a NAAT card. */
    fun newOrderKey(benId: Long, orderType: DiagnosticOrderType): String = "$benId:${orderType.wireValue}"

    /**
     * "Recommended for X-ray" / "Recommended for True-NAAT" for a card, from [testType] (the
     * order type only when the test type says nothing); null shows no label.
     */
    @StringRes
    fun recommendationLabelRes(testType: String?, orderType: String?): Int? =
        when (orderTypeFor(orderType = null, testType = testType) ?: orderTypeFor(orderType, testType = null)) {
            DiagnosticOrderType.XRAY_CHEST -> R.string.cxr_recommended_xray
            DiagnosticOrderType.SPUTUM_TRUENAT -> R.string.cxr_recommended_truenat
            else -> null
        }

    /**
     * The row stored for [dto], or null when it can't be used: no request id, no beneficiary,
     * or no order type the app can raise.
     */
    fun toEntity(dto: RetestRequestDto): CxrRetestRequest? {
        val requestId = dto.retestRequestId ?: return null
        val benId = dto.beneficiaryId?.takeIf { it > 0 } ?: return null
        val type = orderTypeFor(dto.orderType, dto.testType) ?: return null
        val testType = dto.testType?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
            ?: if (type == DiagnosticOrderType.XRAY_CHEST) TEST_TYPE_XRAY else TEST_TYPE_NAAT
        return CxrRetestRequest(
            retestRequestId = requestId,
            retestBenId = benId,
            retestTestType = testType,
            retestOrderType = type.wireValue,
            retestRequestedAt = dto.requestedAt
        )
    }
}
