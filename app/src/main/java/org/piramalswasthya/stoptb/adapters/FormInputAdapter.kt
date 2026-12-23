package org.piramalswasthya.stoptb.adapters

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Context.INPUT_METHOD_SERVICE
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.text.Editable
import android.text.InputFilter
import android.text.InputFilter.AllCaps
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.children
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.ViewHolder
import org.piramalswasthya.stoptb.utils.scrollToFormValidationError
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.TbHistory
import org.piramalswasthya.stoptb.databinding.LayoutMultiFileUploadBinding
import org.piramalswasthya.stoptb.databinding.LayoutUploafFormBinding
import org.piramalswasthya.stoptb.databinding.RvItemFormAgePickerViewV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormBtnBinding
import org.piramalswasthya.stoptb.databinding.RvItemFormCheckV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormDatepickerV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormDropdownV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormEditTextV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormHeadlineV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormImageViewV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormNumberPickerBinding
import org.piramalswasthya.stoptb.databinding.RvItemFormRadioV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormStatusIndicatorBinding
import org.piramalswasthya.stoptb.databinding.RvItemFormTextViewV2Binding
import org.piramalswasthya.stoptb.databinding.RvItemFormTimepickerV2Binding
import org.piramalswasthya.stoptb.helpers.Konstants
import org.piramalswasthya.stoptb.helpers.getDateString
import org.piramalswasthya.stoptb.helpers.isInternetAvailable
import org.piramalswasthya.stoptb.model.AgeUnitDTO
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.InputType
import org.piramalswasthya.stoptb.model.InputType.AGE_PICKER
import org.piramalswasthya.stoptb.model.InputType.CHECKBOXES
import org.piramalswasthya.stoptb.model.InputType.DATE_PICKER
import org.piramalswasthya.stoptb.model.InputType.DROPDOWN
import org.piramalswasthya.stoptb.model.InputType.EDIT_TEXT
import org.piramalswasthya.stoptb.model.InputType.HEADLINE
import org.piramalswasthya.stoptb.model.InputType.IMAGE_VIEW
import org.piramalswasthya.stoptb.model.InputType.RADIO
import org.piramalswasthya.stoptb.model.InputType.STATUS_INDICATOR
import org.piramalswasthya.stoptb.model.InputType.TEXT_VIEW
import org.piramalswasthya.stoptb.model.InputType.TIME_PICKER
import org.piramalswasthya.stoptb.model.InputType.values
import org.piramalswasthya.stoptb.ui.home_activity.all_ben.new_ben_registration.AgePickerDialog
import org.piramalswasthya.stoptb.ui.home_activity.all_ben.new_ben_registration.ben_form.NewBenRegViewModel.Companion.isOtpVerified
import org.piramalswasthya.stoptb.utils.HelperUtil
import org.piramalswasthya.stoptb.utils.HelperUtil.findFragmentActivity
import org.piramalswasthya.stoptb.utils.HelperUtil.getAgeStrFromAgeUnit
import org.piramalswasthya.stoptb.utils.HelperUtil.getDobFromAge
import org.piramalswasthya.stoptb.utils.HelperUtil.getLongFromDate
import org.piramalswasthya.stoptb.utils.HelperUtil.updateAgeDTO
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private fun parseFormDate(value: String?): Calendar? {
    if (value.isNullOrBlank()) return null
    val parsedDate = runCatching {
        SimpleDateFormat("dd-MM-yyyy", Locale.ENGLISH).apply { isLenient = false }
            .parse(value.trim())
    }.getOrNull() ?: return null
    return Calendar.getInstance().apply { time = parsedDate }
}

private fun DatePickerDialog.showOnlyOkButton() {
    setOnShowListener {
        getButton(DialogInterface.BUTTON_POSITIVE)?.apply {
            visibility = View.VISIBLE
            setText(android.R.string.ok)
            setTextColor(Color.rgb(0, 121, 107))
        }
        getButton(DialogInterface.BUTTON_NEGATIVE)?.visibility = View.GONE
        getButton(DialogInterface.BUTTON_NEUTRAL)?.visibility = View.GONE
    }
}

class FormInputAdapter(
    private val imageClickListener: ImageClickListener? = null,
    private val ageClickListener: AgeClickListener? = null,
    private val sendOtpClickListener: SendOtpClickListener? = null,
    private val formValueListener: FormValueListener? = null,
    private val pencilEditClickListener: PencilEditClickListener? = null,
    var isEnabled: Boolean = true,
    private val selectImageClickListener: SelectUploadImageClickListener? = null,
    private val viewDocumentListner: ViewDocumentOnClick? = null,
    var  fileList: MutableList<Uri>? = null,
) : ListAdapter<FormElement, ViewHolder>(FormInputDiffCallBack) {
    var disableUpload = false

    object FormInputDiffCallBack : DiffUtil.ItemCallback<FormElement>() {
        override fun areItemsTheSame(oldItem: FormElement, newItem: FormElement) =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: FormElement, newItem: FormElement): Boolean {
            Timber.d("${oldItem.id} error:${oldItem.errorText} value:${oldItem.value}")
            return oldItem.errorText == newItem.errorText &&
                    oldItem.value == newItem.value &&
                    oldItem.isEnabled == newItem.isEnabled &&
                    oldItem.required == newItem.required &&
                    oldItem.title == newItem.title
        }
    }


    class EditTextInputViewHolder private constructor(private val binding: RvItemFormEditTextV2Binding) :
        ViewHolder(binding.root) {

        private var currentWatcher: TextWatcher? = null   // ADD THIS

        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormEditTextV2Binding.inflate(layoutInflater, parent, false)
                return EditTextInputViewHolder(binding)
            }
        }
        fun bind(item: FormElement, isEnabled: Boolean, formValueListener: FormValueListener?, pencilEditClickListener: PencilEditClickListener? = null) {            val effectiveEnabled = isEnabled && item.isEnabled

            currentWatcher?.let { binding.et.removeTextChangedListener(it) }
            currentWatcher = null

            val isReadOnlyUnavailableContact =
                item.title.equals("Contact Number", ignoreCase = true) &&
                        !item.required &&
                        item.value == "9999999999"
            Timber.d("binding triggered!!! $effectiveEnabled ${item.id}")
            if (!effectiveEnabled) {
                binding.et.clearFocus()
                // Keep the TextInputLayout itself enabled when it has a pencil-edit affordance,
                // otherwise Material disables the end icon along with the whole layout and the
                // pencil becomes visible but untappable. Only the inner EditText stays locked.
                binding.tilEditText.isEnabled = item.hasPencilEdit
                binding.et.isEnabled = false
                binding.et.isClickable = false
                binding.et.isFocusable = false
                binding.et.isFocusableInTouchMode = false
                binding.et.isCursorVisible = false
                if (item.hasPencilEdit) {
                    binding.tilEditText.isEndIconVisible = true
                    binding.tilEditText.endIconDrawable =
                        ContextCompat.getDrawable(binding.root.context, android.R.drawable.ic_menu_edit)
                    binding.tilEditText.setEndIconOnClickListener {
                        pencilEditClickListener?.onPencilClick(item)
                    }
                } else {
                    binding.tilEditText.endIconDrawable = null
                    binding.tilEditText.setEndIconOnClickListener(null)
                }
                handleHintLength(item)
                binding.form = item
                binding.et.setText(item.value)
                binding.executePendingBindings()
                binding.et.isEnabled = false
                binding.et.isClickable = false
                binding.et.isFocusable = false
                binding.et.isFocusableInTouchMode = false
                binding.et.isCursorVisible = false
                return
            } else {
                binding.tilEditText.isEnabled = true
                binding.et.isEnabled = true
                binding.et.isClickable = true
                binding.et.isFocusable = true
                binding.et.isFocusableInTouchMode = true
                binding.et.isCursorVisible = true
            }
            if (isReadOnlyUnavailableContact) {
                binding.et.isClickable = false
                binding.et.isFocusable = false
                binding.et.isFocusableInTouchMode = false
                binding.et.isCursorVisible = false
            }
            if (isOtpVerified && item.id == 44 && item.title.equals("Contact Number")) {
                binding.et.isClickable = false
                binding.et.isFocusable = false
            }

            // ALWAYS rebuild from a clean baseline — don't append onto whatever filters
            // the previously-bound field left behind on this recycled view.
            val baseFilters = mutableListOf<InputFilter>()
            if (item.isAlphanumeric) {
                baseFilters.add(org.piramalswasthya.stoptb.configuration.AlphanumericInputFilter)
            }
            if (item.isAlphabetsOnly) {
                baseFilters.add(org.piramalswasthya.stoptb.configuration.AlphabetInputFilter)
            }
            if (item.etMaxLength > 0) baseFilters.add(InputFilter.LengthFilter(item.etMaxLength))
            if (item.allCaps) baseFilters.add(AllCaps())
            binding.et.filters = baseFilters.toTypedArray()

            binding.form = item
            if (item.errorText == null) binding.tilEditText.isErrorEnabled = false
            Timber.d("Bound EditText item ${item.title} with ${item.required}")
            binding.tilEditText.error = item.errorText
            handleHintLength(item)
            if (item.hasSpeechToText) {
                binding.tilEditText.endIconDrawable =
                    AppCompatResources.getDrawable(binding.root.context, R.drawable.ic_mic)
                binding.tilEditText.setEndIconOnClickListener {
                    formValueListener?.onValueChanged(item, Konstants.micClickIndex)
                }
            } else {
                binding.tilEditText.endIconDrawable = null
                binding.tilEditText.setEndIconOnClickListener(null)
            }


            //binding.et.setText(item.value.value)
            val textWatcher = object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?, start: Int, count: Int, after: Int
                ) {
                }

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                }

                override fun afterTextChanged(editable: Editable?) {
//                    editable?.length?.let {
//                        if (it > item.etMaxLength) {
////                            editable.delete(item.etMaxLength + 1, it)
//                            "This field cannot have more than ${item.etMaxLength} characters".let {
//                                item.errorText = it
//                                binding.tilEditText.error = it
//                            }
//                            return
//                        } else
//                            item.errorText = null
//                    }
                    // Ignore events if this view has since been rebound to a different field.
                    if (binding.form !== item) return
                    item.value = editable?.toString()
                    val emptyError = binding.root.context.getString(R.string.form_input_empty_error)
                    if (!item.value.isNullOrBlank() && item.errorText == emptyError) {
                        item.errorText = null
                        binding.tilEditText.isErrorEnabled = false
                        binding.tilEditText.error = null
                    }
                    Timber.d("editable : $editable Current value : ${item.value}  isNull: ${item.value == null} isEmpty: ${item.value == ""}")
                    formValueListener?.onValueChanged(item, -1)
                    if (item.errorText != binding.tilEditText.error) {
                        binding.tilEditText.isErrorEnabled = item.errorText != null
                        binding.tilEditText.error = item.errorText
                    }
                }
            }

            // ADD THIS — attach immediately and remember it, so it's not dependent on focus events.
            currentWatcher = textWatcher
            binding.et.addTextChangedListener(textWatcher)
            binding.et.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus){
                    binding.et.requestFocus()
                    // Already attached in bind(); remove first so focus never registers a duplicate
                    // that bind() can't fully detach when this view is recycled for another field.
                    binding.et.removeTextChangedListener(textWatcher)
                    binding.et.addTextChangedListener(textWatcher)
                    // Explicit show/hide, not toggleSoftInput(): a toggle flips the keyboard, so losing
                    // focus while it is closed (e.g. ticking "Mobile Number Not Available") opened it.
                    val imm =
                        binding.root.context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager?
                    imm?.showSoftInput(binding.et, InputMethodManager.SHOW_IMPLICIT)
                } else {
                    binding.et.removeTextChangedListener(textWatcher)
                    binding.et.clearFocus()
                    val imm =
                        binding.root.context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager?
                    imm?.hideSoftInputFromWindow(binding.et.windowToken, 0)
                }
            }
            binding.et.setOnEditorActionListener { v, actionId, _ ->
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                    actionId == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT) {
                    v.clearFocus()
                    val imm = v.context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager?
                    imm?.hideSoftInputFromWindow(v.windowToken, 0)
                    true
                } else false
            }
            binding.et.setOnKeyListener(View.OnKeyListener { v, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_ENTER && (event.action == KeyEvent.ACTION_UP || event.action == KeyEvent.ACTION_DOWN)) {
                    v.clearFocus()
                    return@OnKeyListener true
                }
                false
            })

