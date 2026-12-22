package org.piramalswasthya.stoptb.ui.home_activity.household_members

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.BenListAdapter
import org.piramalswasthya.stoptb.configuration.HouseholdSpouseRelations
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.databinding.AlertNewBenBinding
import org.piramalswasthya.stoptb.databinding.FragmentHouseholdMembersBinding
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.model.Permission
import org.piramalswasthya.stoptb.helpers.RoleManager
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.repositories.BenRepo
import org.piramalswasthya.stoptb.ui.home_activity.all_ben.examine.ExamineBottomSheetFragment
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.utils.navigateSafe
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class HouseholdMembersFragment : Fragment(), ExamineBottomSheetFragment.ExamineCallback {

    @Inject
    lateinit var prefDao: PreferenceDao

    @Inject
    lateinit var roleManager: RoleManager

    @Inject
    lateinit var benRepo: BenRepo

    private val args: HouseholdMembersFragmentArgs by navArgs()

    private var _binding: FragmentHouseholdMembersBinding? = null
    private val binding: FragmentHouseholdMembersBinding get() = _binding!!
    private val viewModel: HouseholdMembersViewModel by viewModels()

    private var addBenAlert: AlertDialog? = null
    private var addBenAlertBinding: AlertNewBenBinding? = null
    private var selectedRelationIndex = -1
    private var pendingExamineBenId: Long? = null
    // Latest showExamineBottomSheet call; an older call whose ID lookup finishes late is dropped.
    private var examineRequestId = 0
    private var isMemberLimitReached = false
    private var addMemberLookupJob: Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHouseholdMembersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        (activity as? VolunteerActivity)?.updateActionBar(
            R.drawable.ic__hh,
            getString(R.string.household_members)
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        buildAddBenDialog()
        // Legacy, kept for reference:
//        val role = prefDao.getLoggedInUser()?.role
        val privilege = roleManager.privilegesUnion()
        Timber.d("RoleManager: showExamineButtonDefault=${privilege.showExamineButtonDefault}, fromContactTracing=${args.fromContactTracing}")

        val benAdapter = BenListAdapter(
            clickListener = BenListAdapter.BenClickListener(
                clickedBen = { _, hhId, benId, relToHeadId ->
                    openMemberForm(hhId, benId, relToHeadId)
                },
                clickedWifeBen = { _, hhId, benId, _ ->
                    // "Register Wife" button — navigate to new ben reg as Wife (index 4 = Wife)
                    if (isMemberLimitReached) {
                        showMemberLimitReachedMessage()
                    } else {
                        findNavController().navigateSafe(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                                hhId = hhId,
                                relToHeadId = 4,        // "Wife" index in nbr_relationship_to_head_src
                                gender = 2,             // Female
                                selectedBenId = benId,  // original member's ID → mark isSpouseAdded after save
                                isAddSpouse = 1
                            )
                        )
                    }
                },
                clickedHusbandBen = { _, hhId, benId, _ ->
                    // "Register Husband" button — navigate to new ben reg as Husband (index 5 = Husband)
                    if (isMemberLimitReached) {
                        showMemberLimitReachedMessage()
                    } else {
                        findNavController().navigateSafe(
                            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                                hhId = hhId,
                                relToHeadId = 5,        // "Husband" index in nbr_relationship_to_head_src
                                gender = 1,             // Male
                                selectedBenId = benId,  // original member's ID → mark isSpouseAdded after save
                                isAddSpouse = 1
                            )
                        )
                    }
                },
                clickedChildben = { _, hhId, benId, relToHeadId ->
                    openMemberForm(hhId, benId, relToHeadId)
                },
                clickedHousehold = { _, _ -> },
                clickedABHA = { _, _, _ -> },
                clickedAddAllBenBtn = { _, _, _, _, _ -> },
                callBen = {},
                softDeleteBen = {},
                clickedExamine = { _, benId ->
                    showExamineBottomSheet(benId)
                }
            ),
            showBeneficiaries = true,
            showRegistrationDate = true,
            showSyncIcon = true,
            pref = prefDao,
            context = requireActivity(),
            roleManager = roleManager,
            // showExamineButton = !role.isCounsellingOfficerRole() || args.fromContactTracing,
            showExamineButton = privilege.showExamineButtonDefault || args.fromContactTracing,
            showScreeningStatus = true,
            showRedesignedCard = true,
            showContactTracingForms = args.fromContactTracing
        )
        binding.rvAny.adapter = benAdapter
        (binding.rvAny.itemAnimator as? androidx.recyclerview.widget.SimpleItemAnimator)
            ?.supportsChangeAnimations = false

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.benList.collect { list ->
                    binding.flLoading.visibility = View.GONE
                    // Hide the beneficiary whose "View Member" was tapped; counts still use the full household
                    val displayList = list.filter { it.benId != args.excludeBenId }
                    binding.flEmpty.visibility = if (displayList.isEmpty()) View.VISIBLE else View.GONE
                    benAdapter.submitHouseholdMemberCounts(
                        list.groupingBy { it.hhId }.eachCount()
                    )
                    benAdapter.submitList(displayList)
                    viewModel.onRowsLoaded(displayList.mapTo(HashSet()) { member -> member.benId })
                }
            }
        }

        // Examine count — same data as AllBenFragment so buttons show correct fill status
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.vitalBenIds.collect { benAdapter.submitBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.unsyncedVitalBenIds.collect { benAdapter.submitUnsyncedVitalBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.syncingVitalBenIds.collect { benAdapter.submitSyncingVitalBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.tbScreeningBenIds.collect { benAdapter.submitTbScreeningBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.unsyncedTbScreeningBenIds.collect { benAdapter.submitUnsyncedTbScreeningBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.syncingTbScreeningBenIds.collect { benAdapter.submitSyncingTbScreeningBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.generalOpdBenIds.collect { benAdapter.submitGeneralOpdBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.unsyncedGeneralOpdBenIds.collect { benAdapter.submitUnsyncedGeneralOpdBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.syncingGeneralOpdBenIds.collect { benAdapter.submitSyncingGeneralOpdBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.anthropometryBenIds.collect { benAdapter.submitAnthropometryBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.diagnosisBenIds.collect { benAdapter.submitDiagnosisBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.contactFollowUpDoneBenIds.collect { benAdapter.submitContactFollowUpDoneBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.tptFollowUpDoneBenIds.collect { benAdapter.submitTptFollowUpDoneBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.tptEligibleBenIds.collect { benAdapter.submitTptEligibleBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.tptRegistrationDoneBenIds.collect { benAdapter.submitTptRegistrationDoneBenIds(it) }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.allTbDiagnostics.collect { benAdapter.submitTBDiagnostics(it) }
            }
        }

        // Adding a member requires full Beneficiary permission (Registrar).
        val canAddMember = privilege.beneficiaryPermission == Permission.FULL
        binding.fabAddMember.visibility = if (canAddMember) View.VISIBLE else View.GONE
        binding.fabAddMember.setOnClickListener {
            if (isMemberLimitReached) {
                showMemberLimitReachedMessage()
            } else {
                addMemberLookupJob?.cancel()
                addMemberLookupJob = viewLifecycleOwner.lifecycleScope.launch {
                    addBenAlertBinding?.let { resetAddBenDialog(it) }
                    viewModel.loadHouseholdBenList()
                    if (!isActive) return@launch
                    addBenAlert?.show()
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.memberLimitReached.collect { reached ->
                    isMemberLimitReached = reached
                    binding.fabAddMember.backgroundTintList = if (reached) {
                        ContextCompat.getColorStateList(requireContext(), R.color.md_theme_light_outline)
                    } else {
                        android.content.res.ColorStateList.valueOf(Color.parseColor("#4CAF50"))
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val benId = pendingExamineBenId
        if (benId != null) {
            // Always without autoFlow — prevents form re-opening when back is pressed
            showExamineBottomSheet(benId)
        }
    }

    private fun showExamineBottomSheet(benId: Long) {
        val existing = childFragmentManager.findFragmentByTag(ExamineBottomSheetFragment.TAG)
        if (existing != null) return
        val requestId = ++examineRequestId
        viewLifecycleOwner.lifecycleScope.launch {
            // In Camp Mode the push can replace a temp benId after this screen captured it;
            // open the sheet (and the forms it launches) with the current ID.
            val currentBenId = benRepo.resolveCurrentBenId(benId)
            if (requestId != examineRequestId) return@launch
            if (pendingExamineBenId == benId) pendingExamineBenId = currentBenId
            if (childFragmentManager.isStateSaved ||
                childFragmentManager.findFragmentByTag(ExamineBottomSheetFragment.TAG) != null
            ) return@launch
            ExamineBottomSheetFragment.newInstance(currentBenId, autoFlow = false, showContactTracingForms = args.fromContactTracing)
                .show(childFragmentManager, ExamineBottomSheetFragment.TAG)
        }
    }

    override fun onNavigateToExamineForm(benId: Long, formIndex: Int, viewOnly: Boolean) {
        pendingExamineBenId = benId
        when (formIndex) {
            ExamineBottomSheetFragment.FORM_ANTHROPOMETRY -> {
                findNavController().navigate(
                    R.id.anthropometryFragment,
                    bundleOf(
                        "benId" to benId,
                        "autoFlow" to false,
                        "examineFlow" to !viewOnly,
                        "openedFromHousehold" to true,
                        "viewOnly" to viewOnly
                    )
                )
            }
            ExamineBottomSheetFragment.FORM_GENERAL_EXAM -> {
                viewLifecycleOwner.lifecycleScope.launch {
                    val benRegId = viewModel.getBenRegId(benId)
                    findNavController().navigate(
                        R.id.vitalScreenFragment,
                        bundleOf(
                            "benId" to benId,
                            "benRegId" to benRegId,
                            "autoFlow" to !viewOnly,
                            "openedFromHousehold" to true
                        )
                    )
                }
            }
            ExamineBottomSheetFragment.FORM_TB_SCREENING -> {
                findNavController().navigate(
                    R.id.TBScreeningFormFragment,
                    bundleOf(
                        "benId" to benId,
                        "autoFlow" to !viewOnly,
                        "openedFromHousehold" to true,
                        "viewOnly" to viewOnly
                    )
                )
            }
            ExamineBottomSheetFragment.FORM_GENERAL_OPD -> {
                findNavController().navigate(
                    R.id.GeneralOpdFormFragment,
                    bundleOf(
                        "benId" to benId,
                        "viewOnly" to viewOnly,
                        "autoFlow" to !viewOnly,
                        "generalOpdFlow" to !viewOnly,
                        "openedFromHousehold" to true
                    )
                )
            }
            /*ExamineBottomSheetFragment.FORM_DIAGNOSIS -> {
                findNavController().navigate(
                    R.id.TBSuspectedQuickFragment,
                    bundleOf("benId" to benId, "viewOnly" to viewOnly)
                )
            }
             */
        }
    }

    override fun onExamineDismissed() {
        pendingExamineBenId = null
    }

    private fun showMemberLimitReachedMessage() {
        Toast.makeText(
            requireContext(),
            getString(R.string.hh_member_limit_reached, viewModel.totalHhMembers ?: 0),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun openMemberForm(hhId: Long, benId: Long, relToHeadId: Int) {
        findNavController().navigateSafe(
            HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                hhId = hhId,
                relToHeadId = relToHeadId,
                benId = benId
            )
        )
    }

    private fun buildAddBenDialog() {
        val alertBinding = AlertNewBenBinding.inflate(layoutInflater, binding.root, false)
        addBenAlertBinding = alertBinding
        alertBinding.btnOk.isEnabled = false

        alertBinding.rgGender.setOnCheckedChangeListener { _, checkedId ->
            val selectedGender = genderFromRadioId(alertBinding, checkedId) ?: run {
                alertBinding.linearLayout4.visibility = View.GONE
                return@setOnCheckedChangeListener
            }
            alertBinding.linearLayout4.visibility = View.VISIBLE
            alertBinding.actvRth.text = null
            alertBinding.btnOk.isEnabled = false
            selectedRelationIndex = -1
            val visibleItems = filterRelations(
                selectedGender = selectedGender,
                baseList = baseRelationDropdown(selectedGender),
                context = computeHofContext()
            )
            alertBinding.actvRth.setAdapter(
                ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, visibleItems)
            )
        }

        alertBinding.actvRth.setOnItemClickListener { parent, _, position, _ ->
            selectedRelationIndex = relationIndexForLabel(parent.getItemAtPosition(position)?.toString())
            alertBinding.btnOk.isEnabled = selectedRelationIndex >= 0
        }

        addBenAlert = MaterialAlertDialogBuilder(requireContext())
            .setView(alertBinding.root)
            .setOnCancelListener { resetAddBenDialog(alertBinding) }
            .create()

        alertBinding.btnOk.setOnClickListener {
            val gender = genderIntFromRadioId(alertBinding)
            if (selectedRelationIndex < 0 || gender == 0) return@setOnClickListener
            if (isMemberLimitReached) {
                showMemberLimitReachedMessage()
                addBenAlert?.dismiss()
                return@setOnClickListener
            }

            findNavController().navigateSafe(
                HouseholdMembersFragmentDirections.actionHouseholdMembersFragmentToNewBenRegFragment(
                    hhId = viewModel.hhId,
                    relToHeadId = selectedRelationIndex,
                    gender = gender
                )
            )
            addBenAlert?.dismiss()
        }

        alertBinding.btnCancel.setOnClickListener {
            resetAddBenDialog(alertBinding)
            addBenAlert?.dismiss()
        }
    }

    // Same relation rules as the Add Member dialog on the All Household list (AllHouseholdFragment).
    private data class HofContext(
        val hof: BenRegCache?,
        val fatherRegistered: Boolean,
        val motherRegistered: Boolean,
        val unmarried: Boolean,
        val married: Boolean,
        val wifeRegistered: Boolean,
        val husbandRegistered: Boolean
    )

    private fun computeHofContext(): HofContext {
        val members = viewModel.householdBenList
        val hof = members.firstOrNull { it.familyHeadRelationPosition == 19 }
        val fatherRegistered = members.any { it.familyHeadRelationPosition == 2 }
        val motherRegistered = members.any { it.familyHeadRelationPosition == 1 }
        val unmarried = hof?.genDetails?.maritalStatusId == 1
        val married = hof?.genDetails?.maritalStatusId == 2
        val wifeRegistered = members.any {
            HouseholdSpouseRelations.isWife(it.familyHeadRelationPosition)
        }
        val husbandRegistered = members.any {
            HouseholdSpouseRelations.isHusband(it.familyHeadRelationPosition)
        }
        return HofContext(
            hof, fatherRegistered, motherRegistered, unmarried, married, wifeRegistered, husbandRegistered
        )
    }

    private fun baseRelationDropdown(selectedGender: Gender?): List<String> {
        val relationArray = when (selectedGender) {
            Gender.FEMALE -> resources.getStringArray(R.array.nbr_relationship_to_head_female)
            Gender.MALE, Gender.TRANSGENDER -> resources.getStringArray(R.array.nbr_relationship_to_head_male)
            else -> null
        }
        return relationArray?.toList().orEmpty()
    }

    private fun filterRelations(
        selectedGender: Gender?,
        baseList: List<String>,
        context: HofContext
    ): List<String> {
        if (context.hof == null) return withoutRegisteredSpouse(baseList, context)

        val relationList = baseList.toMutableList()
        val commonRelations = resources.getStringArray(R.array.nbr_relationship_to_head)
        // Hidden for an unmarried HoF. Taken by position from the gender list shown (male/female
        // arrays share positions: Husband/Wife, Son/Daughter, Father/Mother in Law, Grand Son/Daughter,
        // Son/Daughter in Law), so the labels match in every language.
        val unmarriedFilter = listOf(2, 4, 6, 7, 8).mapNotNull { baseList.getOrNull(it) }.toSet()

        if (context.fatherRegistered) relationList.remove(commonRelations[1])
        if (context.motherRegistered) relationList.remove(commonRelations[0])

        if (context.unmarried) {
            relationList.removeAll(unmarriedFilter)
        } else if (!context.married) {
            relationList.remove(commonRelations[5])
            relationList.remove(commonRelations[4])
        }

        val hofGender = context.hof.gender
        if (hofGender == Gender.MALE && selectedGender == Gender.MALE) {
            relationList.remove(commonRelations[5])
        }
        if (hofGender == Gender.FEMALE && selectedGender == Gender.FEMALE) {
            relationList.remove(commonRelations[4])
        }

        return withoutRegisteredSpouse(relationList, context)
    }

    private fun withoutRegisteredSpouse(relations: List<String>, context: HofContext): List<String> {
        val labels = resources.getStringArray(R.array.nbr_relationship_to_head)
        return HouseholdSpouseRelations.withoutRegisteredSpouse(
            relations,
            wifeLabel = labels.getOrNull(4),
            husbandLabel = labels.getOrNull(5),
            wifeRegistered = context.wifeRegistered,
            husbandRegistered = context.husbandRegistered
        )
    }

    private fun resetAddBenDialog(alertBinding: AlertNewBenBinding) {
        alertBinding.rgGender.clearCheck()
        alertBinding.linearLayout4.visibility = View.GONE
        alertBinding.actvRth.text = null
        alertBinding.btnOk.isEnabled = false
        selectedRelationIndex = -1
    }

    private fun relationIndexForLabel(label: String?): Int {
        if (label.isNullOrBlank()) return -1
        return resources.getStringArray(R.array.nbr_relationship_to_head_src).indexOf(label)
    }

    private fun genderFromRadioId(alertBinding: AlertNewBenBinding, checkedId: Int): Gender? =
        when (checkedId) {
            alertBinding.rbMale.id -> Gender.MALE
            alertBinding.rbFemale.id -> Gender.FEMALE
            alertBinding.rbTrans.id -> Gender.TRANSGENDER
            else -> null
        }

    private fun genderIntFromRadioId(alertBinding: AlertNewBenBinding): Int =
        when (alertBinding.rgGender.checkedRadioButtonId) {
            alertBinding.rbMale.id -> 1
            alertBinding.rbFemale.id -> 2
            alertBinding.rbTrans.id -> 3
            else -> 0
        }

    override fun onDestroyView() {
        super.onDestroyView()
        addBenAlert?.dismiss()
        addBenAlert = null
        addBenAlertBinding = null
        _binding = null
    }
}
