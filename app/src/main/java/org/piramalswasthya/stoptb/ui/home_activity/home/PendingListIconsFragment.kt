package org.piramalswasthya.stoptb.ui.home_activity.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import dagger.hilt.android.AndroidEntryPoint
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.adapters.IconGridAdapter
import org.piramalswasthya.stoptb.configuration.IconDataset
import org.piramalswasthya.stoptb.databinding.RvIconGridBinding
import org.piramalswasthya.stoptb.ui.volunteer.VolunteerActivity
import org.piramalswasthya.stoptb.utils.navigateSafe
import javax.inject.Inject

/** Pending List screen: one card per released pending list. */
@AndroidEntryPoint
class PendingListIconsFragment : Fragment() {

    @Inject
    lateinit var iconDataset: IconDataset

    private var _binding: RvIconGridBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = RvIconGridBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        binding.rvIconGrid.layoutManager = GridLayoutManager(
            context,
            requireContext().resources.getInteger(R.integer.icon_grid_span)
        )
        binding.rvIconGrid.adapter = IconGridAdapter(
            IconGridAdapter.GridIconClickListener { directions -> findNavController().navigateSafe(directions) },
            viewLifecycleOwner
        ).also { adapter ->
            adapter.submitList(iconDataset.getPendingListDataset(resources))
        }
    }

    override fun onStart() {
        super.onStart()
        (activity as? VolunteerActivity)?.updateActionBar(
            R.drawable.ic_pending_actions,
            getString(R.string.icon_title_pending_list)
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