//            item.errorText?.also { binding.tilEditText.error = it }
//                ?: run { binding.tilEditText.error = null }
//            val etFilters = mutableListOf<InputFilter>(InputFilter.LengthFilter(item.etMaxLength))
//            binding.et.inputType = item.etInputType
//            if (item.etInputType == InputType.TYPE_CLASS_TEXT && item.allCaps) {
//                etFilters.add(AllCaps())
//                etFilters.add(FormEditTextDefaultInputFilter)
//            }
//            else if(item.etInputType == InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
//                etFilters.add(DecimalDigitsInputFilter)
//            binding.et.filters = etFilters.toTypedArray()
            binding.executePendingBindings()
        }

        private fun handleHintLength(item: FormElement) {
            if (item.title.length > Konstants.editTextHintLimit) {
                binding.tvHint.visibility = View.VISIBLE
                binding.et.hint = null
                binding.tilEditText.hint = null
                binding.tilEditText.isHintEnabled = false
            } else {
                binding.tvHint.visibility = View.GONE
                binding.tilEditText.isHintEnabled = true
            }
        }
    }

    class DropDownInputViewHolder private constructor(private val binding: RvItemFormDropdownV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormDropdownV2Binding.inflate(layoutInflater, parent, false)
                return DropDownInputViewHolder(binding)
            }
        }

        fun bind(item: FormElement, isEnabled: Boolean, formValueListener: FormValueListener?) {
            binding.tilRvDropdown.clearFocus()
            binding.tilEditText.clearFocus()
            binding.et.clearFocus()
            binding.actvRvDropdown.clearFocus()
            binding.actvRvDropdown.showSoftInputOnFocus = false
            binding.form = item

            item.entries?.let { entries ->
                binding.actvRvDropdown.setAdapter(
                    android.widget.ArrayAdapter(binding.root.context, android.R.layout.simple_spinner_dropdown_item, entries)
                )
            }
            binding.actvRvDropdown.setText(item.value, false)

            if (item.errorText == null) {
                binding.tilRvDropdown.error = null
                binding.tilRvDropdown.isErrorEnabled = false
            }
            if (!isEnabled) {
                binding.tilRvDropdown.visibility = View.GONE
                binding.tilEditText.visibility = View.VISIBLE
                binding.et.isFocusable = false
                binding.et.isClickable = false
                binding.executePendingBindings()
                return
            }

            binding.tilRvDropdown.visibility = View.VISIBLE
            binding.tilEditText.visibility = View.GONE
            binding.et.isFocusable = true
            binding.et.isClickable = true

            binding.actvRvDropdown.setOnItemClickListener { _, _, index, _ ->
                hideKeyboardWithRetry()
                binding.actvRvDropdown.clearFocus()
                binding.root.parent?.requestDisallowInterceptTouchEvent(false)
                item.value = item.entries?.get(index)
                item.errorText = null
                binding.tilRvDropdown.error = null
                binding.tilRvDropdown.isErrorEnabled = false
                Timber.d("Item DD : $item")
                formValueListener?.onValueChanged(item, index)
                binding.tilRvDropdown.isErrorEnabled = item.errorText != null
                binding.tilRvDropdown.error = item.errorText
            }

            val openDropdown = View.OnClickListener {
                binding.root.context.findFragmentActivity()?.currentFocus?.clearFocus()
                hideKeyboardImmediately()
                binding.actvRvDropdown.showDropDown()
            }

            binding.actvRvDropdown.setOnClickListener(openDropdown)
            binding.tilRvDropdown.setEndIconOnClickListener(openDropdown)

            item.errorText?.let { binding.tilRvDropdown.error = it }
            binding.executePendingBindings()

        }

        private fun hideKeyboardImmediately() {
            val imm = binding.root.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
        }

        private fun hideKeyboardWithRetry() {
            val imm = binding.root.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

            imm.hideSoftInputFromWindow(binding.root.windowToken, 0)

            binding.root.postDelayed({
                imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
            }, 50)

            binding.root.postDelayed({
                imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
            }, 200)
        }

    }

    class RadioInputViewHolder private constructor(private val binding: RvItemFormRadioV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormRadioV2Binding.inflate(layoutInflater, parent, false)
                return RadioInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement, isEnabled: Boolean, formValueListener: FormValueListener?
        ) {
            val effectiveEnabled = isEnabled && item.isEnabled
            if (!effectiveEnabled) {
                binding.rg.isClickable = false
                binding.rg.isFocusable = false
            }
//            binding.rg.isEnabled = isEnabled
            binding.invalidateAll()
            binding.form = item

            binding.rg.removeAllViews()

            binding.rg.apply {
                item.entries?.let { items ->
                    val isVertical = item.orientation == LinearLayout.VERTICAL
                    orientation = item.orientation ?: LinearLayout.HORIZONTAL
                    weightSum = if (isVertical) 0f else items.size.toFloat()
                    items.forEachIndexed { index, it ->
                        val rdBtn = RadioButton(this.context)
                        rdBtn.layoutParams = RadioGroup.LayoutParams(
                            if (isVertical) RadioGroup.LayoutParams.MATCH_PARENT else RadioGroup.LayoutParams.WRAP_CONTENT,
                            RadioGroup.LayoutParams.WRAP_CONTENT,
                            if (isVertical) 0f else 1.0F
                        ).apply {
                            gravity = if (isVertical) Gravity.START else Gravity.CENTER_HORIZONTAL
                            if (isVertical && index > 0) {
                                topMargin = binding.root.resources.getDimensionPixelSize(R.dimen.padding_normal)
                            }
                        }
                        if (isVertical) {
                            rdBtn.gravity = Gravity.CENTER_VERTICAL or Gravity.START
                        }
                        rdBtn.id = View.generateViewId()
                        val colorStateList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            ColorStateList(
                                arrayOf(
                                    intArrayOf(-android.R.attr.state_checked),
                                    intArrayOf(android.R.attr.state_checked)
                                ), intArrayOf(
                                    binding.root.resources.getColor(
                                        android.R.color.darker_gray,
                                        binding.root.context.theme
                                    ),  // disabled
                                    binding.root.resources.getColor(
                                        android.R.color.darker_gray,
                                        binding.root.context.theme
                                    ) // enabled
                                )
                            )
                        } else {
                            ColorStateList(
                                arrayOf(
                                    intArrayOf(-android.R.attr.state_checked),
                                    intArrayOf(android.R.attr.state_checked)
                                ), intArrayOf(
                                    binding.root.resources.getColor(
                                        android.R.color.darker_gray,
                                        binding.root.context.theme
                                    ),  // disabled
                                    binding.root.resources.getColor(
                                        android.R.color.darker_gray,
                                        binding.root.context.theme
                                    ) // enabled
                                )
                            )
                        }

                        if (!effectiveEnabled) rdBtn.buttonTintList = colorStateList
                        rdBtn.text = it
                        addView(rdBtn)
                        if (item.value == it) rdBtn.isChecked = true
                        rdBtn.setOnCheckedChangeListener { _, b ->
                            if (b) {
                                binding.root.clearFocus()
                                val imm = binding.root.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                                imm.hideSoftInputFromWindow(binding.root.windowToken, 0)
                                item.value = it
                                if (item.hasDependants || item.hasAlertError) {
                                    Timber.d(
                                        "listener trigger : ${item.id} ${
                                            item.entries!!.indexOf(
                                                it
                                            )
                                        } $it"
                                    )
                                    formValueListener?.onValueChanged(
                                        item, item.entries!!.indexOf(it)
                                    )
                                }
                            }
                            item.errorText = null
                            binding.llContent.setBackgroundResource(0)
                        }
                    }
//                    item.value?.let { value ->
//                        children.forEach {
//                            if ((it as RadioButton).text == value) {
//                                clearCheck()
//                                check(it.id)
//                            }
//                        }
//                    }
                }
            }

            if (!effectiveEnabled) {
                binding.rg.children.forEach {
                    it.isClickable = false
                }
            }
            if (item.errorText != null) binding.llContent.setBackgroundResource(R.drawable.state_errored)
            else binding.llContent.setBackgroundResource(0)

            //item.errorText?.let { binding.rg.error = it }
            binding.executePendingBindings()
            val str = binding.tvNullable.text
