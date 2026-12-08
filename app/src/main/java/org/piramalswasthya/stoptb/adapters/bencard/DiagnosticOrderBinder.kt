package org.piramalswasthya.stoptb.adapters.bencard

import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.CircularProgressDrawable
import com.google.android.material.R.attr.colorOnPrimary
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.BenListAdapter
import org.piramalswasthya.stoptb.adapters.BenListAdapter.Companion.ERROR_MSG_COLLAPSED_BODY_LENGTH
import org.piramalswasthya.stoptb.databinding.RvItemBenBinding
import org.piramalswasthya.stoptb.databinding.RvItemBenVitalActionBinding
import org.piramalswasthya.stoptb.helpers.DiagnosticResultLabels
import org.piramalswasthya.stoptb.model.BenBasicDomain
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.OrderAction

/**
 * Renders a card's diagnostic order block (buttons, status, pills, MTB strip, RIF block) from an
 * [OrderCardState]. The block is a ViewStub: only lists that show it build its ~40 views.
 */
class DiagnosticOrderBinder(
    private val card: RvItemBenBinding,
    /** Rebinds the card; called when the hub's order-creation window ends. */
    private val onHubWindowEnded: () -> Unit,
) {
    private val context get() = card.root.context

    /** Built on first use; [blockOrNull] is for resets, which have nothing to do before that. */
    val blockOrNull: RvItemBenVitalActionBinding?
        get() = card.vitalAction.binding as? RvItemBenVitalActionBinding

    val block: RvItemBenVitalActionBinding
        get() {
            if (!card.vitalAction.isInflated) card.vitalAction.viewStub?.inflate()
            return card.vitalAction.binding as RvItemBenVitalActionBinding
        }

    // Rebinds this card when an "Order being created" window ends, so it moves on to Retry
    // Referral even if no data changes. Posted on its own handler rather than the view, so it can
    // still be cancelled when the holder is rebound while detached.
    private val refreshHandler = Handler(Looper.getMainLooper())
    private var hubOrderRefresh: Runnable? = null

    fun cancelHubRefresh() {
        hubOrderRefresh?.let { refresh -> refreshHandler.removeCallbacks(refresh) }
        hubOrderRefresh = null
    }

    /** From the adapters' onViewRecycled: drops the pending refresh and stops spinners. */
    fun onRecycled() {
        cancelHubRefresh()
        blockOrNull?.apply {
            (ivOrderStatusPillIcon.drawable as? CircularProgressDrawable)?.stop()
            (ivRifOrderStatusPillIcon.drawable as? CircularProgressDrawable)?.stop()
            (btnVitalScreen.icon as? CircularProgressDrawable)?.stop()
        }
    }

    /** Per-bind reset so a recycled card shows nothing of the previous row's order. */
    fun resetForBind() {
        bindErrorMsg(null)
        blockOrNull?.hideExtras()
    }

    fun bind(item: BenBasicDomain, state: OrderCardState, clickListener: BenListAdapter.BenClickListener?) {
        val vital = block
        // A partial rebind can leave the hub window: drop a refresh the new state doesn't need.
        state.hubRefreshDelayMs?.let { delayMs -> scheduleHubOrderRefresh(delayMs) } ?: cancelHubRefresh()
        bindErrorMsg(state.errorMessage)

        if (state.managesSecondary) {
            val secondary = state.secondary
            if (secondary != null) setButton(vital.btnVitalScreenSecondary, secondary, item, clickListener)
            else vital.btnVitalScreenSecondary.visibility = View.GONE
        }
        setButton(vital.btnVitalScreen, state.primary, item, clickListener)
        vital.btnVitalScreen.setTextColor(ContextCompat.getColor(context, android.R.color.white))
        // The secondary button is only ever Not Conducted, which sets its own icon.
        if (vital.btnVitalScreenSecondary.visibility != View.VISIBLE) vital.btnVitalScreenSecondary.icon = null

        vital.tvOrderStatus.setTextOrHide(state.statusText?.let { text -> resolve(text) })
        vital.tvOrderID.setTextOrHide(state.orderIdText)

        vital.hideExtras()
        if (state.showScreeningNotUploaded) vital.tvScreeningNotUploaded.visibility = View.VISIBLE
        state.mainPill?.let { pill -> renderPill(pill, vital.mainPillViews()) }
        state.mtbStrip?.let { strip ->
            vital.llMtbSummaryStrip.visibility = View.VISIBLE
            vital.tvMtbSummaryText.text = withDeviceUpdateNote(
                context.getString(R.string.order_status_mtb_result, DiagnosticResultLabels.mtb(context, strip.storedResult)),
                strip.replacedByDevice
            )
            vital.btnViewMtbResult.setOnClickListener {
                clickListener?.onClickOrderAction(item, OrderAction.VIEW, DiagnosticOrderType.SPUTUM_TRUENAT)
            }
        }
        state.rif?.let { rif ->
            vital.viewRifDivider.visibility = View.VISIBLE
            renderRif(vital, rif, item, clickListener)
        }
    }

    private fun RvItemBenVitalActionBinding.hideExtras() {
        // A hidden spinner keeps animating until stopped.
        (ivOrderStatusPillIcon.drawable as? CircularProgressDrawable)?.stop()
        (ivRifOrderStatusPillIcon.drawable as? CircularProgressDrawable)?.stop()
        llOrderStatusPill.visibility = View.GONE
        tvLastCheckedCaption.visibility = View.GONE
        llPollingStoppedCaption.visibility = View.GONE
        llMtbSummaryStrip.visibility = View.GONE
        viewRifDivider.visibility = View.GONE
        llRifBlock.visibility = View.GONE
        tvScreeningNotUploaded.visibility = View.GONE
    }

    private fun renderRif(
        vital: RvItemBenVitalActionBinding,
        rif: RifBlockState,
        item: BenBasicDomain,
        clickListener: BenListAdapter.BenClickListener?,
    ) = with(vital) {
        llRifBlock.visibility = View.VISIBLE
        btnRifPrimary.visibility = View.GONE
        btnRifSecondary.visibility = View.GONE
        llRifSummaryStrip.visibility = View.GONE
        tvRifErrorMsg.visibility = View.GONE
        tvRifOrderStatus.visibility = View.GONE
        llRifOrderStatusPill.visibility = View.GONE
        tvRifLastCheckedCaption.visibility = View.GONE
        llRifPollingStoppedCaption.visibility = View.GONE
        btnRifPrimary.icon = null
        btnRifSecondary.icon = null

        rif.pill?.let { pill -> renderPill(pill, rifPillViews()) }
        rif.resultStrip?.let { strip ->
            llRifSummaryStrip.visibility = View.VISIBLE
            tvRifSummaryText.text = withDeviceUpdateNote(
                context.getString(R.string.order_status_rif_result, DiagnosticResultLabels.rif(context, strip.storedResult)),
                strip.replacedByDevice
            )
            btnViewRifResult.setOnClickListener {
                clickListener?.onClickOrderAction(item, OrderAction.VIEW_RIF, DiagnosticOrderType.MDR_RIF)
            }
        }
        rif.statusText?.let { text ->
            tvRifOrderStatus.visibility = View.VISIBLE
            tvRifOrderStatus.text = resolve(text)
        }
        rif.failure?.let { failure ->
            tvRifErrorMsg.visibility = View.VISIBLE
            tvRifErrorMsg.text = context.getString(R.string.order_status_rif_failed) +
                    (failure.detail?.let { detail -> " — $detail" } ?: "")
        }
        rif.primary?.let { spec -> setButton(btnRifPrimary, spec, item, clickListener) }
        rif.secondary?.let { spec -> setButton(btnRifSecondary, spec, item, clickListener) }
    }

    private fun setButton(
        button: MaterialButton,
        spec: OrderButtonSpec,
        item: BenBasicDomain,
        clickListener: BenListAdapter.BenClickListener?,
    ) {
        button.visibility = if (spec.visible) View.VISIBLE else View.GONE
        button.text = spec.labelRes?.let { labelRes -> context.getString(labelRes) }.orEmpty()
        button.backgroundTintList = ContextCompat.getColorStateList(context, spec.tintRes)
        button.isEnabled = spec.enabled
        button.alpha = spec.alpha
        (button.icon as? CircularProgressDrawable)?.stop()
        button.icon = if (spec.showSpinner) spinner(Color.WHITE)
        else spec.iconRes?.let { iconRes -> ContextCompat.getDrawable(context, iconRes) }
        if (spec.iconGravityEnd) button.iconGravity = MaterialButton.ICON_GRAVITY_END
        button.setOnClickListener { clickListener?.onClickOrderAction(item, spec.action, spec.orderType) }
    }

    private class PillViews(
        val container: View,
        val icon: ImageView,
        val text: TextView,
        val divider: View,
        val lastCheckedCaption: TextView,
        val pollingStoppedCaption: View,
        val messageTitle: TextView,
        val messageText: TextView,
    )

    private fun RvItemBenVitalActionBinding.mainPillViews() = PillViews(
        llOrderStatusPill, ivOrderStatusPillIcon, tvOrderStatusPillText, viewOrderStatusDivider,
        tvLastCheckedCaption, llPollingStoppedCaption, tvPollingStoppedCaptionTitle, tvPollingStoppedCaptionText
    )

    private fun RvItemBenVitalActionBinding.rifPillViews() = PillViews(
        llRifOrderStatusPill, ivRifOrderStatusPillIcon, tvRifOrderStatusPillText, viewRifOrderStatusDivider,
        tvRifLastCheckedCaption, llRifPollingStoppedCaption, tvRifPollingStoppedCaptionTitle, tvRifPollingStoppedCaptionText
    )

    private fun renderPill(pill: PillState, views: PillViews) {
        (views.icon.drawable as? CircularProgressDrawable)?.stop()
        when (pill) {
            PillState.Hidden -> {
                views.container.visibility = View.GONE
                renderCaption(PillCaption.NONE, views)
            }
            is PillState.Shown -> {
                views.container.visibility = View.VISIBLE
                if (pill.spinning) {
                    views.icon.setImageDrawable(spinner(ContextCompat.getColor(context, pill.tintRes)))
                    views.icon.imageTintList = null
                } else {
                    views.icon.setImageResource(pill.iconRes)
                    views.icon.imageTintList = ContextCompat.getColorStateList(context, pill.tintRes)
                }
                views.text.text = resolve(pill.text)
                views.text.setTextColor(ContextCompat.getColor(context, pill.textColorRes))
                renderCaption(pill.caption, views)
            }
        }
    }

    private fun renderCaption(caption: PillCaption, views: PillViews) {
        val showsLastChecked = caption == PillCaption.FEED_AUTO_UPDATE || caption == PillCaption.LAST_CHECKED
        val showsStopped = caption == PillCaption.HUB_DISCONNECTED || caption == PillCaption.POLLING_STOPPED
        views.divider.visibility = if (showsLastChecked) View.VISIBLE else View.GONE
        views.lastCheckedCaption.visibility = if (showsLastChecked) View.VISIBLE else View.GONE
        views.pollingStoppedCaption.visibility = if (showsStopped) View.VISIBLE else View.GONE
        when (caption) {
            PillCaption.FEED_AUTO_UPDATE ->
                views.lastCheckedCaption.text = context.getString(R.string.order_status_feed_auto_update)
            PillCaption.LAST_CHECKED -> views.lastCheckedCaption.text = context.getString(
                R.string.order_status_last_checked_caption, context.getString(R.string.order_status_few_seconds), 60
            )
            PillCaption.HUB_DISCONNECTED -> {
                views.messageTitle.text = context.getString(R.string.order_status_hub_disconnected_title)
                views.messageText.text = context.getString(R.string.order_status_hub_disconnected_desc)
            }
            PillCaption.POLLING_STOPPED -> {
                views.messageTitle.text = context.getString(R.string.order_status_polling_stopped_title)
                views.messageText.text = context.getString(R.string.order_status_polling_stopped_desc)
            }
            PillCaption.NONE -> Unit
        }
    }

    private fun scheduleHubOrderRefresh(delayMs: Long) {
        hubOrderRefresh?.let { refresh -> refreshHandler.removeCallbacks(refresh) }
        val refresh = Runnable {
            hubOrderRefresh = null
            onHubWindowEnded()
        }
        hubOrderRefresh = refresh
        refreshHandler.postDelayed(refresh, delayMs + 1_000L)
    }

    private fun spinner(color: Int) = CircularProgressDrawable(context).apply {
        setStyle(CircularProgressDrawable.DEFAULT)
        setColorSchemeColors(color)
        start()
    }

    private fun resolve(text: UiText): String =
        if (text.args.isEmpty()) context.getString(text.res) else context.getString(text.res, *text.args.toTypedArray())

    /** "MTB: MTB Detected · Updated by device" when a vendor result replaced the manual one. */
    private fun withDeviceUpdateNote(text: String, replaced: Boolean): String =
        if (replaced) context.getString(R.string.order_status_updated_by_device_suffix, text) else text

    private fun TextView.setTextOrHide(value: String?) {
        if (value.isNullOrEmpty()) {
            visibility = View.GONE
        } else {
            text = value
            visibility = View.VISIBLE
        }
    }

    private fun bindErrorMsg(text: String?) {
        if (text.isNullOrBlank()) {
            val vital = blockOrNull ?: return
            vital.tvErrorMsg.visibility = View.GONE
            vital.tvErrorMsg.movementMethod = null
            return
        }
        block.tvErrorMsg.visibility = View.VISIBLE
        block.tvErrorMsg.highlightColor = Color.TRANSPARENT
        block.tvErrorMsg.movementMethod = LinkMovementMethod.getInstance()
        renderErrorMsg(text, expanded = false)
    }

    private fun renderErrorMsg(text: String, expanded: Boolean) {
        val errorView = block.tvErrorMsg
        val prefix = context.getString(R.string.error_message)
        val onPrimaryColor = MaterialColors.getColor(card.root, colorOnPrimary, Color.WHITE)
        val isTruncated = !expanded && text.length > ERROR_MSG_COLLAPSED_BODY_LENGTH

        val builder = SpannableStringBuilder(prefix)
        builder.setSpan(StyleSpan(Typeface.BOLD), 0, prefix.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        builder.setSpan(ForegroundColorSpan(onPrimaryColor), 0, prefix.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)

        if (expanded) {
            errorView.maxLines = Int.MAX_VALUE
            builder.append(text)
        } else {
            errorView.maxLines = 2
            builder.append(if (isTruncated) text.take(ERROR_MSG_COLLAPSED_BODY_LENGTH).trimEnd() + "…" else text)
        }

        if (expanded || isTruncated) {
            builder.append(" ")
            val toggleStart = builder.length
            builder.append(context.getString(if (expanded) R.string.see_less else R.string.see_more))
            builder.setSpan(
                object : ClickableSpan() {
                    override fun onClick(widget: View) {
                        renderErrorMsg(text, expanded = !expanded)
                    }

                    override fun updateDrawState(ds: TextPaint) {
                        ds.color = onPrimaryColor
                        ds.isFakeBoldText = true
                        ds.isUnderlineText = false
                    }
                },
                toggleStart, builder.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        errorView.text = builder
    }
}
