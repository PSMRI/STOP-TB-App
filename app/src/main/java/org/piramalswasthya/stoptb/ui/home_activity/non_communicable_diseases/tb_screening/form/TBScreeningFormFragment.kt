package org.piramalswasthya.stoptb.ui.home_activity.non_communicable_diseases.tb_screening.form

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.annotation.SuppressLint
import android.text.SpannableStringBuilder
import android.text.Spannable
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.swiperefreshlayout.widget.CircularProgressDrawable
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.piramalswasthya.stoptb.R
import androidx.activity.OnBackPressedCallback
import org.piramalswasthya.stoptb.adapters.FormInputAdapter
import org.piramalswasthya.stoptb.configuration.tb.TbTokenRules
import org.piramalswasthya.stoptb.databinding.FragmentNewFormBinding
import org.piramalswasthya.stoptb.helpers.applyAutoFlowBackPolicyOnResume
import org.piramalswasthya.stoptb.helpers.blockBackNavigationInAutoFlow
import org.piramalswasthya.stoptb.helpers.setAutoFlowBackNavigationBlocked
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.work.WorkerUtils
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class TBScreeningFormFragment : Fragment() {

    private var formListJob: kotlinx.coroutines.Job? = null

    @Inject lateinit var preferenceDao: PreferenceDao

    private val openedFromHousehold: Boolean
        get() = arguments?.getBoolean("openedFromHousehold", false) == true

    private var _binding: FragmentNewFormBinding? = null
    private val binding: FragmentNewFormBinding
        get() = _binding!!

    private val viewModel: TBScreeningFormViewModel by viewModels()

    private val familyContactAlert by lazy {
        AlertDialog.Builder(requireContext())
            .setTitle(resources.getString(R.string.tb_screening))
            .setMessage("it")
            .setPositiveButton(resources.getString(R.string.ok)) { dialog, _ ->
                dialog.dismiss()
                handleSaveSuccessNavigation()
            }
            .create()
    }

    private val requestLocationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) fetchLocation()
        }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNewFormBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Explicit back callback — ensures back works regardless of autoFlowBackNavigationBlocked state
        setAutoFlowBackNavigationBlocked(false)
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    findNavController().navigateUp()
                }
            }
        )
        binding.btnCancel.visibility = View.GONE
        viewModel.recordExists.observe(viewLifecycleOwner) { notIt ->
            notIt?.let { recordExists ->
                val adapter = FormInputAdapter(
                    formValueListener = FormInputAdapter.FormValueListener { formId, index ->
                        if (formId == 18) {
                            viewLifecycleOwner.lifecycleScope.launch {
                                viewModel.applyFormValueChange(formId, index)
                                val riskIndex = viewModel.getIndexOfKeyPopulationRiskFactors()
                                if (riskIndex >= 0) {
                                    binding.form.rvInputForm.adapter?.notifyItemChanged(riskIndex)
                                }
                            }
                        } else {
                            viewModel.updateListOnValueChanged(formId, index)
                            // A headline reports index -1 from bind(): nothing was answered, so
                            // there is nothing to redraw.
                            if (formId != 27 && index >= 0) {
                                hardCodedListUpdate(16)
                            }
                        }
                    }, isEnabled = !(recordExists || viewModel.viewOnly)
                )
                binding.btnSubmit.isEnabled = !(recordExists || viewModel.viewOnly)
                binding.btnSubmit.visibility = if (recordExists || viewModel.viewOnly) View.GONE else View.VISIBLE
                binding.form.rvInputForm.adapter = adapter
                // recordExists can emit more than once: replace the previous collector instead of
                // stacking another one, and stop it with the view.
                formListJob?.cancel()
                formListJob = viewLifecycleOwner.lifecycleScope.launch {
                    viewModel.formList.collect {
                        if (it.isNotEmpty()) {
                            val dateIndex = viewModel.getIndexOfDate()
                            if (dateIndex >= 0) adapter.notifyItemChanged(dateIndex)
                            // Symptom status is auto-computed in-place (same object ref),
                            // DiffUtil won't detect the change — force-rebind the banner.
                            val asymptomaticIdx = viewModel.getIndexOfAsymptomatic()
                            if (asymptomaticIdx >= 0) adapter.notifyItemChanged(asymptomaticIdx)
                            adapter.submitList(it)
                        }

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
        viewModel.tokenState.observe(viewLifecycleOwner) { renderTokenState(it) }
        // TB Screening: show legend first, then the symptoms title just above questions.
        binding.tvFormFooter.visibility = View.VISIBLE
        val line1 = getString(R.string.tb_screening_legend_xray_sputum) // "* Refer..."
        val line2 = getString(R.string.tb_screening_legend_family_members) // "** Advise..."
        val legendSpan = SpannableStringBuilder("$line1\n$line2")
        val starColor = Color.parseColor("#B00020")
        // Color the leading "*" in line 1
        legendSpan.setSpan(ForegroundColorSpan(starColor), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        // Color the leading "**" in line 2
        val line2Start = line1.length + 1 // +1 for \n
        legendSpan.setSpan(ForegroundColorSpan(starColor), line2Start, line2Start + 2, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        binding.tvFormFooter.text = legendSpan
        binding.tvFormTitle.visibility = View.VISIBLE
        binding.tvFormTitle.text = getString(R.string.check_if_the_person_has_any_of_these_symptoms)

        binding.btnSubmit.setOnClickListener {
            submitTBScreeningForm()
        }

        viewModel.state.observe(viewLifecycleOwner) {
            when (it) {
                TBScreeningFormViewModel.State.SAVING -> {
                    binding.btnSubmit.isEnabled = false
                    binding.pbForm.visibility = View.VISIBLE
                }

                TBScreeningFormViewModel.State.SAVE_SUCCESS -> {
                    binding.pbForm.visibility = View.GONE
                    WorkerUtils.triggerCampAwarePushWorker(requireContext(), preferenceDao)
                    val alertMessage = viewModel.getSubmitAlertMessage()
                    if (alertMessage.isNullOrBlank()) {
                        handleSaveSuccessNavigation()
                    } else {
                        familyContactAlert.setMessage(alertMessage)
                        familyContactAlert.show()
                    }
                }

                TBScreeningFormViewModel.State.SAVE_FAILED -> {
                    binding.btnSubmit.isEnabled = true
                    binding.pbForm.visibility = View.GONE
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

    private fun submitTBScreeningForm() {
        if (!binding.btnSubmit.isEnabled) return
        if (validateCurrentPage()) {
            binding.btnSubmit.isEnabled = false
            binding.pbForm.visibility = View.VISIBLE
            viewModel.saveForm()
        }
    }
    private fun hardCodedListUpdate(formId: Int) {
        val list = binding.form.rvInputForm
        when (formId) {
            1,2,3,4,5,6,7,8,9,10,11,16,21,22,23,24,25,26-> {
                // After the current layout pass: RecyclerView rejects a refresh during one, and
                // the rejected refresh left dependent questions hidden until the next tap.
                list.post { list.adapter?.notifyDataSetChanged() }
            }
        }
    }

    private fun handleSaveSuccessNavigation() {
        Toast.makeText(
            requireContext(),
            resources.getString(R.string.tb_screening_submitted), Toast.LENGTH_SHORT
        ).show()
        // Stay on the form, read-only, so the header can show the token number when the X-ray
        // order brings it; Back leaves the form.
        viewModel.onSaveSuccessHandled()
    }

    /** Token row of the patient header; the spinner is the X-ray card's "Fetching result…" one. */
    private fun renderTokenState(state: TbTokenRules.TokenState) {
        (binding.ivTokenFetching.drawable as? CircularProgressDrawable)?.stop()
        binding.ivTokenFetching.setImageDrawable(null)
        binding.llTokenFetching.visibility = View.GONE
        binding.tvTokenNumber.visibility = View.GONE
        when (state) {
            TbTokenRules.TokenState.Hidden -> Unit
            TbTokenRules.TokenState.Loading -> {
                binding.ivTokenFetching.setImageDrawable(
                    CircularProgressDrawable(requireContext()).apply {
                        setStyle(CircularProgressDrawable.DEFAULT)
                        setColorSchemeColors(
                            ContextCompat.getColor(requireContext(), android.R.color.holo_orange_dark)
                        )
                        start()
                    }
                )
                binding.llTokenFetching.visibility = View.VISIBLE
            }
            is TbTokenRules.TokenState.Ready -> {
                binding.tvTokenNumber.text = getString(R.string.tb_token_number, state.tokenId.toString())
                binding.tvTokenNumber.visibility = View.VISIBLE
            }
        }
    }

    private fun validateCurrentPage(): Boolean {
        val result = binding.form.rvInputForm.adapter?.let {
            (it as FormInputAdapter).validateInput(resources, binding.form.rvInputForm)
        } ?: -1
        Timber.d("Validation : $result")
        return result == -1
    }

    private fun captureGeolocation() {
        if (ActivityCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            fetchLocation()
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || shouldShowRequestPermissionRationale(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        ) {
            requestLocationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        } else {
            requestLocationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchLocation() {
        val locationManager =
            requireContext().getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val location = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        location?.let {
            viewModel.capturedLatitude = it.latitude
            viewModel.capturedLongitude = it.longitude
        }
    }

    override fun onStart() {
        super.onStart()
        activity?.let {
            when (it) {
//                is VolunteerActivity -> it.updateActionBar(
//                    R.drawable.ic__ncd,
//                    getString(R.string.tb_screening_form)
//                ).also { _ -> it.setToolbarNavigationVisible(!viewModel.autoFlow) }

                is VolunteerActivity -> it.updateActionBar(
                    R.drawable.ic__ncd,
                    getString(R.string.tb_screening_form)
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Always show back button — matches VitalScreen behaviour.
        // autoFlow only controls the forward-chain (auto-navigate to General OPD
        // after submit), not whether the user can go back.
        applyAutoFlowBackPolicyOnResume(
            isAutoFlow = viewModel.autoFlow,
            allowBack = true
        )
        viewLifecycleOwner.lifecycleScope.launch {
            if (!viewModel.refreshAutoSelectedRiskFactors()) return@launch
            val index = viewModel.getIndexOfKeyPopulationRiskFactors()
            if (index >= 0) {
                binding.form.rvInputForm.adapter?.notifyItemChanged(index)
            }
        }
    }

    override fun onDestroyView() {
        (binding.ivTokenFetching.drawable as? CircularProgressDrawable)?.stop()
        super.onDestroyView()
        _binding = null
    }

}