//            val str = binding.tvNullableHr.text
            val spannableString = SpannableString(str)

            val colorSpan = ForegroundColorSpan(Color.parseColor("#B00020"))
            val sizeSpan = RelativeSizeSpan(1.2f)

            if (item.required && item.doubleStar) {
                spannableString.setSpan(
                    colorSpan,
                    str.length - 2,
                    str.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
//                spannableString.setSpan(sizeSpan, str.length - 2, str.length,Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                binding.tvNullable.text = spannableString
                binding.tvNullableHr.text = spannableString
            } else if (item.required) {
                spannableString.setSpan(
                    colorSpan,
                    str.length - 1,
                    str.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                )
//                spannableString.setSpan(sizeSpan, str.length - 1, str.length,Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                binding.tvNullableHr.text = spannableString
                binding.tvNullable.text = spannableString
            }

            val boldTitle = item.boldTitleOnYes && item.value == item.entries?.getOrNull(0)
            val titleStyle = if (boldTitle) Typeface.BOLD else Typeface.NORMAL
            binding.tvTitle.setTypeface(binding.tvTitle.typeface, titleStyle)
            binding.tvTitleHr.setTypeface(binding.tvTitleHr.typeface, titleStyle)
        }
    }

    class CheckBoxesInputViewHolder private constructor(private val binding: RvItemFormCheckV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormCheckV2Binding.inflate(layoutInflater, parent, false)
                return CheckBoxesInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement,
            isEnabled: Boolean,
            formValueListener: FormValueListener?
        ) {
            binding.form = item
            binding.llChecks.removeAllViews()
            val effectiveEnabled = isEnabled && item.isEnabled

            val selectedIndexes = item.value
                ?.split("|")
                ?.mapNotNull { it.toIntOrNull() }
                ?.toMutableSet()
                ?: mutableSetOf()

            if (item.showAsSingleSelectDialog) {
                bindSingleSelectDialog(item, effectiveEnabled, selectedIndexes, formValueListener)
                return
            }

            if (item.showAsMultiSelectDialog) {
                bindMultiSelectDialog(item, effectiveEnabled, selectedIndexes, formValueListener)
                return
            }

            binding.tvTitle.visibility = View.VISIBLE
            binding.llChecks.visibility = View.VISIBLE
            binding.tilMultiSelect.visibility = View.GONE

            item.entries?.forEachIndexed { index, text ->

                val cbx = CheckBox(binding.root.context)
                cbx.text = text
                cbx.isEnabled = effectiveEnabled
                cbx.isChecked = selectedIndexes.contains(index)
                cbx.setOnCheckedChangeListener { _, isChecked ->

                    if (isChecked) {
                        selectedIndexes.add(index)
                    } else {
                        selectedIndexes.remove(index)
                    }

                    item.value =
                        if (selectedIndexes.isEmpty()) null
                        else selectedIndexes.sorted().joinToString("|")

                    item.errorText = null
                    binding.clRi.setBackgroundResource(0)

                    val callbackIndex = if (isChecked) index else -(index + 1)
                    formValueListener?.onValueChanged(item, callbackIndex)
                }

                binding.llChecks.addView(cbx)
            }

            binding.executePendingBindings()
        }

        private fun bindSingleSelectDialog(
            item: FormElement,
            effectiveEnabled: Boolean,
            selectedIndexes: MutableSet<Int>,
            formValueListener: FormValueListener?
        ) {
            binding.tvTitle.visibility = View.GONE
            binding.llChecks.visibility = View.GONE
            binding.tilMultiSelect.visibility = View.VISIBLE
            binding.tilMultiSelect.hint = item.title
            binding.tilMultiSelect.isEnabled = effectiveEnabled
            binding.etMultiSelect.isEnabled = effectiveEnabled
            binding.etMultiSelect.isClickable = effectiveEnabled
            binding.etMultiSelect.isFocusable = false
            binding.etMultiSelect.setText(selectedIndexes.firstOrNull()?.let {
                item.entries?.getOrNull(it)
            }.orEmpty())
            binding.tilMultiSelect.error = item.errorText

            val showDialog = View.OnClickListener {
                if (!effectiveEnabled) return@OnClickListener
                showSearchableSingleSelectDialog(item, selectedIndexes, formValueListener)
            }
            binding.etMultiSelect.setOnClickListener(showDialog)
            binding.tilMultiSelect.setEndIconOnClickListener(showDialog)
            binding.executePendingBindings()
        }

        private fun showSearchableSingleSelectDialog(
            item: FormElement,
            selectedIndexes: MutableSet<Int>,
            formValueListener: FormValueListener?
        ) {
            val context = binding.root.context
            val labels = item.entries ?: emptyArray()
            if (labels.isEmpty()) return

            val density = context.resources.displayMetrics.density
            val maxListHeightPx = (context.resources.displayMetrics.heightPixels * 0.58f).toInt()
            val rowHeightPx = (48 * density).toInt()
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((20 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), 0)
            }
            val searchInput = EditText(context).apply {
                hint = context.getString(R.string.household_search)
                setSingleLine(true)
            }
            val listView = ListView(context)
            container.addView(
                searchInput,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            container.addView(
                listView,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0)
            )

            var filteredIndices = labels.indices.toList()
            lateinit var dialog: AlertDialog

            fun refreshFilteredList(query: String) {
                filteredIndices = labels.indices.filter { labels[it].contains(query, ignoreCase = true) }
                listView.adapter = ArrayAdapter(
                    context,
                    android.R.layout.simple_list_item_1,
                    filteredIndices.map { labels[it] }
                )
                listView.layoutParams = listView.layoutParams.apply {
                    height = minOf(filteredIndices.size * rowHeightPx, maxListHeightPx)
                }
            }

            refreshFilteredList("")
            listView.setOnItemClickListener { _, _, position, _ ->
                val selectedIndex = filteredIndices[position]
                selectedIndexes.clear()
                selectedIndexes.add(selectedIndex)
                item.value = selectedIndex.toString()
                item.errorText = null
                binding.tilMultiSelect.error = null
                binding.clRi.setBackgroundResource(0)
                binding.etMultiSelect.setText(labels[selectedIndex])
                formValueListener?.onValueChanged(item, selectedIndex)
                dialog.dismiss()
            }
            searchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    refreshFilteredList(s?.toString().orEmpty())
                }
            })

            dialog = AlertDialog.Builder(context)
                .setTitle(item.title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            dialog.show()
            dialog.window?.setLayout(
                (context.resources.displayMetrics.widthPixels * 0.9f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            val buttonPadding = (16 * density).toInt()
            val actionTextColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                background = null
                minWidth = 0
                minimumWidth = 0
                setTextColor(actionTextColor)
                setPadding(buttonPadding, 0, buttonPadding, 0)
            }
        }

        private fun bindMultiSelectDialog(
            item: FormElement,
            effectiveEnabled: Boolean,
            selectedIndexes: MutableSet<Int>,
            formValueListener: FormValueListener?
        ) {
            binding.tvTitle.visibility = View.GONE
            binding.llChecks.visibility = View.GONE
            binding.tilMultiSelect.visibility = View.VISIBLE
            val title = item.title ?: ""
            val hintText = when {
                item.required && item.doubleStar -> SpannableString("$title **").apply {
                    setSpan(
                        ForegroundColorSpan(Color.parseColor("#B00020")),
                        length - 2,
                        length,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                item.required -> SpannableString("$title *").apply {
                    setSpan(
                        ForegroundColorSpan(Color.parseColor("#B00020")),
                        length - 1,
                        length,
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                else -> title
            }
            binding.tilMultiSelect.hint = hintText
            binding.tilMultiSelect.isEnabled = effectiveEnabled
            binding.etMultiSelect.isEnabled = effectiveEnabled
            binding.etMultiSelect.isClickable = effectiveEnabled
            binding.etMultiSelect.isFocusable = false
            binding.etMultiSelect.setText(selectedIndexes.toDisplayText(item))
            binding.tilMultiSelect.error = item.errorText

            val showDialog = View.OnClickListener {
                if (!effectiveEnabled) return@OnClickListener
                val labels = item.entries ?: emptyArray()
                val checkedItems = BooleanArray(labels.size) { index -> selectedIndexes.contains(index) }

                if (item.enableSearchInMultiSelect) {
                    showSearchableMultiSelectDialog(
                        item,
                        labels,
                        checkedItems,
                        selectedIndexes,
                        formValueListener
                    )
                } else {
                    val dialog = AlertDialog.Builder(binding.root.context)
                        .setTitle(item.title)
                        .setMultiChoiceItems(labels, checkedItems) { dialogInterface, which, isChecked ->
                            applyExclusiveSelection(item, checkedItems, which, isChecked)

                            val listView = (dialogInterface as? AlertDialog)?.listView
                            checkedItems.indices.forEach { idx ->
                                listView?.setItemChecked(idx, checkedItems[idx])
                            }
                        }
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            applyMultiSelectResult(item, checkedItems, selectedIndexes, formValueListener)
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .create()

                    dialog.show()

                    dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                        background = null
                        setBackgroundColor(Color.TRANSPARENT)
                        setTextColor(
                            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.currentTextColor
                                ?: Color.BLACK
                        )
                    }

                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
                        background = null
                        setBackgroundColor(Color.TRANSPARENT)
                    }
                }
            }
            binding.etMultiSelect.setOnClickListener(showDialog)
            binding.tilMultiSelect.setEndIconOnClickListener(showDialog)
            binding.executePendingBindings()
        }

        private fun applyExclusiveSelection(
            item: FormElement,
            checkedItems: BooleanArray,
            which: Int,
            isChecked: Boolean
        ) {
            val exclusiveIndices = item.exclusiveOptionIndices ?: return
            if (isChecked && exclusiveIndices.contains(which)) {
                checkedItems.indices.forEach { idx ->
                    checkedItems[idx] = idx == which
                }
            } else if (isChecked && exclusiveIndices.isNotEmpty()) {
                exclusiveIndices.forEach { idx -> checkedItems[idx] = false }
                checkedItems[which] = true
            } else {
                checkedItems[which] = false
            }
        }

        private fun applyMultiSelectResult(
            item: FormElement,
            checkedItems: BooleanArray,
            selectedIndexes: MutableSet<Int>,
            formValueListener: FormValueListener?
        ) {
            selectedIndexes.clear()
            checkedItems.forEachIndexed { index, checked ->
                if (checked) selectedIndexes.add(index)
            }
            item.value =
                if (selectedIndexes.isEmpty()) null
                else selectedIndexes.sorted().joinToString("|")
            item.errorText = null
            binding.tilMultiSelect.error = null
            binding.clRi.setBackgroundResource(0)
            binding.etMultiSelect.setText(selectedIndexes.toDisplayText(item))
            formValueListener?.onValueChanged(item, -1)
        }

        private fun showSearchableMultiSelectDialog(
            item: FormElement,
            labels: Array<String>,
            checkedItems: BooleanArray,
            selectedIndexes: MutableSet<Int>,
            formValueListener: FormValueListener?
        ) {
            val context = binding.root.context
            val density = context.resources.displayMetrics.density
            val maxListHeightPx = (context.resources.displayMetrics.heightPixels * 0.58f).toInt()
            val rowHeightPx = (56 * density).toInt()
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((20 * density).toInt(), (8 * density).toInt(), (20 * density).toInt(), 0)
            }
            val searchInput = EditText(context).apply {
                hint = context.getString(R.string.household_search)
                setSingleLine(true)
            }
            val listView = ListView(context).apply {
                choiceMode = ListView.CHOICE_MODE_MULTIPLE
            }
            container.addView(
                searchInput,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            container.addView(
                listView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0
                )
            )

            var filteredIndices = labels.indices.toList()

            // Rows can wrap to several lines, so measure them rather than assuming rowHeightPx each.
            fun fitListHeight() {
                val adapter = listView.adapter ?: return
                val listHeight = if (listView.width > 0) {
                    val widthSpec = View.MeasureSpec.makeMeasureSpec(listView.width, View.MeasureSpec.EXACTLY)
                    val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                    var total = listView.dividerHeight * maxOf(adapter.count - 1, 0)
                    for (i in 0 until adapter.count) {
                        val row = adapter.getView(i, null, listView)
                        row.measure(widthSpec, heightSpec)
                        total += row.measuredHeight
                    }
                    total
                } else {
                    adapter.count * rowHeightPx
                }
                listView.layoutParams = listView.layoutParams.apply {
                    height = minOf(listHeight, maxListHeightPx)
                }
            }

            fun refreshFilteredList(query: String) {
                filteredIndices = labels.indices.filter { labels[it].contains(query, ignoreCase = true) }
                val adapter = object : ArrayAdapter<String>(context, 0, filteredIndices.map { labels[it] }) {
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                        val row = (convertView as? LinearLayout) ?: LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            minimumHeight = rowHeightPx
                            val horizontalPadding = (16 * density).toInt()
                            val verticalPadding = (8 * density).toInt()
                            setPadding(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding)

                            addView(CheckBox(context).apply {
                                isClickable = false
                                isFocusable = false
                            })
                            // WRAP_CONTENT so long labels grow the row instead of being clipped.
                            addView(TextView(context).apply {
                                gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                                setPadding((12 * density).toInt(), 0, 0, 0)
                            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                        }
                        val originalIndex = filteredIndices[position]
                        val checkbox = row.getChildAt(0) as CheckBox
                        val label = row.getChildAt(1) as TextView
                        checkbox.isChecked = checkedItems[originalIndex]
                        label.text = labels[originalIndex]
                        return row
                    }
                }
                listView.adapter = adapter
                filteredIndices.forEachIndexed { position, originalIndex ->
                    listView.setItemChecked(position, checkedItems[originalIndex])
                }
                // Keep the native button panel below the scrollable list on every screen size.
                fitListHeight()
            }

            refreshFilteredList("")
            // First pass runs before layout (width 0); re-measure once the real width is known.
            listView.post { fitListHeight() }

            listView.setOnItemClickListener { _, _, position, _ ->
                val originalIndex = filteredIndices[position]
                val newCheckedState = listView.isItemChecked(position)
                checkedItems[originalIndex] = newCheckedState
                applyExclusiveSelection(item, checkedItems, originalIndex, newCheckedState)
                // Update rows in place; setting a new adapter would reset the scroll to the top.
                filteredIndices.forEachIndexed { pos, idx ->
                    listView.setItemChecked(pos, checkedItems[idx])
                }
                (listView.adapter as? ArrayAdapter<*>)?.notifyDataSetChanged()
            }

            searchInput.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    refreshFilteredList(s?.toString().orEmpty())
                }
            })

            val dialog = AlertDialog.Builder(context)
                .setTitle(item.title)
                .setView(container)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    applyMultiSelectResult(item, checkedItems, selectedIndexes, formValueListener)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()

            dialog.window?.setLayout(
                (context.resources.displayMetrics.widthPixels * 0.9f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            val buttonPadding = (16 * density).toInt()
            val actionTextColor = ContextCompat.getColor(context, R.color.md_theme_light_primary)
            listOf(AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE).forEach { which ->
                dialog.getButton(which).apply {
                    // Match the original dialog's text-button actions and prevent overlap.
                    background = null
                    minWidth = 0
                    minimumWidth = 0
                    setTextColor(actionTextColor)
                    setPadding(buttonPadding, 0, buttonPadding, 0)
                }
            }
            (dialog.getButton(AlertDialog.BUTTON_NEGATIVE).layoutParams as? ViewGroup.MarginLayoutParams)
                ?.let { params ->
                    params.marginEnd = buttonPadding
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).layoutParams = params
                }
        }

        private fun Set<Int>.toDisplayText(item: FormElement): String =
            sorted()
                .mapNotNull { index -> item.entries?.getOrNull(index) }
                .joinToString(", ")

    }

    class ButtonInputViewHolder private constructor(private val binding: RvItemFormBtnBinding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormBtnBinding.inflate(layoutInflater, parent, false)
                return ButtonInputViewHolder(binding)
            }
        }

        fun bind(item: FormElement, isEnabled: Boolean, formValueListener: SendOtpClickListener?) {
            binding.form = item
            isOtpVerified(isEnabled, isInternetAvailable(binding.root.context))

            binding.generateOtp.setOnClickListener {
                formValueListener!!.onButtonClick(item,binding.generateOtp,binding.timerInSec,binding.tilEditText,isEnabled,bindingAdapterPosition,binding.et)
            }



        }

        private fun isOtpVerified(isEnabled: Boolean, internetAvailable: Boolean) {
            if(isOtpVerified) {
                binding.generateOtp.text = binding.generateOtp.resources.getString(R.string.verified)
                binding.generateOtp.isEnabled = isEnabled

            } else {
                binding.generateOtp.text = binding.generateOtp.resources.getString(R.string.send_otp)
                if (internetAvailable){
                    binding.generateOtp.isEnabled = isEnabled

                } else {
                    binding.generateOtp.isEnabled = !isEnabled

                }

            }
        }


    }



    class SelectUploadImageClickListener(private val selectImageClick: (formId: Int) -> Unit) {

        fun onSelectImageClick(form: FormElement) = selectImageClick(form.id)

    }

    class ViewDocumentOnClick(private val viewDocument: (formId: Int) -> Unit) {

        fun onViewDocumentClick(form: FormElement) = viewDocument(form.id)

    }

    class DatePickerInputViewHolder private constructor(private val binding: RvItemFormDatepickerV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormDatepickerV2Binding.inflate(layoutInflater, parent, false)
                return DatePickerInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement, isEnabled: Boolean, formValueListener: FormValueListener?
        ) {
            binding.form = item
            binding.invalidateAll()
            if (!isEnabled) {
                binding.et.isFocusable = false
                binding.et.isClickable = false
                binding.executePendingBindings()
                return
            }
            val today = Calendar.getInstance()
            var thisYear = today.get(Calendar.YEAR)
            var thisMonth = today.get(Calendar.MONTH)
            var thisDay = today.get(Calendar.DAY_OF_MONTH)

            item.errorText?.also { binding.tilEditText.error = it }
                ?: run { binding.tilEditText.error = null }
            binding.et.setOnClickListener {
                val activity = binding.et.context.findFragmentActivity()
                    ?: return@setOnClickListener
                val originalLocale = Locale.getDefault()
                HelperUtil.setEnLocaleForDatePicker(activity)

                parseFormDate(item.value)?.let { selectedDate ->
                    thisYear = selectedDate.get(Calendar.YEAR)
                    thisMonth = selectedDate.get(Calendar.MONTH)
                    thisDay = selectedDate.get(Calendar.DAY_OF_MONTH)
                }
                val initial = Calendar.getInstance().apply {
                    set(Calendar.YEAR, thisYear)
                    set(Calendar.MONTH, thisMonth)
                    set(Calendar.DAY_OF_MONTH, thisDay)
                }
                val minCal = item.min?.let { Calendar.getInstance().apply { timeInMillis = it } }
                val maxCal = item.max?.let { Calendar.getInstance().apply { timeInMillis = it } }
                when {
                    minCal != null && initial.before(minCal) -> {
                        thisYear = minCal.get(Calendar.YEAR)
                        thisMonth = minCal.get(Calendar.MONTH)
                        thisDay = minCal.get(Calendar.DAY_OF_MONTH)
                    }
                    maxCal != null && initial.after(maxCal) -> {
                        thisYear = maxCal.get(Calendar.YEAR)
                        thisMonth = maxCal.get(Calendar.MONTH)
                        thisDay = maxCal.get(Calendar.DAY_OF_MONTH)
                    }
                }
                val datePickerDialog = DatePickerDialog(
                    it.context, R.style.AppSpinnerDatePickerDialog, { _, year, month, day ->
                        val millis = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, day)
                        }.timeInMillis
                        if (item.min != null && millis < item.min!!) {
                            item.value = getDateString(item.min)
                        } else if (item.max != null && millis > item.max!!)
                            item.value = getDateString(item.max)
                        else
                            item.value = getDateString(millis)
                        binding.invalidateAll()
                        if (item.hasDependants) formValueListener?.onValueChanged(item, -1)
                    }, thisYear, thisMonth, thisDay
                )
                runCatching {
                    datePickerDialog.datePicker.calendarViewShown = false
                    datePickerDialog.datePicker.spinnersShown = true
                }
                datePickerDialog.showOnlyOkButton()
                item.errorText = null
                binding.tilEditText.error = null
                val effectiveMin = item.min
                val effectiveMax = item.max
                when {
                    effectiveMin != null && effectiveMax != null && effectiveMin > effectiveMax -> {
                        datePickerDialog.datePicker.minDate = effectiveMax
                        datePickerDialog.datePicker.maxDate = effectiveMax
                    }
                    else -> {
                        effectiveMin?.let { datePickerDialog.datePicker.minDate = it }
                        effectiveMax?.let { datePickerDialog.datePicker.maxDate = it }
                    }
                }
                if (item.showYearFirstInDatePicker)
                    datePickerDialog.datePicker.touchables[0].performClick()
                datePickerDialog.show()
                datePickerDialog.setOnDismissListener {
                    HelperUtil.setOriginalLocaleForDatePicker(activity,originalLocale)
                }
            }
            binding.executePendingBindings()

        }
    }

    class TimePickerInputViewHolder private constructor(private val binding: RvItemFormTimepickerV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormTimepickerV2Binding.inflate(layoutInflater, parent, false)
                return TimePickerInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement, isEnabled: Boolean
        ) {
            binding.form = item
            binding.et.isEnabled = isEnabled
            binding.et.setOnClickListener {
                val hour: Int
                val minute: Int
                if (item.value == null) {
                    val currentTime = Calendar.getInstance()
                    hour = currentTime.get(Calendar.HOUR_OF_DAY)
                    minute = currentTime.get(Calendar.MINUTE)
                } else {
                    hour = item.value!!.substringBefore(":").toInt()
                    minute = item.value!!.substringAfter(":").toInt()
                    Timber.d("Time picker hour min : $hour $minute")
                }
                val mTimePicker = TimePickerDialog(it.context, { _, hourOfDay, minuteOfHour ->
                    item.value = "$hourOfDay:$minuteOfHour"
                    binding.invalidateAll()

                }, hour, minute, false)
                mTimePicker.setTitle("Select Time")
                mTimePicker.show()
            }
            binding.executePendingBindings()

        }
    }

    class TextViewInputViewHolder private constructor(private val binding: RvItemFormTextViewV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormTextViewV2Binding.inflate(layoutInflater, parent, false)
                return TextViewInputViewHolder(binding)
            }
        }

        fun bind(item: FormElement) {
            binding.form = item
            binding.executePendingBindings()
        }
    }

    class ImageViewInputViewHolder private constructor(private val binding: RvItemFormImageViewV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormImageViewV2Binding.inflate(layoutInflater, parent, false)
                return ImageViewInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement, clickListener: ImageClickListener?, isEnabled: Boolean
        ) {
            binding.form = item
            if (isEnabled) {
                binding.clickListener = clickListener
                if (item.errorText != null) binding.clRi.setBackgroundResource(R.drawable.state_errored)
                else binding.clRi.setBackgroundResource(0)
            }
            binding.executePendingBindings()

        }
    }

    class AgePickerViewInputViewHolder private constructor(private val binding: RvItemFormAgePickerViewV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding =
                    RvItemFormAgePickerViewV2Binding.inflate(layoutInflater, parent, false)
                return AgePickerViewInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement, isEnabled: Boolean, formValueListener: FormValueListener?
        ) {
            binding.form = item
            binding.invalidateAll()
            val agePicker = AgePickerDialog(binding.root.context)

            val calDob = Calendar.getInstance()
            val ageUnitDTO = AgeUnitDTO(0, 0, 0)
            val isOk = true
            item.value?.let {
                calDob.timeInMillis = getLongFromDate(it)
                updateAgeDTO(ageUnitDTO, calDob)
                binding.etNum.setText(getAgeStrFromAgeUnit(ageUnitDTO))

            }

            if (isEnabled) {
                binding.etNum.setOnClickListener {
                    val calNow = Calendar.getInstance()
                    val calMin = Calendar.getInstance()
                    val calMax = Calendar.getInstance()
                    item.min?.let {
                        calMin.timeInMillis = it
                    }
                    item.max?.let {
                        calMax.timeInMillis = it
                    }

                    agePicker.setLimitsAndShow(
                        calNow.get(Calendar.YEAR) - calMax.get(Calendar.YEAR),
                        calNow.get(Calendar.YEAR) - calMin.get(Calendar.YEAR),
                        0,
                        11,
                        0,
                        30,
                        ageUnitDTO,
                        isOk
                    )
                }
                agePicker.setOnDismissListener {
                    if (!agePicker.consumeSelectionConfirmed()) return@setOnDismissListener
                    binding.etNum.setText(getAgeStrFromAgeUnit(ageUnitDTO))
                    calDob.timeInMillis =
                        getDobFromAge(ageUnitDTO)
                    binding.etDate.setText(getDateString(calDob.timeInMillis))
                    item.value = getDateString(calDob.timeInMillis)
                    item.errorText = null
                    binding.tilEditTextDate.error = null
                    binding.tilEditTextNum.error = null
                    if (item.hasDependants) formValueListener?.onValueChanged(item, -1)
                }
            }


            if (!isEnabled) {
                binding.etDate.isFocusable = false
                binding.etNum.isFocusable = false
                binding.etDate.isClickable = false
                binding.etNum.isClickable = false
                binding.executePendingBindings()
                return
            }
            val today = Calendar.getInstance()
            var thisYear = today.get(Calendar.YEAR)
            var thisMonth = today.get(Calendar.MONTH)
            var thisDay = today.get(Calendar.DAY_OF_MONTH)

            item.errorText?.also {
                binding.tilEditTextDate.error = it
                binding.tilEditTextNum.error = it
            } ?: run {
                binding.tilEditTextDate.error = null
                binding.tilEditTextNum.error = null
            }
            binding.etDate.setOnClickListener {
                val activity = binding.etDate.context.findFragmentActivity()
                    ?: return@setOnClickListener
                val originalLocale = Locale.getDefault()
                HelperUtil.setEnLocaleForDatePicker(activity)
                val yesterdayMax = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                    add(Calendar.MILLISECOND, -1)
                }.timeInMillis
                val effectiveMin = item.min
                val effectiveMax = item.max?.coerceAtMost(yesterdayMax) ?: yesterdayMax

                parseFormDate(item.value)?.let { selectedDate ->
                    thisYear = selectedDate.get(Calendar.YEAR)
                    thisMonth = selectedDate.get(Calendar.MONTH)
                    thisDay = selectedDate.get(Calendar.DAY_OF_MONTH)
                }
                val datePickerDialog = DatePickerDialog(
                    it.context, R.style.AppSpinnerDatePickerDialog, { _, year, month, day ->
                        val millisCal = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, day)
                        }
                        val millis = millisCal.timeInMillis
                        if (effectiveMin != null && millis < effectiveMin) {
                            item.value = getDateString(effectiveMin)
                        } else if (millis > effectiveMax)
                            item.value = getDateString(effectiveMax)
                        else
                            item.value = getDateString(millis)

                        updateAgeDTO(ageUnitDTO, millisCal)
                        binding.etNum.setText(getAgeStrFromAgeUnit(ageUnitDTO))
                        binding.invalidateAll()
                        if (item.hasDependants) formValueListener?.onValueChanged(item, -1)
                    }, thisYear, thisMonth, thisDay
                )
                runCatching {
                    datePickerDialog.datePicker.calendarViewShown = false
                    datePickerDialog.datePicker.spinnersShown = true
                }
                datePickerDialog.showOnlyOkButton()
                item.errorText = null
                binding.tilEditTextDate.error = null
                when {
                    effectiveMin != null && effectiveMax != null && effectiveMin > effectiveMax -> {
                        datePickerDialog.datePicker.minDate = effectiveMax
                        datePickerDialog.datePicker.maxDate = effectiveMax
                    }
                    else -> {
                        effectiveMin?.let { datePickerDialog.datePicker.minDate = it }
                        effectiveMax?.let { datePickerDialog.datePicker.maxDate = it }
                    }
                }
                if (item.showYearFirstInDatePicker)
                    datePickerDialog.datePicker.touchables[0].performClick()
                datePickerDialog.show()
                datePickerDialog.setOnDismissListener {
                    HelperUtil.setOriginalLocaleForDatePicker(activity,originalLocale)
                }
            }
            binding.executePendingBindings()

        }

    }

    class HeadlineViewHolder private constructor(private val binding: RvItemFormHeadlineV2Binding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormHeadlineV2Binding.inflate(layoutInflater, parent, false)
                return HeadlineViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement,
            formValueListener: FormValueListener?,
        ) {
            binding.form = item
            if (item.subtitle == null)
                binding.textView8.visibility = View.GONE
            formValueListener?.onValueChanged(item, -1)
            binding.executePendingBindings()

        }
    }

    class ImageClickListener(private val imageClick: (formId: Int) -> Unit) {
        fun onImageClick(form: FormElement) = imageClick(form.id)
    }

    class PencilEditClickListener(private val pencilClick: (formId: Int) -> Unit) {
        fun onPencilClick(form: FormElement) = pencilClick(form.id)
    }

    class SendOtpClickListener(private val btnClick: (formId: Int,generateOtp:MaterialButton,timerInsec: TextView,tilEditText:TextInputLayout, isEnabled: Boolean,adapterPosition:Int,otpField: TextInputEditText) -> Unit) {

        fun onButtonClick(
            form: FormElement,
            generateOtp: MaterialButton,
            timerInSec: TextView,
            tilEditText: TextInputLayout,
            isEnabled: Boolean,
            adapterPosition: Int,
            otpField: TextInputEditText
        ) = btnClick(form.id,generateOtp,timerInSec,tilEditText,isEnabled,adapterPosition,otpField)

    }

    class AgeClickListener(private val ageClick: (formId: Int) -> Unit) {

        fun onAgeClick(form: FormElement) = ageClick(form.id)

    }

    class FormValueListener(private val valueChanged: (id: Int, value: Int) -> Unit) {

        fun onValueChanged(form: FormElement, index: Int) {
            valueChanged(form.id, index)

        }

    }
    class NumberPickerInputViewHolder private constructor(
        private val binding: RvItemFormNumberPickerBinding
    ) : ViewHolder(binding.root) {

        private var textWatcher: TextWatcher? = null
        private var internalUpdate = false

        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormNumberPickerBinding.inflate(layoutInflater, parent, false)
                return NumberPickerInputViewHolder(binding)
            }
        }

        fun bind(
            item: FormElement,
            isEnabled: Boolean,
            formValueListener: FormValueListener?
        ) {
            val questionStyle = item.numberPickerQuestionStyle
            if (questionStyle) {
                // Detach the previous watcher before the bound text is set below.
                textWatcher?.let { binding.etNumberInput.removeTextChangedListener(it) }
            }
            binding.form = item
            applyLayoutStyle(item)

            binding.etNumberInput.isEnabled = isEnabled
            binding.btnDecrement.isEnabled = isEnabled
            binding.btnIncrement.isEnabled = isEnabled
            binding.containerNumberPickerCard.alpha = if (isEnabled) 1f else 0.5f
            if (!isEnabled) {
                hideError()
                return
            }

            val minValue = item.min?.toInt() ?: 0
            val maxValue = item.max?.toInt()
            val allowNegative = item.minDecimal != null && item.minDecimal!! < 0

//            binding.etNumberInput.setText(minValue.toString())
//            binding.etNumberInput.setSelection(binding.etNumberInput.text!!.length)
            var currentValue = item.value?.toIntOrNull() ?: minValue

            textWatcher?.let { binding.etNumberInput.removeTextChangedListener(it) }

            textWatcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                    // No action required for this implementation.
                    // This method is implemented to satisfy the interface contract.


                }

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    // No action required for this implementation.
                    // This method is implemented to satisfy the interface contract.

                }




                override fun afterTextChanged(editable: Editable?) {

                    if (internalUpdate) return
                    // Empty / non-numeric text: default picker treats it as mid-typing (hint only, keeps
                    // the last valid number). Question style clears the answer so Submit is blocked.
                    if (editable.isNullOrBlank()) {
                        val msg = binding.root.resources.getString(R.string.value_cannot_be_empty)
                        // Question style: an empty box is no answer, so Submit must not save the old number.
                        if (questionStyle) clearValue(item, msg)
                        showError(msg)
                        return
                    }

                    val inputValue = editable.toString().toIntOrNull()
                    if (inputValue == null) {
                        val msg = binding.root.resources.getString(R.string.enter_a_valid_number)
                        if (questionStyle) clearValue(item, msg)
                        showError(msg)
                        return
                    }

                    val validated = validateValue(inputValue, minValue, maxValue, allowNegative)

                    if (validated != inputValue) {
                        val msg = if (maxValue != null)
                            binding.root.resources.getString(R.string.allowed_range, minValue, maxValue)
                        else
                            binding.root.resources.getString(R.string.minimum_allowed_value, minValue)
                        item.errorText = msg
                        showError(msg)

                        if (questionStyle) {
                            // Keep what was typed; the error stays until it is fixed and blocks Submit.
                            item.value = inputValue.toString()
                            return
                        }

                        updateDisplay(validated)
                        updateValue(validated, item, formValueListener)
                        return
                    }

                    item.errorText = null
                    hideError()

                    currentValue = validated
                    updateValue(currentValue, item, formValueListener)
                }
            }

            // Question style: no number until the user picks one; the empty box shows the grey hint.
            if (questionStyle && item.value.isNullOrBlank()) showEmpty() else updateDisplay(currentValue)
            // The box now shows a valid number, so any error left from an earlier edit is stale.
            val shownValue = item.value?.toIntOrNull()
            // Question style keeps an out-of-range value, so its error is stale only once in range.
            if (item.errorText != null && shownValue != null && (!questionStyle ||
                        validateValue(shownValue, minValue, maxValue, allowNegative) == shownValue)
            ) {
                item.errorText = null
                hideError()
            }

            binding.etNumberInput.addTextChangedListener(textWatcher)
            binding.etNumberInput.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus && binding.etNumberInput.text?.toString()?.toIntOrNull() == null) {
                    val lastValue = item.value?.toIntOrNull()
                    // Question style: leave a cleared box empty rather than showing an unsaved number.
                    if (questionStyle && lastValue == null) showEmpty()
                    else updateDisplay(lastValue ?: minValue)
                    // A range error on the restored value still applies; keep it visible.
                    val error = item.errorText
                    if (questionStyle && error != null) showError(error) else hideError()
                }
            }



            binding.btnDecrement.setOnClickListener {
                // Question style: the first step from an empty box picks the minimum.
                val current = item.value?.toIntOrNull()
                currentValue = if (questionStyle && current == null) minValue else (current ?: minValue) - 1
                currentValue = validateValue(currentValue, minValue, maxValue, allowNegative)
                // The step always lands in range, so an empty or out-of-range error no longer applies.
                if (questionStyle) item.errorText = null
                hideError()
                updateValue(currentValue, item, formValueListener)
                updateDisplay(currentValue)
            }

            binding.btnIncrement.setOnClickListener {
                val current = item.value?.toIntOrNull()
                currentValue = if (questionStyle && current == null) minValue else (current ?: minValue) + 1
                currentValue = validateValue(currentValue, minValue, maxValue, allowNegative)
                if (questionStyle) item.errorText = null
                hideError()
                updateValue(currentValue, item, formValueListener)
                updateDisplay(currentValue)
            }
        }


        private fun validateValue(value: Int, min: Int, max: Int?, allowNegative: Boolean): Int {
            var newValue = value

            if (!allowNegative && newValue < min) newValue = min
            if (max != null && newValue > max) newValue = max

            return newValue
        }

        private fun updateDisplay(value: Int) {
            internalUpdate = true
            binding.etNumberInput.setText(value.toString())
            binding.etNumberInput.setSelection(binding.etNumberInput.text!!.length)
            internalUpdate = false

        }

        private fun showEmpty() {
            internalUpdate = true
            binding.etNumberInput.setText("")
            internalUpdate = false
        }

        /** Question style: no answer while the box is empty or not a number; Submit is blocked. */
        private fun clearValue(item: FormElement, message: String) {
            item.value = null
            item.errorText = message
        }

        /** Default picker: bold centred title. Question style: like the other questions. */
        private fun applyLayoutStyle(item: FormElement) {
            val questionStyle = item.numberPickerQuestionStyle
            val label = binding.tvLabel
            if (questionStyle) {
                // Apply the bound title now so it can be replaced with the starred one.
                binding.executePendingBindings()
                label.setTypeface(Typeface.create(label.typeface, Typeface.NORMAL), Typeface.NORMAL)
                label.text = if (item.required) {
                    SpannableString("${item.title} *").apply {
                        setSpan(
                            ForegroundColorSpan(Color.parseColor("#B00020")),
                            length - 1, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                } else item.title
                binding.etNumberInput.filters = arrayOf(InputFilter.LengthFilter(item.etMaxLength))
                binding.etNumberInput.hint = binding.root.context.getString(R.string.number_picker_empty_hint)
            } else {
                label.setTypeface(label.typeface, Typeface.BOLD)
                binding.etNumberInput.filters = emptyArray()
                binding.etNumberInput.hint = null
            }
            (binding.containerNumberPickerCard.layoutParams as? ConstraintLayout.LayoutParams)?.let {
                it.horizontalBias = if (questionStyle) 0f else 0.5f
                binding.containerNumberPickerCard.layoutParams = it
            }
        }

        private fun updateValue(
            newValue: Int,
            item: FormElement,
            formValueListener: FormValueListener?
        ) {
            item.value = newValue.toString()
            formValueListener?.onValueChanged(item,newValue)
        }

        private fun showError(message: String) {
            binding.tvError.apply {
                text = message
                visibility = View.VISIBLE
            }
        }

        private fun hideError() {
            binding.tvError.visibility = View.GONE
        }
    }



    class StatusIndicatorViewHolder private constructor(
        private val binding: RvItemFormStatusIndicatorBinding
    ) : ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = RvItemFormStatusIndicatorBinding.inflate(layoutInflater, parent, false)
                return StatusIndicatorViewHolder(binding)
            }
        }

        fun bind(item: FormElement) {
            bind(item.title, item.value, item.entries)
        }

        fun bind(title: String, value: String?, entries: Array<String>?) {
            val context = binding.root.context
            val yes = entries?.getOrNull(0)
            val no = entries?.getOrNull(1)
            binding.tvStatusLabel.text = title
            when {
                // STOP-904: TB history, treatment or family contact reported.
                value == TbHistory.TB_CARE_STATUS -> showResolved(
                    label = context.getString(R.string.tb_status_tb_care),
                    detail = context.getString(R.string.tb_status_tb_care_detail),
                    background = R.color.tb_status_tb_care,
                    icon = R.drawable.ic_exclamation_circle,
                    showDetail = true
                )
                matches(value, yes, "YES") -> showResolved(
                    label = context.getString(R.string.tb_status_asymptomatic),
                    detail = context.getString(R.string.tb_status_asymptomatic_detail),
                    background = R.color.tb_status_asymptomatic,
                    icon = R.drawable.ic_check_circle
                )
                matches(value, no, "NO") -> showResolved(
                    label = context.getString(R.string.tb_status_symptomatic),
                    detail = context.getString(R.string.tb_status_symptomatic_detail),
                    background = R.color.tb_status_symptomatic,
                    icon = R.drawable.ic_exclamation_circle
                )
                else -> showPending(context.getString(R.string.tb_symptom_status_pending))
            }
        }

        private fun matches(value: String?, localized: String?, stored: String): Boolean {
            if (value.isNullOrBlank()) return false
            return value.equals(localized, ignoreCase = true) || value.equals(stored, ignoreCase = true)
        }

        private fun showResolved(
            label: String,
            detail: String,
            background: Int,
            icon: Int,
            showDetail: Boolean = false
        ) {
            val context = binding.root.context
            val onBanner = ContextCompat.getColor(context, R.color.tb_status_on_banner)
            tintBanner(ContextCompat.getColor(context, background))
            val iconDrawable = AppCompatResources.getDrawable(context, icon)?.mutate()
            if (iconDrawable != null) {
                DrawableCompat.setTint(iconDrawable, onBanner)
                binding.ivStatusIcon.setImageDrawable(iconDrawable)
            }
            binding.ivStatusIcon.visibility = View.VISIBLE
            binding.tvStatusValue.text = label
            binding.tvStatusValue.setTextColor(onBanner)
            binding.tvStatusValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            binding.tvStatusValue.setTypeface(binding.tvStatusValue.typeface, Typeface.BOLD)
            binding.tvStatusDetail.visibility = if (showDetail) View.VISIBLE else View.GONE
            binding.tvStatusDetail.text = detail
            binding.tvStatusDetail.setTextColor(onBanner)
            binding.llStatusBanner.contentDescription = "${binding.tvStatusLabel.text}: $label. $detail"
        }

        private fun showPending(message: String) {
            val context = binding.root.context
            val pendingText = ContextCompat.getColor(context, R.color.tb_status_pending_text)
            tintBanner(ContextCompat.getColor(context, R.color.tb_status_pending_bg))
            binding.ivStatusIcon.visibility = View.GONE
            binding.tvStatusValue.text = message
            binding.tvStatusValue.setTextColor(pendingText)
            binding.tvStatusValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            binding.tvStatusValue.setTypeface(binding.tvStatusValue.typeface, Typeface.NORMAL)
            binding.tvStatusDetail.visibility = View.GONE
            binding.llStatusBanner.contentDescription = "${binding.tvStatusLabel.text}. $message"
        }

        private fun tintBanner(color: Int) {
            val background = AppCompatResources.getDrawable(
                binding.root.context,
                R.drawable.bg_symptom_status
            )?.mutate()
            if (background != null) {
                DrawableCompat.setTint(background, color)
                binding.llStatusBanner.background = background
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inputTypes = values()
        val safeType = inputTypes.getOrNull(viewType) ?: TEXT_VIEW

        return when (safeType) {
            EDIT_TEXT -> EditTextInputViewHolder.from(parent)
            DROPDOWN -> DropDownInputViewHolder.from(parent)
            RADIO -> RadioInputViewHolder.from(parent)
            DATE_PICKER -> DatePickerInputViewHolder.from(parent)
            TEXT_VIEW -> TextViewInputViewHolder.from(parent)
            IMAGE_VIEW -> ImageViewInputViewHolder.from(parent)
            CHECKBOXES -> CheckBoxesInputViewHolder.from(parent)
            TIME_PICKER -> TimePickerInputViewHolder.from(parent)
            HEADLINE -> HeadlineViewHolder.from(parent)
            AGE_PICKER -> AgePickerViewInputViewHolder.from(parent)
            InputType.BUTTON -> ButtonInputViewHolder.from(parent)
            InputType.FILE_UPLOAD -> FileUploadInputViewHolder.from(parent)
            InputType.NUMBER_PICKER -> NumberPickerInputViewHolder.from(parent)
            InputType.MULTIFILE_UPLOAD -> MultiFileUploadInputViewHolder.from(parent)
            STATUS_INDICATOR -> StatusIndicatorViewHolder.from(parent)
        }
    }

    fun updateFileList(newList: List<Uri>) {
        this.fileList?.addAll(newList)
        notifyDataSetChanged()
    }
    class MultiFileUploadInputViewHolder private constructor(private val binding: LayoutMultiFileUploadBinding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = LayoutMultiFileUploadBinding.inflate(layoutInflater, parent, false)
                return MultiFileUploadInputViewHolder(binding)
            }
        }

        private lateinit var fileAdapter: FileListAdapter

        fun bind(
            item: FormElement,
            clickListener: SelectUploadImageClickListener?,
            documentOnClick: ViewDocumentOnClick?,
            isEnabled: Boolean,
            fileList : MutableList<Uri>?
        ) {
            val items = fileList ?: mutableListOf()
            fileAdapter = FileListAdapter(items)
            binding.rvFiles.adapter = fileAdapter
            fileAdapter.updateFileList(items)
            fileAdapter.notifyDataSetChanged()

            binding.btnSelectFiles.isEnabled = isEnabled
            binding.btnSelectFiles.alpha = if (isEnabled) 1f else 0.5f

            binding.btnSelectFiles.setOnClickListener {
                clickListener?.onSelectImageClick(item)
            }
        }

    }



    class FileUploadInputViewHolder private constructor(private val binding: LayoutUploafFormBinding) :
        ViewHolder(binding.root) {
        companion object {
            fun from(parent: ViewGroup): ViewHolder {
                val layoutInflater = LayoutInflater.from(parent.context)
                val binding = LayoutUploafFormBinding.inflate(layoutInflater, parent, false)
                return FileUploadInputViewHolder(binding)
            }
        }


        fun bind(
            item: FormElement,
            clickListener: SelectUploadImageClickListener?,
            documentOnClick: ViewDocumentOnClick?,
            isEnabled: Boolean
        ) {
            binding.form = item
            binding.tvTitle.text = item.title
            binding.clickListener = clickListener
            binding.documentclickListener = documentOnClick
            binding.btnView.visibility = if (!item.value.isNullOrEmpty()) View.VISIBLE else View.GONE

            if (isEnabled) {
                binding.addFile.visibility = View.VISIBLE
//                binding.addFile.isEnabled = true
//                binding.addFile.alpha = 1f
            } else {
                binding.addFile.visibility = View.GONE
//                binding.addFile.isEnabled = false
//                binding.addFile.alpha = 0.5f
            }
        }

    }
    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
