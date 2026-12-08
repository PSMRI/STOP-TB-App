package org.piramalswasthya.stoptb.ui.home_activity.all_ben

import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.OrderAction
import org.piramalswasthya.stoptb.repositories.tb.DiagnosticOrderTypes

/** Handles the order buttons of the referral list cards and shows the outcome of order actions. */
class DiagnosticOrderActions(
    private val fragment: Fragment,
    private val viewModel: AllBenViewModel,
    private val prefDao: PreferenceDao,
) {

    /**
     * [cxrRetestRequestId] is set only on the CXR Assessment list (-1 elsewhere): the quick form
     * removes that request's card once a result is saved (TBSuspectedQuickViewModel).
     */
    fun onOrderAction(
        benId: Long,
        action: OrderAction,
        orderType: DiagnosticOrderType?,
        cxrRetestRequestId: Long = -1L
    ) {
        val listSource = orderType?.let { type -> DiagnosticOrderTypes.listSourceFor(type) } ?: 7
        when (action) {
            OrderAction.COMPLETE, OrderAction.NOT_CONDUCTED ->
                navigateToQuickForm(
                    benId, viewOnly = false, referralType = listSource, manualEntryAction = action.name,
                    cxrRetestRequestId = cxrRetestRequestId
                )
            // Enter RIF Result opens the TrueNat form with MTB locked; RIF Not Conducted goes through NOT_CONDUCTED.
            OrderAction.COMPLETE_RIF ->
                navigateToQuickForm(benId, viewOnly = false, referralType = 7, manualEntryAction = OrderAction.COMPLETE.name)
            OrderAction.VIEW -> navigateToQuickForm(benId, viewOnly = true, referralType = listSource)
            OrderAction.VIEW_RIF -> navigateToQuickForm(benId, viewOnly = true, referralType = 7)
            OrderAction.ENTER_LC -> navigateToQuickForm(benId, viewOnly = false, referralType = 8)
            OrderAction.VIEW_LC -> navigateToQuickForm(benId, viewOnly = true, referralType = 8)
            OrderAction.REORDER -> viewModel.createNewOrder(benId, orderType ?: return, fragment.requireContext())
            OrderAction.RETRY_PUSH -> viewModel.retryTest(benId, orderType ?: return, fragment.requireContext())
            // A disabled button.
            OrderAction.NONE -> Unit
        }
    }

    /** Toast for a finished order action; Idle and Loading show nothing. */
    fun showResult(state: AllBenViewModel.OrderActionResult) {
        val message = when (state) {
            is AllBenViewModel.OrderActionResult.Idle, is AllBenViewModel.OrderActionResult.Loading -> return
            is AllBenViewModel.OrderActionResult.Success -> fragment.getString(state.messageRes)
            is AllBenViewModel.OrderActionResult.Error -> when {
                state.isNetworkFailure -> fragment.getString(
                    if (prefDao.isCampModeEnabled()) R.string.order_action_connect_camp_hub
                    else R.string.order_action_connect_network
                )
                state.messageRes != null && state.messageArg != null ->
                    fragment.getString(state.messageRes, state.messageArg)
                state.messageRes != null -> fragment.getString(state.messageRes)
                else -> state.detail.orEmpty()
            }
        }
        Toast.makeText(fragment.requireContext(), message, Toast.LENGTH_LONG).show()
        viewModel.resetOrderActionState()
    }

    /** A second tap would navigate again from the quick form and throw; only navigate from this list. */
    private fun navigateToQuickForm(
        benId: Long,
        viewOnly: Boolean,
        referralType: Int,
        manualEntryAction: String? = null,
        cxrRetestRequestId: Long = -1L
    ) {
        val navController = fragment.findNavController()
        if (navController.currentDestination?.id != R.id.allBenFragment) return
        navController.navigate(
            AllBenFragmentDirections.actionAllBenFragmentToTBSuspectedQuickFragment(
                benId = benId,
                viewOnly = viewOnly,
                referralType = referralType,
                manualEntryAction = manualEntryAction,
                cxrRetestRequestId = cxrRetestRequestId
            )
        )
    }
}
