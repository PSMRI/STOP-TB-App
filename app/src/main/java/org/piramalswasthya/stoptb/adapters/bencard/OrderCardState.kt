package org.piramalswasthya.stoptb.adapters.bencard

import android.os.SystemClock
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.OrderAction

/** A string resource plus its format args, resolved by the binder. An arg may itself be a [UiText]. */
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

/** What sits next to the status pill: last-checked caption or a "hub disconnected" banner. */
enum class PillCaption { NONE, FEED_AUTO_UPDATE, LAST_CHECKED, HUB_DISCONNECTED }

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
    /** Null leaves the main pill as reset (hidden) without touching it. */
    val mainPill: PillState? = null,
    val mtbStrip: ResultStrip? = null,
    val rif: RifBlockState? = null,
    /** "Screening not uploaded yet" note beside Retry Referral. */
    val showScreeningNotUploaded: Boolean = false,
)

/** The preference values the order block reads. */
data class OrderCardPrefs(
    val campModeEnabled: Boolean = false,
    val campHubConnected: Boolean = false,
    /** Wall-clock times the hub last came back / last dropped (0 = never). */
    val hubReconnectedAt: Long = 0L,
    val hubDisconnectedAt: Long = 0L,
    val changesFeedActive: Boolean = false,
    val lastCheckedAt: Long = 0L,
    val manualXrayResult: String? = null,
    val manualTrueNatResult: String? = null,
    val manualRifResult: String? = null,
) {
    val hubDisconnected: Boolean get() = campModeEnabled && !campHubConnected

    companion object {
        val NONE = OrderCardPrefs()

        // The camp/feed flags and "last checked" are the same for every card; reading them from
        // the encrypted preferences on every bind cost five decryptions per card. Re-read at most
        // once a second.
        private const val SHARED_TTL_MS = 1_000L
        @Volatile private var shared: OrderCardPrefs? = null
        @Volatile private var sharedReadAt = Long.MIN_VALUE
        @Volatile private var sharedHubVersion = -1

        private fun sharedPrefs(pref: PreferenceDao): OrderCardPrefs {
            val now = SystemClock.uptimeMillis()
            val cached = shared
            // A hub reconnect or drop changes the card's wait at once, so it skips the cache.
            val hubVersion = pref.campHubStateVersion
            if (cached != null && now - sharedReadAt < SHARED_TTL_MS && hubVersion == sharedHubVersion) return cached
            return OrderCardPrefs(
                campModeEnabled = pref.isCampModeEnabled(),
                campHubConnected = pref.isCampHubConnected(),
                hubReconnectedAt = pref.getCampHubReconnectedAt(),
                hubDisconnectedAt = pref.getCampHubDisconnectedAt(),
                changesFeedActive = pref.isChangesFeedActive(),
                lastCheckedAt = pref.getLastCheckedTime(0L, ""),
            ).also { fresh ->
                shared = fresh
                sharedReadAt = now
                sharedHubVersion = hubVersion
            }
        }

        /**
         * [diagnostics]: the card's row. A hand-entered result is only compared with a stored
         * result ("Updated by device"), so it is read only when the row holds one.
         */
        fun read(
            pref: PreferenceDao?,
            benId: Long,
            orderType: DiagnosticOrderType?,
            diagnostics: TbDiagnosticsCardFields?
        ): OrderCardPrefs {
            if (pref == null) return NONE
            val isTrueNat = orderType == DiagnosticOrderType.SPUTUM_TRUENAT
            fun manual(type: DiagnosticOrderType, stored: String?): String? =
                if (stored.isNullOrBlank()) null else pref.getManualEnteredResult(benId, type.wireValue)
            val sharedValues = sharedPrefs(pref)
            return sharedValues.copy(
                lastCheckedAt = if (orderType == null) 0L else sharedValues.lastCheckedAt,
                manualXrayResult = if (orderType == DiagnosticOrderType.XRAY_CHEST) {
                    manual(DiagnosticOrderType.XRAY_CHEST, diagnostics?.chestXRayResult)
                } else null,
                manualTrueNatResult = if (isTrueNat) manual(DiagnosticOrderType.SPUTUM_TRUENAT, diagnostics?.naatResult) else null,
                manualRifResult = if (isTrueNat) manual(DiagnosticOrderType.MDR_RIF, diagnostics?.trueNatRifResult) else null,
            )
        }
    }
}