//        I was getting crash that's why i have moved this line inside try block
//        val isEnabled = if (isEnabled) item.isEnabled else false
        try {
            val isEnabled = if (isEnabled) item.isEnabled else false
            when (item.inputType) {
                EDIT_TEXT -> (holder as EditTextInputViewHolder).bind(
                    item, isEnabled, formValueListener, pencilEditClickListener
                )

                DROPDOWN -> (holder as DropDownInputViewHolder).bind(
                    item,
                    isEnabled,
                    formValueListener
                )

                RADIO -> (holder as RadioInputViewHolder).bind(item, isEnabled, formValueListener)
                DATE_PICKER -> (holder as DatePickerInputViewHolder).bind(
                    item, isEnabled, formValueListener
                )

                TEXT_VIEW -> (holder as TextViewInputViewHolder).bind(item)
                IMAGE_VIEW -> (holder as ImageViewInputViewHolder).bind(
                    item, imageClickListener, isEnabled
                )

                CHECKBOXES -> (holder as CheckBoxesInputViewHolder).bind(
                    item,
                    isEnabled,
                    formValueListener
                )

                TIME_PICKER -> (holder as TimePickerInputViewHolder).bind(item, isEnabled)
                HEADLINE -> (holder as HeadlineViewHolder).bind(item, formValueListener)
                AGE_PICKER -> (holder as AgePickerViewInputViewHolder).bind(
                    item,
                    isEnabled,
                    formValueListener
                )
                InputType.BUTTON -> (holder as ButtonInputViewHolder).bind(
                    item,
                    isEnabled,
                    sendOtpClickListener
                )

                InputType.FILE_UPLOAD -> (holder as FileUploadInputViewHolder).bind(item,selectImageClickListener,viewDocumentListner,isEnabled = !disableUpload)
                InputType.MULTIFILE_UPLOAD -> (holder as MultiFileUploadInputViewHolder).bind(item,selectImageClickListener,viewDocumentListner,isEnabled = !disableUpload,fileList)

                InputType.NUMBER_PICKER -> (holder as NumberPickerInputViewHolder).bind(
                    item, isEnabled, formValueListener
                )

                STATUS_INDICATOR -> (holder as StatusIndicatorViewHolder).bind(item)
            }
        } catch (e: Exception) {
            e.printStackTrace()

        }
    }

    //override fun getItemViewType(position: Int) = getItem(position).inputType.ordinal
    //THis changes done to solve crashalytics issue
    override fun getItemViewType(position: Int): Int {
        if (position < 0 || position >= itemCount) {
            return TEXT_VIEW.ordinal // fallback view type
        }

        val item = getItem(position) ?: return TEXT_VIEW.ordinal
        return item.inputType.ordinal
    }
    /**
     * Validation Result : -1 -> all good
     * else index of element creating trouble
     *
     * Required empty fields are always re-evaluated first. Previously, returning early on any
     * existing [FormElement.errorText] skipped this pass — e.g. after DOB click cleared its error,
     * another field could still hold stale errorText and submit would never re-set the DOB error.
     */
    fun validateInput(resources: Resources, formRecyclerView: RecyclerView? = null): Int {
        if (!isEnabled) return -1
        val emptyError = resources.getString(R.string.form_input_empty_error)
        var firstEmptyRequired = -1
        currentList.forEachIndexed { index, it ->
            if (!it.required && it.errorText == emptyError) {
                it.errorText = null
                notifyItemChanged(index)
            }
            if (it.inputType != TEXT_VIEW && it.required) {
                if (it.value.isNullOrBlank()) {
                    Timber.d("validateInput called for item $it, with index $index")
                    it.errorText = emptyError
                    notifyItemChanged(index)
                    if (firstEmptyRequired == -1) firstEmptyRequired = index
                } else if (it.errorText == emptyError) {
                    it.errorText = null
                    notifyItemChanged(index)
                }
            }
        }
        if (firstEmptyRequired != -1) {
            formRecyclerView?.scrollToFormValidationError(firstEmptyRequired)
            return firstEmptyRequired
        }
        currentList.forEachIndexed { index, it ->
            if (it.inputType != TEXT_VIEW && it.errorText != null) {
                Timber.d("validateInput existing error for ${it.title} at $index")
                notifyItemChanged(index)
                formRecyclerView?.scrollToFormValidationError(index)
                return index
            }
        }
        return -1
    }

    fun hasEmptyRequired(): Boolean {
        if (!isEnabled) return false
        return currentList.any { it.inputType != TEXT_VIEW && it.required && it.value.isNullOrBlank() }
    }

    /** Format errors on values the user did enter. Empty-required errors are ignored. */
    fun firstFormatErrorIndex(emptyError: String): Int {
        if (!isEnabled) return -1
        currentList.forEachIndexed { index, it ->
            if (it.inputType == TEXT_VIEW) return@forEachIndexed
            val error = it.errorText ?: return@forEachIndexed
            if (error == emptyError || it.value.isNullOrBlank()) return@forEachIndexed
            return index
        }
        return -1
    }



}
