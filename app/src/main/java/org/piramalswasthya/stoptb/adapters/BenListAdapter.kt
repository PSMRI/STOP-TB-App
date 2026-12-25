package org.piramalswasthya.stoptb.adapters

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.piramalswasthya.stoptb.BuildConfig
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.bencard.DiagnosticOrderBinder
import org.piramalswasthya.stoptb.adapters.bencard.OrderButtonResolver
import org.piramalswasthya.stoptb.adapters.bencard.OrderCardInput
import org.piramalswasthya.stoptb.adapters.bencard.OrderCardPrefs
import org.piramalswasthya.stoptb.adapters.bencard.RecentScreeningUploads
import org.piramalswasthya.stoptb.adapters.bencard.isMissingOrderId
import org.piramalswasthya.stoptb.configuration.TBScreeningDataset
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.databinding.RvItemBenAddSpouseBinding
import org.piramalswasthya.stoptb.databinding.RvItemBenBinding
import org.piramalswasthya.stoptb.databinding.RvItemBenClassicDetailsBinding
import org.piramalswasthya.stoptb.databinding.RvItemBenVitalActionBinding
import org.piramalswasthya.stoptb.helpers.DiagnosticResultLabels
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.helpers.getDateFromLong
import org.piramalswasthya.stoptb.helpers.getPatientTypeByAge
import org.piramalswasthya.stoptb.model.AppRole
import org.piramalswasthya.stoptb.model.BenBasicDomain
import org.piramalswasthya.stoptb.model.CxrRetest
import org.piramalswasthya.stoptb.model.DiagnosticOrderType
import org.piramalswasthya.stoptb.model.ExamineDenominatorRule
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.model.OrderAction
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.TbDiagnosticsCardFields
import org.piramalswasthya.stoptb.model.TbScreeningSymptoms
import org.piramalswasthya.stoptb.ui.TbDiagnosticsSnapshot
import org.piramalswasthya.stoptb.ui.setSyncStateForBen

