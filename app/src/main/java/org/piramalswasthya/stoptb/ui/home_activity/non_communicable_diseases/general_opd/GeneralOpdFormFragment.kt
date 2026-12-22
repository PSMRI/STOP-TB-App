package org.piramalswasthya.stoptb.ui.home_activity.non_communicable_diseases.general_opd

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.FormInputAdapter
import org.piramalswasthya.stoptb.databinding.FragmentGeneralOpdFormBinding
import org.piramalswasthya.stoptb.helpers.applyManagedFlowBackPolicyOnResume
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.work.WorkerUtils
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class GeneralOpdFormFragment : Fragment() {

    @Inject lateinit var preferenceDao: PreferenceDao

    private var _binding: FragmentGeneralOpdFormBinding? = null
    private val binding: FragmentGeneralOpdFormBinding
        get() = _binding!!

    private val viewModel: GeneralOpdFormViewModel by viewModels()
    private var prescriptionBound = false
    private val openedFromHousehold: Boolean
        get() = arguments?.getBoolean("openedFromHousehold", false) == true

    private val isManagedFlow: Boolean
        get() = viewModel.autoFlow || viewModel.generalOpdFlow

    /** Always allow back — matches VitalScreen behaviour.
     *  autoFlow / generalOpdFlow only controls the forward-chain (auto-navigate to
     *  Diagnostics after submit), not whether the user can go back. */
    private val allowBackNavigation: Boolean
        get() = true

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentGeneralOpdFormBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Back navigation allowed — each form now returns to AllBenFragment independently
        // blockBackNavigationInManagedFlow(isManagedFlow, allowBackNavigation)

        viewModel.recordExists.observe(viewLifecycleOwner) { exists ->
            exists?.let { recordExists ->
                val readOnly = recordExists || viewModel.viewOnly
                binding.form.root.visibility = if (readOnly) View.GONE else View.VISIBLE
                binding.savedChiefComplaintLayout.visibility = if (readOnly) View.VISIBLE else View.GONE
                binding.savedChiefComplaint.setText(viewModel.savedChiefComplaintText.value.orEmpty())
                showSavedDrugStatus(readOnly, viewModel.savedDrugStatus.value)
                val adapter = FormInputAdapter(
                    formValueListener = FormInputAdapter.FormValueListener { formId, index ->
                        viewModel.updateListOnValueChanged(formId, index)
                    },
                    isEnabled = !(recordExists || viewModel.viewOnly)
                )
                binding.btnSubmit.visibility =
                    if (recordExists || viewModel.viewOnly) View.GONE else View.VISIBLE
                binding.btnCancel.visibility =
                    if (recordExists || viewModel.viewOnly) View.GONE else View.VISIBLE
                binding.btnCancel.text = getString(R.string.btn_skip)
                binding.form.rvInputForm.adapter = adapter
                viewLifecycleOwner.lifecycleScope.launch {
                    viewModel.formList.collect {
                        adapter.submitList(it)
                    }
                }
            }
        }

        viewModel.benName.observe(viewLifecycleOwner) {
            binding.tvBenName.text = it
        }
        viewModel.benAgeGender.observe(viewLifecycleOwner) {
            binding.tvAgeGender.text = it
        }
        viewModel.savedChiefComplaintText.observe(viewLifecycleOwner) {
            binding.savedChiefComplaint.setText(it)
        }
        viewModel.savedDrugStatus.observe(viewLifecycleOwner) {
            val readOnly = viewModel.recordExists.value == true || viewModel.viewOnly
            showSavedDrugStatus(readOnly, it)
        }
        viewModel.drugMasters.observe(viewLifecycleOwner) {
            binding.prescriptionEditor.setMasters(it)
        }

        viewModel.medicines.observe(viewLifecycleOwner) { rows ->
            // Card edits already update their views; rebinding would interrupt dropdowns.
            if (prescriptionBound) return@observe
            binding.prescriptionEditor.bind(rows, !(viewModel.recordExists.value == true || viewModel.viewOnly))
            binding.prescriptionEditor.onChanged = medicineListener
            prescriptionBound = true
        }
        viewModel.prescriptionVisible.observe(viewLifecycleOwner) {
            binding.prescriptionSection.visibility = if (it) View.VISIBLE else View.GONE
        }
        viewModel.notesVisible.observe(viewLifecycleOwner) {
            binding.notesLayout.visibility = if (it) View.VISIBLE else View.GONE
        }
        viewModel.submitEnabled.observe(viewLifecycleOwner) {
            binding.btnSubmit.isEnabled = it
            // The theme's button colour has no disabled state, so fade it as the login button does.
            binding.btnSubmit.alpha = if (it) 1f else 0.45f
        }
        viewModel.notes.observe(viewLifecycleOwner) {
            if (binding.notes.text.toString() != it) binding.notes.setText(it)
            binding.notes.isEnabled = !(viewModel.recordExists.value == true || viewModel.viewOnly)
        }
        binding.notes.doAfterTextChanged { viewModel.updateNotes(it?.toString().orEmpty()) }

        binding.btnCancel.setOnClickListener {
            viewModel.skipForm()
        }
        binding.btnSubmit.setOnClickListener {
            submitGeneralOpdForm()
        }

        viewModel.state.observe(viewLifecycleOwner) {
            when (it) {
                GeneralOpdFormViewModel.State.SAVE_SUCCESS -> {
//                    Toast.makeText(
//                        requireContext(),
//                        getString(R.string.general_opd_submitted),
//                        Toast.LENGTH_SHORT
//                    ).show()
                    WorkerUtils.triggerCampAwarePushWorker(requireContext(), preferenceDao)
                    navigateToDiagnostics()
                }

                GeneralOpdFormViewModel.State.SKIP_SUCCESS -> {
                    navigateToDiagnostics()
                }

                GeneralOpdFormViewModel.State.SAVE_FAILED -> {
                    Toast.makeText(
                        requireContext(),
                        resources.getString(R.string.something_went_wrong_try_again),
                        Toast.LENGTH_SHORT
                    ).show()
                }

                else -> {}
            }
        }
    }

    private fun submitGeneralOpdForm() {
        // Drug Status first: it decides whether the medicine cards are required at all.
        if (!validateCurrentPage()) return
        // The radio row may not have reached the adapter yet; never save a complaint without a status.
        if (!viewModel.hasDrugStatus()) {
            val message = "${getString(R.string.general_opd_drug_status)}: ${getString(R.string.form_input_empty_error)}"
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
            return
        }
        // Hidden cards (no status, rejected, not available) are not validated or saved.
        val requireMedicine = viewModel.requiresMedicine()
        if (requireMedicine && !binding.prescriptionEditor.validate(true)) {
            val message = if (viewModel.hasAnyMedicine()) R.string.opd_complete_medicine
                else R.string.general_opd_medication_required_error
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
            return
        }
        viewModel.saveForm()
    }

    /** Saved records show Drug Status as the form's radio row, disabled, not as a text box. */
    private fun showSavedDrugStatus(readOnly: Boolean, element: FormElement?) {
        val list = binding.savedDrugStatusList
        if (!readOnly || element == null) {
            list.visibility = View.GONE
            return
        }
        val adapter = list.adapter as? FormInputAdapter
            ?: FormInputAdapter(isEnabled = false).also { list.adapter = it }
        adapter.submitList(listOf(element))
        list.visibility = View.VISIBLE
    }

    private val medicineListener: (List<org.piramalswasthya.stoptb.model.OpdMedicineDraft>) -> Unit = {
        viewModel.updateMedicines(it)
    }

    private fun validateCurrentPage(): Boolean {
        val result = binding.form.rvInputForm.adapter?.let {
            (it as FormInputAdapter).validateInput(resources, binding.form.rvInputForm)
        } ?: -1
        Timber.d("Validation : $result")
        return result == -1
    }

    private fun navigateToDiagnostics() {
        if (openedFromHousehold || isManagedFlow) {
            findNavController().navigateUp()
            return
        } else {
            findNavController().navigate(
                R.id.TBSuspectedQuickFragment,
                bundleOf(
                    "benId" to viewModel.benId,
                    "autoFlow" to viewModel.autoFlow,
                    "generalOpdFlow" to viewModel.generalOpdFlow
                )
            )
        }
    }

    override fun onStart() {
        super.onStart()
        activity?.let {
            when (it) {
                is VolunteerActivity -> it.updateActionBar(R.drawable.ic__ben, getString(R.string.general_opd))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyManagedFlowBackPolicyOnResume(
            isManagedFlow = isManagedFlow,
            allowBack = allowBackNavigation
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
        prescriptionBound = false
    }
}
