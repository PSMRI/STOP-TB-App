package org.piramalswasthya.stoptb.ui.link_household

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.LinkHouseholdAgeRules
import org.piramalswasthya.stoptb.model.HouseholdBasicCache

/**
 * Dialogs of the "Link Household" flow, shared by the Non-HH list and the beneficiary form:
 * link-or-create choice, household search picker and relationship picker. Each screen keeps its
 * own data loading, linking and navigation.
 */
object LinkHouseholdDialog {

    data class HouseholdSearchItem(
        val displayText: String,
        val hhId: Long,
        val headName: String,
        val famName: String
    )

    fun searchItems(hhList: List<HouseholdBasicCache>): List<HouseholdSearchItem> = hhList.map { hh ->
        val headName = hh.household.family?.familyHeadName ?: "No Head Name"
        val famName = hh.household.family?.familyName ?: ""
        val displayText = "Head: $headName $famName (HH ID: ${hh.household.householdId})"
        HouseholdSearchItem(displayText, hh.household.householdId, headName, famName)
    }

    /** Households whose head name, family name or HH ID contains the (trimmed) query; all when blank. */
    fun filter(items: List<HouseholdSearchItem>, query: CharSequence?): List<HouseholdSearchItem> {
        val q = query.toString().trim()
        return if (q.isEmpty()) {
            items
        } else {
            items.filter { item ->
                item.headName.contains(q, ignoreCase = true) ||
                        item.famName.contains(q, ignoreCase = true) ||
                        item.hhId.toString().contains(q, ignoreCase = true)
            }
        }
    }

    /** "Link to Existing Household" / "Create New Household" choice. */
    fun showOptions(context: Context, onLinkExisting: () -> Unit, onCreateNew: () -> Unit) {
        val options = arrayOf("Link to Existing Household", "Create New Household")
        MaterialAlertDialogBuilder(context)
            .setTitle("Link Household")
            .setItems(options) { dialog, which ->
                dialog.dismiss()
                if (which == 0) onLinkExisting() else onCreateNew()
            }
            .show()
    }

    /** Shown instead of creating a household when the beneficiary is too young to be its head. */
    fun showHofMinAgeAlert(context: Context) {
        MaterialAlertDialogBuilder(context)
            .setMessage(R.string.link_hh_hof_min_age)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /** Searchable household list; [onSelected] gets the chosen household's id. */
    fun showHouseholdPicker(
        context: Context,
        searchItems: List<HouseholdSearchItem>,
        searchHint: String,
        onSelected: (hhId: Long) -> Unit,
    ) {
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val paddingPx = (16 * density).toInt()
            setPadding(paddingPx, paddingPx, paddingPx, 0)
        }

        val searchInput = EditText(context).apply {
            hint = searchHint
            setSingleLine(true)
            maxLines = 1
            val searchIcon = ContextCompat.getDrawable(context, android.R.drawable.ic_menu_search)
            setCompoundDrawablesWithIntrinsicBounds(searchIcon, null, null, null)
            compoundDrawablePadding = (8 * density).toInt()
            val p = (10 * density).toInt()
            setPadding(p, p, p, p)
        }
        container.addView(searchInput)

        val adapterList = searchItems.map { it.displayText }.toMutableList()
        val arrayAdapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, adapterList)

        var filteredItems = searchItems.toList()

        val listView = ListView(context).apply {
            adapter = arrayAdapter
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (300 * density).toInt()
            )
        }
        container.addView(listView)

        val tvEmptyResult = TextView(context).apply {
            text = "No matching result found"
            gravity = Gravity.CENTER
            visibility = View.GONE
            val p = (16 * density).toInt()
            setPadding(p, p, p, p)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
        }
        container.addView(tvEmptyResult)

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle("Select Household")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .create()

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filteredItems = filter(searchItems, s)
                arrayAdapter.clear()
                arrayAdapter.addAll(filteredItems.map { it.displayText })
                arrayAdapter.notifyDataSetChanged()

                if (filteredItems.isEmpty()) {
                    listView.visibility = View.GONE
                    tvEmptyResult.visibility = View.VISIBLE
                } else {
                    listView.visibility = View.VISIBLE
                    tvEmptyResult.visibility = View.GONE
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        listView.setOnItemClickListener { _, _, position, _ ->
            dialog.dismiss()
            if (position in filteredItems.indices) {
                onSelected(filteredItems[position].hhId)
            }
        }

        dialog.show()
    }

    /** "Select Relationship to HOF" list; [onSelected] gets the chosen relation. */
    fun showRelationshipPicker(
        context: Context,
        relations: List<LinkHouseholdAgeRules.LinkRelation>,
        onSelected: (LinkHouseholdAgeRules.LinkRelation) -> Unit,
    ) {
        MaterialAlertDialogBuilder(context)
            .setTitle("Select Relationship to HOF")
            .setItems(relations.map { it.label }.toTypedArray()) { dialog, index ->
                dialog.dismiss()
                onSelected(relations[index])
            }
            .show()
    }
}
