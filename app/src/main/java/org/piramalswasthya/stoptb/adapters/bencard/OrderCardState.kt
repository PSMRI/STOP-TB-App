package org.piramalswasthya.stoptb.adapters.bencard

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.OrderAction

/** A string resource plus its format args, resolved by the binder. */
data class UiText(@StringRes val res: Int, val args: List<Any?> = emptyList())

/** One order button. A null [labelRes] renders as empty text. */
data class OrderButtonSpec(
    @StringRes val labelRes: Int?,
    @ColorRes val tintRes: Int,
    val action: OrderAction,
    val orderType: DiagnosticOrderType?,
    val visible: Boolean = true,
    val enabled: Boolean = true,
    val alpha: Float = 1.0f,
    @DrawableRes val iconRes: Int? = null,
    val showSpinner: Boolean = false,
    /** False leaves the button's icon gravity as it is. */
    val iconGravityEnd: Boolean = true,
)

/** What sits next to the status pill: last-checked caption or a "polling stopped" banner. */
enum class PillCaption { NONE, FEED_AUTO_UPDATE, LAST_CHECKED, HUB_DISCONNECTED, POLLING_STOPPED }

sealed interface PillState {
    data object Hidden : PillState

    data class Shown(
        @DrawableRes val iconRes: Int,
        @ColorRes val tintRes: Int,
        val spinning: Boolean,
        val text: UiText,
        @ColorRes val textColorRes: Int,
        val caption: PillCaption,
    ) : PillState
}

/** A result strip ("MTB: MTB Detected"); [storedResult] is mapped to the app's wording by the binder. */
data class ResultStrip(val storedResult: String?, val replacedByDevice: Boolean)

/** RIF part of the TrueNat card, shown only once MTB is Detected. Null fields stay hidden. */
data class RifBlockState(
    val pill: PillState? = null,
    val resultStrip: ResultStrip? = null,
    val statusText: UiText? = null,
    /** Non-null when the vendor reported the RIF test failed; the value is the optional error detail. */
    val failure: RifFailure? = null,
    val primary: OrderButtonSpec? = null,
    val secondary: OrderButtonSpec? = null,
)

data class RifFailure(val detail: String?)

/** Everything the diagnostic order block of a card shows. */
data class OrderCardState(
    val primary: OrderButtonSpec,
    /** False for lists whose secondary button this block does not manage (liquid culture). */
    val managesSecondary: Boolean,
    /** Not Conducted, or null when hidden. */
    val secondary: OrderButtonSpec? = null,
    val statusText: UiText? = null,
    val errorMessage: String? = null,
    val orderIdText: String? = null,
    /** Rebind the card after this delay, when the hub's order-creation window ends. */
    val hubRefreshDelayMs: Long? = null,
    /** Ask the screen to track an in-flight order push for [OrderButtonSpec.orderType] of [primary]. */
    val checkPushActive: Boolean = false,
    /** Null leaves the main pill as reset (hidden) without touching it. */
    val mainPill: PillState? = null,
    val mtbStrip: ResultStrip? = null,
    val rif: RifBlockState? = null,
)

/** The preference values the order block reads, read once per bind. */
data class OrderCardPrefs(
    val campModeEnabled: Boolean = false,
    val hubCreatesReferralOrders: Boolean = false,
    val campHubConnected: Boolean = false,
    val changesFeedActive: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val manualXrayResult: String? = null,
    val manualTrueNatResult: String? = null,
    val manualRifResult: String? = null,
) {
    /** Camp hub that creates the referral orders itself. */
    val hubCreatesOrders: Boolean get() = campModeEnabled && hubCreatesReferralOrders

    val hubDisconnected: Boolean get() = campModeEnabled && !campHubConnected

    companion object {
        val NONE = OrderCardPrefs()

        fun read(pref: PreferenceDao?, benId: Long, orderType: DiagnosticOrderType?): OrderCardPrefs {
            if (pref == null) return NONE
            val isTrueNat = orderType == DiagnosticOrderType.SPUTUM_TRUENAT
            return OrderCardPrefs(
                campModeEnabled = pref.isCampModeEnabled(),
                hubCreatesReferralOrders = pref.hubCreatesReferralOrders(),
                campHubConnected = pref.isCampHubConnected(),
                changesFeedActive = pref.isChangesFeedActive(),
                lastCheckedAt = orderType?.let { type -> pref.getLastCheckedTime(benId, type.wireValue) } ?: 0L,
                manualXrayResult = if (orderType == DiagnosticOrderType.XRAY_CHEST) {
                    pref.getManualEnteredResult(benId, DiagnosticOrderType.XRAY_CHEST.wireValue)
                } else null,
                manualTrueNatResult = if (isTrueNat) {
                    pref.getManualEnteredResult(benId, DiagnosticOrderType.SPUTUM_TRUENAT.wireValue)
                } else null,
                manualRifResult = if (isTrueNat) {
                    pref.getManualEnteredResult(benId, DiagnosticOrderType.MDR_RIF.wireValue)
                } else null,
            )
        }
    }
}