class BenListAdapter(
    private val clickListener: BenClickListener? = null,
    private val showBeneficiaries: Boolean = false,
    private val showRegistrationDate: Boolean = false,
    private val showSyncIcon: Boolean = false,
    private val showAbha: Boolean = false,
    private val showCall: Boolean = false,
    private val isSoftDeleteEnabled: Boolean = false,
    private val pref: PreferenceDao? = null,
    private val context: FragmentActivity,
    private val role: Int? = null,
    private val roleManager: RoleManager? = null,
    private val showActionButtons: Boolean = true,
    private val showResultButton: Boolean = false,
    private val showAnthropometryButton: Boolean = false,
    private val showExamineButton: Boolean = true,
    private val showScreeningStatus: Boolean = false,
    private val showContactTracingForms: Boolean = false,
    private val showAddMemberButton: Boolean = false,
    private val showRedesignedCard: Boolean = false,
) : ListAdapter<BenBasicDomain, BenListAdapter.BenViewHolder>(BenDiffUtilCallBack) {

    companion object {
        /** AllBenFragment `source` for the Vulnerable Population / TPT-Eligible Groups list (STOP-771). */
        const val VULNERABLE_POPULATION_SOURCE = 11

        /** AllBenFragment `source` for the CXR Assessment list (re-review / re-test requests, STOP-891). */
        const val CXR_ASSESSMENT_SOURCE = CxrRetest.CXR_LIST_SOURCE

        /** AllBenFragment `source` for the ATT Beneficiaries list (currently taking anti-TB drugs). */
        const val ATT_BENEFICIARIES_SOURCE = 12

        /** Filter value for Tribal-NPVTG / Tribal-PVTG; matches the 'TRIBAL' literal in BenDao's source 11 clause. */
        const val VULNERABILITY_TRIBAL_CODE = "TRIBAL"

        // Approximate number of message characters shown before truncation and "See more" is appended.
        const val ERROR_MSG_COLLAPSED_BODY_LENGTH = 30

        fun compactAge(age: String): String {
            val years = Regex("\\d+\\s+Years?", RegexOption.IGNORE_CASE).find(age)
            val months = Regex("\\d+\\s+Months?", RegexOption.IGNORE_CASE).find(age)
            val days = Regex("\\d+\\s+Days?", RegexOption.IGNORE_CASE).find(age)
            return years?.value ?: months?.value ?: days?.value ?: age
        }

        fun normalizedName(name: String): String =
            name.trim().replace(Regex("\\s+"), " ").lowercase(java.util.Locale.ROOT)

        fun Context.formatScreeningResult(value: String?): String {
            val displayValue = value?.trim()?.takeUnless {
                it.isEmpty() || it.equals("N/A", ignoreCase = true)
            }
            return if (displayValue == null) {
                getString(R.string.ben_card_result_title)
            } else {
                getString(R.string.ben_card_result, displayValue)
            }
        }
    }

    object BenDiffUtilCallBack : DiffUtil.ItemCallback<BenBasicDomain>() {
        // retestRequestId is null outside the CXR Assessment list, where one beneficiary can
        // have two cards (an X-ray and a NAAT request).
        override fun areItemsTheSame(
            oldItem: BenBasicDomain, newItem: BenBasicDomain
        ) = oldItem.benId == newItem.benId && oldItem.retestRequestId == newItem.retestRequestId

        override fun areContentsTheSame(
            oldItem: BenBasicDomain, newItem: BenBasicDomain
        ) = oldItem == newItem
    }

    class BenViewHolder private constructor(private val binding: RvItemBenBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val orderBinder = DiagnosticOrderBinder(binding) {
            val position = bindingAdapterPosition
            if (position != RecyclerView.NO_POSITION) bindingAdapter?.notifyItemChanged(position)
        }

        // The diagnostic order block is a ViewStub owned by [orderBinder].
        private val vitalOrNull: RvItemBenVitalActionBinding?
            get() = orderBinder.blockOrNull
        private val vital: RvItemBenVitalActionBinding
            get() = orderBinder.block
        private val addSpouseOrNull: RvItemBenAddSpouseBinding?
            get() = binding.addSpouseStub.binding as? RvItemBenAddSpouseBinding

        /** Called from the adapters' onViewRecycled: drops the pending refresh and stops spinners. */
        fun onRecycled() = orderBinder.onRecycled()

        companion object {
            fun from(parent: ViewGroup): BenViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemBenBinding.inflate(layoutInflater, parent, false)
                return BenViewHolder(binding)
            }
        }

        /**
         * Clinical Assessment list only. A completed result stays as-is. When that test was
         * not conducted, show the same reason text the Digital Chest X-ray and TrueNat lists use.
         */
        private fun clinicalResultOrNotConductedReason(
            source: Int,
            result: String?,
            notConductedReason: String,
            fallbackReason: String,
            formatResult: (String?) -> String
        ): String {
            if (source != 10 || !result.isNullOrBlank()) return formatResult(result)
            val reason = notConductedReason.ifBlank { fallbackReason }.trim()
            if (reason.isEmpty()) return formatResult(result)
            return binding.root.context.getString(R.string.ben_card_result, reason)
        }

        private fun bindOrderBlock(
            item: BenBasicDomain,
            source: Int,
            tbDiag: TbDiagnosticsCardFields?,
            tbDiagnosticsLoaded: Boolean,
            pref: PreferenceDao?,
            roleManager: RoleManager?,
            retryingBenIds: Collection<Long>,
            clickListener: BenClickListener?,
            creatingOrderKeys: Collection<String> = emptyList()
        ) {
            // CXR Assessment (STOP-891): once this card's new order is under way, the card is drawn
            // as the Digital Chest X-ray (6) / TrueNat (7) list draws it, so it gets the same Enter
            // Result / Not Conducted / Retry Referral flow. Until then it offers Create New Order.
            val isCxr = source == CXR_ASSESSMENT_SOURCE
            val cxrOrderType = if (isCxr) CxrRetest.orderTypeFor(item.retestOrderType, item.retestTestType) else null
            val orderSource = if (isCxr) {
                CxrRetest.orderCardSource(cxrOrderType, tbDiag?.xrayOrderStatus, tbDiag?.trueNatOrderStatus)
            } else source
            val orderType = when (orderSource) {
                OrderButtonResolver.SOURCE_XRAY -> DiagnosticOrderType.XRAY_CHEST
                OrderButtonResolver.SOURCE_TRUENAT -> DiagnosticOrderType.SPUTUM_TRUENAT
                else -> null
            }
            // A CXR beneficiary can have an X-ray and a NAAT card: Create New Order spins per card
            // (benId + order type), so tapping one doesn't spin both.
            val retryInFlight = if (isCxr && orderSource == CXR_ASSESSMENT_SOURCE) {
                cxrOrderType?.let { type -> CxrRetest.newOrderKey(item.benId, type) in creatingOrderKeys } == true
            } else {
                retryingBenIds.contains(item.benId)
            }
            val state = OrderButtonResolver.resolve(
                OrderCardInput(
                    source = orderSource,
                    diagnostics = tbDiag,
                    diagnosticsLoaded = tbDiagnosticsLoaded,
                    prefs = OrderCardPrefs.read(pref, item.benId, orderType, tbDiag),
                    canActOnReferral = roleManager?.privilegesUnion()?.canActOnReferral == true,
                    retryInFlight = retryInFlight,
                    screeningUploadedAt = RecentScreeningUploads.uploadedAt(item.benId, pref),
                    showOrderIds = BuildConfig.FLAVOR.contains("uat", ignoreCase = true),
                    cxrOrderType = cxrOrderType,
                )
            )
            orderBinder.bind(item, state, clickListener)
        }

        /**
         * Re-renders only the diagnostic order block, for a change that touches nothing else on
         * the card (a retry starting/ending, or an order row when the card shows no screening
         * tiles). Returns false when that is not enough and the card needs a full bind.
         */
        fun rebindOrderBlockOnly(
            item: BenBasicDomain,
            source: Int,
            tbDiagnosticsByBenId: Map<Long, TbDiagnosticsCardFields>,
            tbDiagnosticsLoaded: Boolean,
            diagnosticsChanged: Boolean,
            showScreeningStatus: Boolean,
            showResultButton: Boolean,
            pref: PreferenceDao?,
            roleManager: RoleManager?,
            retryingBenIds: Collection<Long>,
            clickListener: BenClickListener?,
            creatingOrderKeys: Collection<String> = emptyList()
        ): Boolean {
            if (!showResultButton || vitalOrNull?.btnVitalScreen?.visibility != View.VISIBLE) return false
            // The screening tiles show diagnostics too.
            if (diagnosticsChanged && (showScreeningStatus || item.isNonHH)) return false
            bindOrderBlock(
                item, source, tbDiagnosticsByBenId[item.benId], tbDiagnosticsLoaded,
                pref, roleManager, retryingBenIds, clickListener, creatingOrderKeys
            )
            return true
        }

        fun bind(
            item: BenBasicDomain,
            clickListener: BenClickListener?,
            showAbha: Boolean,
            showSyncIcon: Boolean,
            showRegistrationDate: Boolean,
            showBeneficiaries: Boolean, role: Int?,
            showCall: Boolean,
            isSoftDeleteEnabled: Boolean,
            pref: PreferenceDao?,
            context: FragmentActivity,
            benIdList: Collection<Long>,
            tbScreeningBenIds: Collection<Long> = emptyList(),
            generalOpdBenIds: Collection<Long> = emptyList(),
            anthropometryBenIds: Collection<Long> = emptyList(),
            unsyncedVitalBenIds: Collection<Long> = emptyList(),
            unsyncedTbScreeningBenIds: Collection<Long> = emptyList(),
            unsyncedGeneralOpdBenIds: Collection<Long> = emptyList(),
            syncingVitalBenIds: Collection<Long> = emptyList(),
            syncingTbScreeningBenIds: Collection<Long> = emptyList(),
            syncingGeneralOpdBenIds: Collection<Long> = emptyList(),
            tbSuspectedBenIds: Collection<Long> = emptyList(),
            contactFollowUpDoneBenIds: Collection<Long> = emptyList(),
            tptFollowUpDoneBenIds: Collection<Long> = emptyList(),
            tptEligibleBenIds: Collection<Long> = emptyList(),
            childCountMap: Map<Long, Int> = emptyMap(),
            tptRegistrationDoneBenIds: Collection<Long> = emptyList(),
            showActionButtons: Boolean = true,
            showResultButton: Boolean = false,
            showAnthropometryButton: Boolean = false,
            showExamineButton: Boolean = true,
            showScreeningStatus: Boolean = false,   // NEW
            tbDiagnosticsByBenId: Map<Long, TbDiagnosticsCardFields> = emptyMap(),
            // False until the decoration flow has delivered its first emission. The map
            // above starts empty, so without this a null row is indistinguishable from
            // "this beneficiary has no order" - see the loading guards below.
            tbDiagnosticsLoaded: Boolean = false,
            tbScreeningMap: Map<Long, TbScreeningSymptoms> = emptyMap(),
            source: Int = 0,
            retryingBenIds: Collection<Long> = emptyList(),
            /** CXR Assessment "Create New Order" taps in flight ([CxrRetest.newOrderKey]). */
            creatingOrderKeys: Collection<String> = emptyList(),
            showContactTracingForms: Boolean = false,
            roleManager: RoleManager? = null,
            showRedesignedCard: Boolean = false,
            householdMemberCountMap: Map<Long, Int> = emptyMap(),
            householdHeadNameMap: Map<Long, String> = emptyMap(),
            showAddMemberButton: Boolean = false,
            showVillageName: Boolean = false,
            tbSuspectedList: List<TBSuspectedCache> = emptyList()
        ) {
            orderBinder.cancelHubRefresh()
            // CXR Assessment list only: what this card's request asks for. Other rows carry no
            // test type, so the label stays gone (and is reset on recycled views).
            val recommendationLabelRes = if (source == CXR_ASSESSMENT_SOURCE) {
                CxrRetest.recommendationLabelRes(item.retestTestType, item.retestOrderType)
            } else null
            binding.tvRecommendationLabel.visibility = if (recommendationLabelRes != null) View.VISIBLE else View.GONE
            if (recommendationLabelRes != null) binding.tvRecommendationLabel.setText(recommendationLabelRes)
            binding.btnAbha.visibility = View.VISIBLE
            if (!showSyncIcon) item.syncState = null
            binding.ben = item
            binding.clickListener = clickListener
            binding.showAbha = showAbha
            binding.showActionButtons = showActionButtons
            binding.showAddMemberButton = showAddMemberButton
            binding.showRegistrationDate = showRegistrationDate
            binding.hasAbha = !item.abhaId.isNullOrEmpty()
            binding.role = role

            val canCallBeneficiary = showCall && item.hasCallableMobileNo &&
                    !item.isDeath && !item.isDeactivate
            binding.tvRedesignMobileLabel.apply {
                val callIcon = if (canCallBeneficiary) {
                    ContextCompat.getDrawable(context, R.drawable.ic_call_icon)?.mutate()?.apply {
                        setTint(ContextCompat.getColor(context, android.R.color.white))
                        val iconSize = (16 * context.resources.displayMetrics.density).toInt()
                        setBounds(0, 0, iconSize, iconSize)
                    }
                } else {
                    null
                }
                setCompoundDrawablesRelative(null, null, callIcon, null)
                setOnClickListener(
                    if (canCallBeneficiary) View.OnClickListener {
                        clickListener?.onClickedForCall(item)
                    } else {
                        null
                    }
                )
            }

            val isMatched = benIdList.contains(item.benId)
            binding.isMatched = isMatched
            val hasTbScreening = tbScreeningBenIds.contains(item.benId)
            val hasGeneralOpd = generalOpdBenIds.contains(item.benId)
            val hasAnthropometry = anthropometryBenIds.contains(item.benId)
            val hasUnsyncedVital = unsyncedVitalBenIds.contains(item.benId)
            val hasUnsyncedTbScreening = unsyncedTbScreeningBenIds.contains(item.benId)
            val hasUnsyncedGeneralOpd = unsyncedGeneralOpdBenIds.contains(item.benId)
            val hasSyncingVital = syncingVitalBenIds.contains(item.benId)
            val hasSyncingTbScreening = syncingTbScreeningBenIds.contains(item.benId)
            val hasSyncingGeneralOpd = syncingGeneralOpdBenIds.contains(item.benId)
            val hasDiagnosis = tbSuspectedBenIds.contains(item.benId)
            val hasContactFollowUpDone = contactFollowUpDoneBenIds.contains(item.benId)
            val hasTptFollowUpDone = tptFollowUpDoneBenIds.contains(item.benId)
            val hasTptRegistrationDone = tptRegistrationDoneBenIds.contains(item.benId)
            val isTptEligible = tptEligibleBenIds.contains(item.benId)
            binding.isGeneralOpdDone = hasGeneralOpd
            binding.isAnthropometryDone = hasAnthropometry

            val isNonHH = item.isNonHH
            val isHeadOfFamily = if (isNonHH) false else item.relToHeadId == 19
            val householdHeadName = householdHeadNameMap[item.hhId]
                ?.trim()
                ?.takeUnless { it.isBlank() }
                ?: item.familyHeadName
            val hasFamilyHeadName = !isNonHH && householdHeadName.isNotBlank() && householdHeadName != "Not Available"
            binding.tvAgeGender.visibility = if (showRedesignedCard) View.VISIBLE else View.GONE
            binding.tvAgeGender.text = "${item.gender.replaceFirstChar { it.titlecase() }} | ${compactAge(item.age)}"
            binding.llRedesignedDetails.visibility = if (showRedesignedCard) View.VISIBLE else View.GONE
            binding.ncdHofName.visibility = if (showRedesignedCard) View.GONE else View.VISIBLE
            // The classic details are a ViewStub: built only for lists using the classic card. The
            // variables reach it at executePendingBindings() below.
            if (!showRedesignedCard && !binding.classicDetails.isInflated) {
                binding.classicDetails.viewStub?.inflate()
            }
            binding.classicDetails.root?.visibility = if (showRedesignedCard) View.GONE else View.VISIBLE
            val classicDetails = binding.classicDetails.binding as? RvItemBenClassicDetailsBinding
            classicDetails?.registrationDate?.visibility =
                if (showRegistrationDate) View.VISIBLE else View.INVISIBLE
            binding.detailsDivider.visibility = if (showRedesignedCard) View.GONE else View.VISIBLE
            if (showRedesignedCard) {
                val fatherName = item.fatherName
                    ?.trim()
                    ?.takeUnless { it.isBlank() || it.equals("Not Available", ignoreCase = true) }
                val showSeparateFatherName = hasFamilyHeadName &&
                        !isHeadOfFamily &&
                        fatherName != null &&
                        normalizedName(householdHeadName) != normalizedName(fatherName)
                val relation = when {
                    isHeadOfFamily -> null
                    hasFamilyHeadName -> binding.root.context.getString(R.string.hof) to householdHeadName
                    !item.spouseName.isNullOrBlank() && item.spouseName != "Not Available" ->
                        binding.root.context.getString(R.string.tv_spouse_name_ph) to item.spouseName
                    else -> binding.root.context.getString(R.string.tv_father_name_ph) to
                        (item.fatherName?.takeIf { it.isNotBlank() } ?: "N/A")
                }
                binding.llRedesignRelation.visibility = if (relation == null) View.GONE else View.VISIBLE
                binding.tvRedesignRelationLabel.text = relation?.first
                binding.tvRedesignRelationValue.text = relation?.second
                binding.llRedesignFatherName.visibility = if (showSeparateFatherName) View.VISIBLE else View.GONE
                binding.tvRedesignFatherName.text = fatherName
                binding.tvRedesignRegistrationDate.text = item.regDate
                binding.llRedesignFamilyMembers.visibility = if (isNonHH) View.GONE else View.VISIBLE
                binding.tvRedesignFamilyMembers.text = (
                    householdMemberCountMap[item.hhId] ?: if (isNonHH) 1 else 0
                ).toString()
                binding.tvRedesignBeneficiaryId.text = item.benId.toString()
                binding.tvRedesignNikshayId.text = item.nikshayIdDisplay
                binding.tvRedesignMobileNumber.text = if (item.isPlaceholderMobileNo) "N/A" else item.mobileNoDisplay
                binding.llRedesignVillage.visibility = if (showVillageName) View.VISIBLE else View.GONE
                if (showVillageName) {
                    binding.tvRedesignVillageName.text = item.villageName?.takeIf { it.isNotBlank() } ?: "N/A"
                }
            }
            classicDetails?.HOF?.visibility = View.GONE
            if (isNonHH) {
                binding.ivIsHead.visibility = View.VISIBLE
                binding.ivIsHead.setImageResource(R.drawable.icon_non_household)
                binding.ivIsHead.imageTintList = null
            } else {
                binding.ivIsHead.setImageResource(R.drawable.ic_icon_head_of_family)
                binding.ivIsHead.imageTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(binding.root.context, android.R.color.white)
                )
                binding.ivIsHead.visibility = if (isHeadOfFamily) View.VISIBLE else View.GONE
            }
            binding.head.visibility = if (isHeadOfFamily) View.VISIBLE else View.GONE
            binding.ncdHofName.visibility = if (!showRedesignedCard && !isHeadOfFamily && hasFamilyHeadName) {
                View.VISIBLE
            } else {
                View.GONE
            }
            if (showResultButton && !item.isDeath && !item.isDeactivate) {
                vital.btnVitalScreen.visibility = View.VISIBLE
            } else {
                vitalOrNull?.btnVitalScreen?.visibility = View.GONE
            }
            // Reset per bind to prevent recycled views from showing a previous row's order block.
            orderBinder.resetForBind()

            binding.btnGeneralOpd.visibility = View.GONE
            binding.llGeneralOpdRow.visibility = View.GONE
            binding.llGeneralOpdAction.visibility = View.GONE

            binding.btnAnthropometry.visibility = View.GONE
            binding.llAnthropometryAction.visibility = View.GONE

            // Screening status infographic (Symptoms / X-Ray / TruNat) — Title → Icon → Status
            if (showScreeningStatus || item.isNonHH) {
                binding.detailsDivider.visibility = if (showRedesignedCard) View.VISIBLE else View.GONE
                binding.tvScreeningSectionTitle.visibility = View.GONE
                binding.llScreeningStatus.visibility = View.VISIBLE

                val tbDiagForStatus = tbDiagnosticsByBenId[item.benId]

                // 1. TB Symptoms
                val tbScreeningCache = tbScreeningMap[item.benId]
                val isPresumptive = TBScreeningDataset.TbScreeningUtils.isPresumptive(tbScreeningCache)

                binding.ivSymptoms.setImageResource(
                    if (hasTbScreening || tbScreeningCache != null) R.drawable.circle_check
                    else R.drawable.circle_uncheck
                )

                val context = binding.root.context

                val symptomsResultText = when (isPresumptive) {
                    true -> context.getString(R.string.screening_presumptive)
                    false -> context.getString(R.string.screening_asymptomatic)
                    null -> ""
                }

                binding.tvSymptomsResult.text = context.formatScreeningResult(symptomsResultText)
                binding.tvSymptomsResult.visibility =
                    if (showRedesignedCard) View.VISIBLE else View.GONE


                // 2. Chest X-Ray
                val xrayResult = tbDiagForStatus?.chestXRayResult
                val isPregnantFemale = item.gender.equals(Gender.FEMALE.name, ignoreCase = true) &&
                        item.reproductiveStatusId == 1
                val isNegativeXray = xrayResult?.contains("negative", ignoreCase = true) == true ||
                        xrayResult.equals("Normal", ignoreCase = true)

                binding.llXrayTile.visibility = if (isPregnantFemale) View.GONE else View.VISIBLE
                // Symptomatic beneficiaries get TrueNat whatever the X-ray result, so a Normal X-ray hides the
                // TrueNat tile only for an asymptomatic, unreferred beneficiary with no MTB order or result.
                val hasTrueNat = isPresumptive == true || isPregnantFemale ||
                        tbDiagForStatus?.isReferredForSputum == true ||
                        !tbDiagForStatus?.trueNatOrderId.isMissingOrderId() ||
                        !tbDiagForStatus?.trueNatOrderStatus.isNullOrBlank() ||
                        !tbDiagForStatus?.naatResult.isNullOrBlank()
                binding.llTruenatTile.visibility = if (isNegativeXray && !hasTrueNat) View.GONE else View.VISIBLE

                binding.llScreeningStatus.weightSum = listOf(
                    true, // TB Symptoms tile is always visible
                    !isPregnantFemale,
                    // Must match the TrueNat tile's visibility above, or a shown tile gets no width.
                    !isNegativeXray || hasTrueNat
                ).count { it }.toFloat()
                binding.ivXray.setImageResource(
                    if (!xrayResult.isNullOrBlank()) R.drawable.circle_check else R.drawable.circle_uncheck
                )
                val suspectedForStatus = tbSuspectedList.find { it.benId == item.benId }

                binding.tvXrayResult.text = clinicalResultOrNotConductedReason(
                    source = source,
                    result = xrayResult,
                    notConductedReason = OrderButtonResolver.formatDenialReason(
                        tbDiagForStatus?.reasonNotConductedChestXray,
                        tbDiagForStatus?.reasonNotConductedChestXrayOther
                    ),
                    fallbackReason = OrderButtonResolver.formatDenialReason(
                        tbDiagForStatus?.reasonForDenialChestXray,
                        tbDiagForStatus?.reasonForDenialChestXrayOther
                    ).ifBlank { suspectedForStatus?.reasonForRefusalXray.orEmpty() },
                    formatResult = {
                        context.formatScreeningResult(DiagnosticResultLabels.xray(context, it) ?: it)
                    }
                )
                binding.tvXrayResult.visibility = if (showRedesignedCard) View.VISIBLE else View.GONE

                // 3. TrueNat
                val truenatResult = tbDiagForStatus?.naatResult
                binding.ivTruenat.setImageResource(
                    if (!truenatResult.isNullOrBlank()) R.drawable.circle_check else R.drawable.circle_uncheck
                )
                binding.tvTruenatResult.text = clinicalResultOrNotConductedReason(
                    source = source,
                    result = truenatResult,
                    notConductedReason = OrderButtonResolver.formatDenialReason(
                        tbDiagForStatus?.reasonNotConductedNaat,
                        tbDiagForStatus?.reasonNotConductedNaatOther
                    ),
                    fallbackReason = OrderButtonResolver.formatDenialReason(
                        tbDiagForStatus?.reasonForDenialSputum,
                        tbDiagForStatus?.reasonForDenialSputumOther
                    ).ifBlank { suspectedForStatus?.reasonForRefusalMTB.orEmpty() },
                    // The app's wording ("MTB Detected"), not the server's ("TB Positive").
                    formatResult = {
                        context.formatScreeningResult(DiagnosticResultLabels.mtb(context, it) ?: it)
                    }
                )
                binding.tvTruenatResult.visibility = if (showRedesignedCard) View.VISIBLE else View.GONE
            } else {
                binding.detailsDivider.visibility = View.GONE
                binding.tvScreeningSectionTitle.visibility = View.GONE
                binding.llScreeningStatus.visibility = View.GONE
            }


            if (vitalOrNull?.btnVitalScreen?.visibility == View.VISIBLE) {
                if (showResultButton) {
                    bindOrderBlock(
                        item, source, tbDiagnosticsByBenId[item.benId], tbDiagnosticsLoaded,
                        pref, roleManager, retryingBenIds, clickListener, creatingOrderKeys
                    )
                } else {
                    vital.tvOrderStatus.visibility = View.GONE
                    vital.btnVitalScreen.text = binding.root.context.getString(R.string.vital_screen)
                    val hasVitals = benIdList.contains(item.benId)
                    vital.btnVitalScreen.setBackgroundTintList(
                        ContextCompat.getColorStateList(
                            binding.root.context,
                            if (hasVitals) android.R.color.holo_green_dark else android.R.color.holo_red_dark
                        )
                    )
                    vital.btnVitalScreen.setTextColor(
                        ContextCompat.getColor(binding.root.context, android.R.color.white)
                    )
                    vital.btnVitalScreen.setOnClickListener {
                        clickListener?.onClickVitalScreen(item)
                    }
                }
            }
            // Vulnerable Population list (source 11, STOP-771): reuse the card's action button as
            // "Contact Follow Up", enabled only once the TB Screening Form is submitted ("Screened").
            if (source == VULNERABLE_POPULATION_SOURCE && !item.isDeath && !item.isDeactivate) {
                vital.btnVitalScreen.visibility = View.VISIBLE
                vital.btnVitalScreenSecondary.visibility = View.GONE
                vital.btnVitalScreen.text = binding.root.context.getString(R.string.contact_tracing_follow_up)
                vital.btnVitalScreen.isEnabled = hasTbScreening
                vital.btnVitalScreen.setBackgroundTintList(
                    ContextCompat.getColorStateList(
                        binding.root.context,
                        if (hasTbScreening) android.R.color.holo_green_dark else android.R.color.darker_gray
                    )
                )
                vital.btnVitalScreen.setTextColor(
                    ContextCompat.getColor(binding.root.context, android.R.color.white)
                )
                vital.btnVitalScreen.setOnClickListener {
                    clickListener?.onClickContactFollowUp(item)
                }
            }
            // Examine button ? show filled count X/total
            // Registrar: Anthropometry + TB Screening
            // Nurse: Diagnosis hidden, so total stays 4
            // Counselling Officer: Anthropometry + TB Screening + Contact Follow Up are always required (total = 3);
            // Start TPT (TPT registration) and TPT Follow Up become the 4th and 5th required items (total = 5)
            // only when this beneficiary's ClinicalScreeningStatus answer is TPT_ELIGIBLE (see
            // IContactTracingRepository.observeTptEligibleBenIds) ? otherwise FULL_TREATMENT/NO_TREATMENT
            // beneficiaries would incorrectly get stuck at x/5.
            // Others: all 5 forms

            // Reused below for relevantUnsynced/relevantSyncing too, not just the denominator.
            val assignedRoles = roleManager?.assignedRoles.orEmpty()
            val isRegistrar = AppRole.REGISTRAR in assignedRoles
            val isNurse = AppRole.NURSE in assignedRoles
            val isCounsellingOfficer = AppRole.COUNSELING in assignedRoles
            // examinePrivilegesFor() switches to Counseling's own denominator rule when this is
            // the TPT-module card (showContactTracingForms), regardless of other assigned roles.
            val examineDenominatorRule = roleManager?.examinePrivilegesFor(showContactTracingForms)?.examineDenominatorRule
                ?: ExamineDenominatorRule.GENERIC_FOUR
            val (examineFilledCount, examineTotal) = when (examineDenominatorRule) {
                ExamineDenominatorRule.COUNSELLING_DYNAMIC -> {
                    if (showContactTracingForms) {
                        val requiredItems = if (isTptEligible) {
                            listOf(hasAnthropometry, hasTbScreening, hasContactFollowUpDone, hasTptRegistrationDone, hasTptFollowUpDone)
                        } else {
                            listOf(hasAnthropometry, hasTbScreening, hasContactFollowUpDone)
                        }
                        Pair(requiredItems.count { it }, requiredItems.size)
                    } else {
                        val filled = listOf(
                            hasAnthropometry,
                            hasTbScreening
                        ).count { it }
                        Pair(filled, 2)
                    }
                }
                ExamineDenominatorRule.REGISTRAR_TWO -> {
                    val filled = listOf(
                        hasAnthropometry,
                        hasTbScreening
                    ).count { it }
                    Pair(filled, 2)
                }
                ExamineDenominatorRule.GENERIC_FOUR -> {
                    val filled = listOf(
                        hasAnthropometry,
                        isMatched,
                        hasTbScreening,
                        hasGeneralOpd
                    ).count { it }
                    Pair(filled, 4)
                }
            }

            binding.btnExamine.text = binding.root.context.getString(
                R.string.btn_examine_count_ben,
                examineFilledCount,
                examineTotal
            )


            // Red → none filled, Orange → partially filled, Green → all filled
            val examineTint = when {
                examineFilledCount <= 0 -> android.R.color.holo_red_dark
                examineFilledCount >= examineTotal -> android.R.color.holo_green_dark
                else -> android.R.color.holo_orange_dark
            }
            binding.btnExamine.setBackgroundTintList(
                ContextCompat.getColorStateList(binding.root.context, examineTint)
            )
            binding.btnExamine.setTextColor(
                ContextCompat.getColor(binding.root.context, android.R.color.white)
            )
            binding.btnExamine.visibility = if (showExamineButton) View.VISIBLE else View.GONE

            // Register Wife / Register Husband is not used in this app.
            // A spouse is added once, from Add Member, and that option is hidden after registration.
            // Add Children is not used either. The buttons are in a ViewStub (rv_item_ben_add_spouse),
            // so they stay hidden as long as the stub is never inflated.
            addSpouseOrNull?.llAddSpouseBtn?.visibility = View.GONE
            binding.ivSoftDelete.visibility = View.GONE
            binding.tvTitleDuplicaterecord.visibility = View.GONE

            // Set gender-based avatar icon
            if (item.dob != null) {
                val type = getPatientTypeByAge(getDateFromLong(item.dob))
                val gender = item.gender.toString()
                val iconRes = when (type) {
                    "new_born_baby" -> R.drawable.ic_icon_baby
                    "infant" -> R.drawable.ic_infant
                    "child", "adolescence" -> when (gender) {
                        Gender.MALE.name -> R.drawable.ic_icon_boy_ben
                        Gender.FEMALE.name -> R.drawable.ic_girl
                        else -> null
                    }
                    "adult" -> when (gender) {
                        Gender.MALE.name -> if (item.ageInt >= 60) R.drawable.ic_health_old_man else R.drawable.ic_males
                        Gender.FEMALE.name -> if (item.ageInt >= 60) R.drawable.ic_health_old_woman else R.drawable.ic_icon_female_2
                        else -> R.drawable.ic_unisex
                    }
                    else -> null
                }
                iconRes?.let { binding.ivHhLogo.setImageResource(it) }
            }

            // Father/Husband/Spouse name display
            if (showBeneficiaries) {
                when {
                    item.spouseName == "Not Available" && item.fatherName == "Not Available" -> {
                        binding.father = true; binding.husband = false; binding.spouse = false
                    }
                    item.gender == "MALE" -> {
                        binding.father = true; binding.husband = false; binding.spouse = false
                    }
                    item.gender == "FEMALE" && item.ageInt > 15 -> {
                        binding.father = item.fatherName != "Not Available" && item.spouseName == "Not Available"
                        binding.husband = item.spouseName != "Not Available"
                        binding.spouse = false
                    }
                    item.gender == "FEMALE" -> {
                        binding.father = true; binding.husband = false; binding.spouse = false
                    }
                    else -> {
                        binding.father = item.fatherName != "Not Available" && item.spouseName == "Not Available"
                        binding.spouse = item.spouseName != "Not Available"
                        binding.husband = false
                    }
                }
            } else {
                binding.father = false; binding.husband = false; binding.spouse = false
            }

            val relevantUnsynced = if (isRegistrar) {
                hasUnsyncedTbScreening
            } else if (isNurse || isCounsellingOfficer) {
                hasUnsyncedVital || hasUnsyncedTbScreening || hasUnsyncedGeneralOpd
            } else {
                false
            }
            val relevantSyncing = if (isRegistrar) {
                hasSyncingTbScreening
            } else if (isNurse || isCounsellingOfficer) {
                hasSyncingVital || hasSyncingTbScreening || hasSyncingGeneralOpd
            } else {
                false
            }
            val effectiveSyncState = if (showSyncIcon && !item.isDeath && !item.isDeactivate) {
                when {
                    relevantUnsynced -> SyncState.UNSYNCED
                    relevantSyncing -> SyncState.SYNCING
                    else -> item.syncState
                }
            } else {
                null
            }

            // Death/Deactivate background
            when {
                item.isDeath -> {
                    binding.contentLayout.setBackgroundColor(ContextCompat.getColor(binding.contentLayout.context, R.color.md_theme_dark_outline))
                    binding.ivSyncState.visibility = View.GONE
                    binding.btnAbha.visibility = View.GONE
                }
                item.isDeactivate -> {
                    binding.contentLayout.setBackgroundColor(ContextCompat.getColor(binding.contentLayout.context, R.color.Quartenary))
                    binding.btnAbha.visibility = View.INVISIBLE
                    binding.tvTitleDuplicaterecord.visibility = View.VISIBLE
                    binding.ivSyncState.visibility = View.INVISIBLE
                }
                else -> {
                    binding.contentLayout.setBackgroundColor(ContextCompat.getColor(binding.contentLayout.context, R.color.md_theme_light_primary))
                }
            }
            binding.executePendingBindings()
            binding.ivSyncState.setSyncStateForBen(effectiveSyncState)
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup, viewType: Int
    ) = BenViewHolder.from(parent)

    override fun onViewRecycled(holder: BenViewHolder) {
        holder.onRecycled()
        super.onViewRecycled(holder)
    }

    private val benIds            = mutableListOf<Long>()
    private val tbScreeningIds    = mutableListOf<Long>()
    private val generalOpdIds     = mutableListOf<Long>()
    private val anthropometryIds  = mutableListOf<Long>()
    private val unsyncedVitalIds = mutableListOf<Long>()
    private val unsyncedTbScreeningIds = mutableListOf<Long>()
    private val unsyncedGeneralOpdIds = mutableListOf<Long>()
    private val syncingVitalIds = mutableListOf<Long>()
    private val syncingTbScreeningIds = mutableListOf<Long>()
    private val syncingGeneralOpdIds = mutableListOf<Long>()
    private val diagnosisIds      = mutableListOf<Long>()
    private val contactFollowUpDoneIds = mutableListOf<Long>()
    private val tptFollowUpDoneIds     = mutableListOf<Long>()
    private val tptEligibleIds         = mutableListOf<Long>()
    private val tptRegistrationDoneIds = mutableListOf<Long>()
    private val tbDiagnosticsList = mutableListOf<TbDiagnosticsCardFields>()

    /**
     * The same rows as [tbDiagnosticsList], keyed by benId. bind() used to locate a row with
     * `tbDiagnosticsList.find { it.benId == item.benId }` - a linear scan of the whole diagnostics
     * table (9,987 entities on a camp device) run twice for every row bound, on the main thread.
     * bind() takes only this map now; the list is kept here purely to diff against the next
     * emission.
     */
    private val tbDiagnosticsByBenId = mutableMapOf<Long, TbDiagnosticsCardFields>()

    /** Set by [submitTBDiagnostics]; until then a missing row means "not loaded yet". */
    private var tbDiagnosticsLoaded = false

    /**
     * The benIds the latest diagnostics snapshot was read for, when the screen reads them per
     * loaded row ([LoadedRowBadges]); null for a whole-table list. A row outside it is "not
     * loaded yet" even after the first snapshot - see [isTbDiagnosticsLoadedFor].
     */
    private var tbDiagnosticsCoveredBenIds: Set<Long>? = null

    private fun isTbDiagnosticsLoadedFor(benId: Long): Boolean =
        tbDiagnosticsLoaded && (tbDiagnosticsCoveredBenIds?.contains(benId) ?: true)

    /**
     * Per-row snapshot from [LoadedRowBadges]: rows whose benId the snapshot just started
     * covering are rebound, so they leave the "Checking" placeholder even when they have no
     * diagnostics row at all.
     */
    fun submitTBDiagnostics(snapshot: TbDiagnosticsSnapshot) {
        val previouslyCovered = tbDiagnosticsCoveredBenIds.orEmpty()
        tbDiagnosticsCoveredBenIds = snapshot.coveredBenIds
        submitTBDiagnostics(snapshot.rows, newlyCovered = snapshot.coveredBenIds - previouslyCovered)
    }

    private val tbScreeningMap = mutableMapOf<Long, TbScreeningSymptoms>()
    private val householdMemberCountMap = mutableMapOf<Long, Int>()
    private val householdHeadNameMap = mutableMapOf<Long, String>()
    var source: Int = 0

    override fun onBindViewHolder(holder: BenViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(
            item,
            clickListener,
            showAbha,
            showSyncIcon,
            showRegistrationDate,
            showBeneficiaries,
            role,
            showCall,
            isSoftDeleteEnabled,
            pref,
            context,
            benIds,
            tbScreeningIds,
            generalOpdIds,
            anthropometryIds,
            unsyncedVitalIds,
            unsyncedTbScreeningIds,
            unsyncedGeneralOpdIds,
            syncingVitalIds,
            syncingTbScreeningIds,
            syncingGeneralOpdIds,
            diagnosisIds,
            contactFollowUpDoneIds,
            tptFollowUpDoneIds,
            tptEligibleIds,
            tptRegistrationDoneBenIds = tptRegistrationDoneIds,
            showActionButtons = showActionButtons,
            showResultButton = showResultButton,
            showAnthropometryButton = showAnthropometryButton,
            showScreeningStatus = showScreeningStatus,
            tbDiagnosticsByBenId = tbDiagnosticsByBenId,
            tbDiagnosticsLoaded = isTbDiagnosticsLoadedFor(item.benId),
            tbScreeningMap = tbScreeningMap,
            showRedesignedCard = showRedesignedCard,
            householdMemberCountMap = householdMemberCountMap,
            householdHeadNameMap = householdHeadNameMap,
            source = source,
            showExamineButton = showExamineButton,
            showContactTracingForms = showContactTracingForms,
            roleManager = roleManager,
            showAddMemberButton = showAddMemberButton

        )
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private fun applyIdList(target: MutableList<Long>, source: List<Long>) {
        val oldIds = target.toSet()
        target.clear()
        target.addAll(source)
        val newIds = target.toSet()
        val changed = (oldIds - newIds) + (newIds - oldIds)
        if (changed.isNotEmpty()) {
            currentList.forEachIndexed { index, item ->
                if (item.benId in changed) notifyItemChanged(index)
            }
        }
    }

    fun submitTBDiagnostics(list: List<TbDiagnosticsCardFields>, newlyCovered: Set<Long> = emptySet()) {
        // Diff instead of notifyDataSetChanged() — a blanket refresh here rebinds every visible
        // row (including its click listeners) on every emission, which was the root cause of
        // cards needing multiple taps to register.
        val oldByBenId = tbDiagnosticsList.associateBy { it.benId }
        val newByBenId = list.associateBy { it.benId }
        tbDiagnosticsList.clear()
        tbDiagnosticsList.addAll(list)
        tbDiagnosticsByBenId.clear()
        tbDiagnosticsByBenId.putAll(newByBenId)
        // A beneficiary with no diagnostics row at all appears in neither map, so the diff below
        // never names it. Before the first emission such a card renders the "not loaded yet"
        // placeholder, and without a rebind here it would stay on that disabled placeholder for
        // good. Only the first load needs the blanket refresh.
        val firstLoad = !tbDiagnosticsLoaded
        tbDiagnosticsLoaded = true
        if (firstLoad) {
            notifyDataSetChanged()
            return
        }
        val changedBenIds = (oldByBenId.keys + newByBenId.keys)
            .filterTo(mutableSetOf()) { benId -> oldByBenId[benId] != newByBenId[benId] }
        changedBenIds += newlyCovered
        if (changedBenIds.isNotEmpty() || firstLoad) {
            currentList.forEachIndexed { index, item ->
                if (item.benId in changedBenIds || (firstLoad && item.benId !in newByBenId)) {
                    notifyItemChanged(index)
                }
            }
        }
    }

    fun submitTbScreeningList(list: List<TbScreeningSymptoms>) {
        val old = tbScreeningMap.toMap()
        val new = list.associateBy { it.benId }
        tbScreeningMap.clear()
        tbScreeningMap.putAll(new)
        val changed = (old.keys + new.keys).filterTo(mutableSetOf()) { old[it] != new[it] }
        if (changed.isNotEmpty()) {
            currentList.forEachIndexed { index, item ->
                if (item.benId in changed) notifyItemChanged(index)
            }
        }
    }

    fun submitBenIds(list: List<Long>)           = applyIdList(benIds, list)
    fun submitTbScreeningBenIds(list: List<Long>) = applyIdList(tbScreeningIds, list)
    fun submitGeneralOpdBenIds(list: List<Long>)  = applyIdList(generalOpdIds, list)
    fun submitAnthropometryBenIds(list: List<Long>) = applyIdList(anthropometryIds, list)
    fun submitUnsyncedVitalBenIds(list: List<Long>) = applyIdList(unsyncedVitalIds, list)
    fun submitUnsyncedTbScreeningBenIds(list: List<Long>) = applyIdList(unsyncedTbScreeningIds, list)
    fun submitUnsyncedGeneralOpdBenIds(list: List<Long>) = applyIdList(unsyncedGeneralOpdIds, list)
    fun submitSyncingVitalBenIds(list: List<Long>) = applyIdList(syncingVitalIds, list)
    fun submitSyncingTbScreeningBenIds(list: List<Long>) = applyIdList(syncingTbScreeningIds, list)
    fun submitSyncingGeneralOpdBenIds(list: List<Long>) = applyIdList(syncingGeneralOpdIds, list)
    fun submitDiagnosisBenIds(list: List<Long>)   = applyIdList(diagnosisIds, list)
    fun submitContactFollowUpDoneBenIds(list: List<Long>) = applyIdList(contactFollowUpDoneIds, list)
    fun submitTptFollowUpDoneBenIds(list: List<Long>)      = applyIdList(tptFollowUpDoneIds, list)
    fun submitTptEligibleBenIds(list: List<Long>)          = applyIdList(tptEligibleIds, list)
    fun submitTptRegistrationDoneBenIds(list: List<Long>)  = applyIdList(tptRegistrationDoneIds, list)

    fun submitHouseholdMemberCounts(map: Map<Long, Int>) {
        val old = householdMemberCountMap.toMap()
        householdMemberCountMap.clear()
        householdMemberCountMap.putAll(map)
        val changedHouseholds = (old.keys + map.keys).filterTo(mutableSetOf()) { old[it] != map[it] }
        if (changedHouseholds.isNotEmpty()) {
            currentList.forEachIndexed { index, item ->
                if (item.hhId in changedHouseholds) notifyItemChanged(index)
            }
        }
    }

    fun submitHouseholdHeadNames(map: Map<Long, String>) {
        val old = householdHeadNameMap.toMap()
        householdHeadNameMap.clear()
        householdHeadNameMap.putAll(map)
        val changedHouseholds = (old.keys + map.keys).filterTo(mutableSetOf()) { old[it] != map[it] }
        if (changedHouseholds.isNotEmpty()) {
            currentList.forEachIndexed { index, item ->
                if (item.hhId in changedHouseholds) notifyItemChanged(index)
            }
        }
    }

    class BenClickListener(
        private val clickedBen: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedWifeBen: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedHusbandBen: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedChildben: (item: BenBasicDomain, hhId: Long, benId: Long, relToHeadId: Int) -> Unit,
        private val clickedHousehold: (item: BenBasicDomain, hhId: Long) -> Unit,
        private val clickedABHA: (item: BenBasicDomain, benId: Long, hhId: Long) -> Unit,
        private val clickedAddAllBenBtn: (item: BenBasicDomain, benId: Long, hhId: Long, isViewMode: Boolean, isIFA: Boolean) -> Unit,
        private val callBen: (ben: BenBasicDomain) -> Unit,
        private val softDeleteBen: (ben: BenBasicDomain) -> Unit,
        private val clickedVitalScreen: (item: BenBasicDomain, benId: Long, hhId: Long) -> Unit = { _, _, _ -> },
        private val clickedOrderAction: (item: BenBasicDomain, action: OrderAction, orderType: DiagnosticOrderType?) -> Unit = { _, _, _ -> },
        private val clickedGeneralOpd: (item: BenBasicDomain, benId: Long, hhId: Long, viewOnly: Boolean) -> Unit = { _, _, _, _ -> },
        private val clickedAnthropometry: (item: BenBasicDomain, benId: Long, hhId: Long, viewOnly: Boolean) -> Unit = { _, _, _, _ -> },
        private val clickedExamine: (item: BenBasicDomain, benId: Long) -> Unit = { _, _ -> },
        private val clickedNonHHHousehold: (item: BenBasicDomain) -> Unit = {},
        private val clickedAddMember: (item: BenBasicDomain) -> Unit = {},
        private val clickedContactFollowUp: (item: BenBasicDomain) -> Unit = {}
    ) {
        fun onClickContactFollowUp(item: BenBasicDomain) = clickedContactFollowUp(item)

        fun onClickedBen(item: BenBasicDomain) = clickedBen(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId - 1
        )


        fun onClickedWifeBen(item: BenBasicDomain) = clickedWifeBen(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId
        )


        fun onClickedHusbandBen(item: BenBasicDomain) = clickedHusbandBen(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId
        )

        fun onClickChildBen(item: BenBasicDomain) = clickedChildben(
            item,
            item.hhId,
            item.benId,
            item.relToHeadId
        )

        fun onClickedHouseHold(item: BenBasicDomain) = clickedHousehold(item, item.hhId)
        fun onClickABHA(item: BenBasicDomain) = clickedABHA(item, item.benId, item.hhId)
        fun clickedAddAllBenBtn(item: BenBasicDomain, isMatched: Boolean, isIFA: Boolean) =
            clickedAddAllBenBtn(item, item.benId, item.hhId, isMatched, isIFA)
        fun onClickVitalScreen(item: BenBasicDomain) =
            clickedVitalScreen(item, item.benId, item.hhId)
        fun onClickOrderAction(item: BenBasicDomain, action: OrderAction, orderType: DiagnosticOrderType?) =
            clickedOrderAction(item, action, orderType)
        fun onClickGeneralOpd(item: BenBasicDomain, viewOnly: Boolean) =
            clickedGeneralOpd(item, item.benId, item.hhId, viewOnly)
        fun onClickAnthropometry(item: BenBasicDomain, viewOnly: Boolean) =
            clickedAnthropometry(item, item.benId, item.hhId, viewOnly)

        fun onClickedForCall(item: BenBasicDomain) = callBen(item)
        fun onClickSoftDeleteBen(item: BenBasicDomain) = softDeleteBen(item)
        fun onClickExamine(item: BenBasicDomain) = clickedExamine(item, item.benId)
        fun onClickNonHHHousehold(item: BenBasicDomain) = clickedNonHHHousehold(item)
        fun onClickAddMember(item: BenBasicDomain) = clickedAddMember(item)
    }
}
