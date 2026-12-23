package org.piramalswasthya.stoptb.configuration

import android.content.Context
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.tb.TbReferralRules
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.BenBasicCache
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.InputType
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.utils.Log
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.utils.CommonConstants
import org.piramalswasthya.stoptb.model.TbScreeningSymptoms


class TBScreeningDataset(
    context: Context,
    currentLanguage: Languages
) : Dataset(context, currentLanguage) {

    private var benAgeYears: Int = 0

    private val yesValue get() = resources.getStringArray(R.array.yes_no)[0]
    private val noValue  get() = resources.getStringArray(R.array.yes_no)[1]

    // ── Form fields ──────────────────────────────────────────────────────────

    private val dateOfVisit = FormElement(
        id = 1,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.tracking_date),
        required = true,
        max = System.currentTimeMillis(),
        hasDependants = true,
        isEnabled = false
    )

    private val isCoughing = FormElement(
        id = 2,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_coughing),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val bloodInSputum = FormElement(
        id = 3,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_blsputum),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val isFever = FormElement(
        id = 4,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_feverwks),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val riseOfFever = FormElement(
        id = 5,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_rise_of_fever),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val lossOfAppetite = FormElement(
        id = 6,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_loss_of_appetite),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val lossOfWeight = FormElement(
        id = 7,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_lsweight),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val nightSweats = FormElement(
        id = 8,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_ntswets),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val chestPain = FormElement(
        id = 21,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.chest_pain),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val shortnessOfBreath = FormElement(
        id = 22,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.shortness_of_breath),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val fatigue = FormElement(
        id = 23,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.fatique),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    /** Shown only for beneficiaries below 15 years of age — see [buildFormList] */
    private val failureToGainWeightInChildren = FormElement(
        id = 24,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.failure_to_gain_weight_children),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    /** Shown only for beneficiaries below 15 years of age — see [buildFormList] */
    private val decreasedActivityOrPlayfulnessInChildren = FormElement(
        id = 25,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.decreased_activity_or_playfulness_children),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val others = FormElement(
        id = 26,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.others),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    /**
     * STOP-925: shown as "Other EPTB Symptoms", only when "Other" is chosen in [eptbSymptoms];
     * mandatory then. Still saved and sent as otherSymptomsDetails, so the server is unchanged.
     */
    private val otherSymptomsDetails = FormElement(
        id = 27,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.other_eptb_symptoms),
        required = false,
        isEnabled = false,
        etMaxLength = 200,
        showCharacterCounter = true,
        isAlphanumeric = true
    )

    /** STOP-925: shown only when Others = Yes; mandatory then (at least one option). */
    private val eptbSymptoms = FormElement(
        id = 28,
        inputType = InputType.CHECKBOXES,
        title = resources.getString(R.string.eptb_symptoms),
        entries = resources.getStringArray(R.array.eptb_symptoms_array)
            .takeIf { it.size == EptbSymptoms.VALUES.size }
            ?: EptbSymptoms.VALUES.toTypedArray(),
        required = true,
        hasDependants = true,
        showAsMultiSelectDialog = true
    )

    /**
     * A screening saved before STOP-925 can hold "Other symptoms" text without "Other" chosen in
     * EPTB Symptoms. Such a record opens read-only; keep showing its text instead of hiding it.
     */
    private var showSavedOtherDetailsWithoutOther = false

    /**
     * Screening saved before STOP-925: Others = Yes but no EPTB symptoms (mandatory for new ones).
     * It opens read-only, so the empty EPTB Symptoms box is not shown.
     */
    private var isPreEptbScreening = false

    private val otherDetailsHeading = FormElement(
        id = 20,
        inputType = InputType.HEADLINE,
        title = resources.getString(R.string.other_details),
        required = false
    )

    private val historyOfTB = FormElement(
        id = 9,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_histb),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        hasDependants = true
    )

    private val currentlyTakingDrugs = FormElement(
        id = 10,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_taking_tb_drug),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        doubleStar = true,
        hasDependants = true
    )

    private val familyHistoryTB = FormElement(
        id = 11,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.cbac_fh_tb),
        entries = resources.getStringArray(R.array.yes_no),
        required = true,
        doubleStar = true,
        hasDependants = true
    )

    /**
     * STOP-904: shown only when History of TB = Yes, and mandatory then, together with
     * [tbTreatmentCompletionUnit]. Whole number 1–99; up to 3 digits can be typed so a value
     * over 99 shows the range error live instead of being refused.
     */
    private val tbTreatmentCompletionDuration = FormElement(
        id = TREATMENT_COMPLETION_DURATION_ID,
        inputType = InputType.NUMBER_PICKER,
        title = resources.getString(R.string.tb_treatment_completion_period),
        required = true,
        etMaxLength = 3,
        min = TbHistory.MIN_DURATION.toLong(),
        max = TbHistory.MAX_DURATION.toLong(),
        numberPickerQuestionStyle = true
    )

    private val tbTreatmentCompletionUnit = FormElement(
        id = 30,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_treatment_completion_unit),
        entries = resources.getStringArray(R.array.tb_treatment_completion_unit_array)
            .takeIf { it.size == TbHistory.UNITS.size }
            ?: TbHistory.UNITS.toTypedArray(),
        required = true
    )

    /**
     * A screening saved before STOP-904 has no treatment completion duration. It opens read-only,
     * so the empty duration fields are not shown.
     */
    private var hideSavedTreatmentCompletion = false

    /**
     * The Asymptomatic / Symptomatic value that is saved. The banner shows TB Care instead when
     * [TbHistory.isTbCare]; that never changes this value. See [refreshStatusBanner].
     */
    private var asymptomaticValue: String? = null

    /**
     * Auto-computed from the symptom answers. Shown as a status banner, not a Yes/No choice.
     * Stored value stays on the Yes/No scale: Yes = Asymptomatic, No = Symptomatic.
     */
    private val isAsymptomatic = FormElement(
        id = 16,
        inputType = InputType.STATUS_INDICATOR,
        title = resources.getString(R.string.tb_symptom_status),
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        isEnabled = false
    )

    private data class CodedOption(val id: Int, val code: String, val label: String)

    private val riskFactorCodes = CommonConstants.RISK_FACTOR_CODES

    private fun masterRiskFactorOptions(): List<CodedOption> {
        val labels = resources.getStringArray(R.array.key_population_risk_factor_options)
        val options = labels.mapIndexed { index, label ->
            CodedOption(index + 1, riskFactorCodes.getOrElse(index) { label.uppercase().replace(" ", "_") }, label)
        }
        return OptionOrdering.sortAlphabetically(
            items = options,
            label = { option -> option.label },
            pinnedLastRank = { option -> OptionOrdering.RISK_FACTOR_LAST_CODES.indexOf(option.code) },
        )
    }

    private var isMaleBen: Boolean = false
    private var isPregnantBen: Boolean = false
    private var benCache: BenRegCache? = null
    private var vitalRiskFactors: List<String>? = null
    private var riskFactorOptions: List<CodedOption> = emptyList()
    private var residentialAreaLabel: String? = null
    private var residentialAreaId: Int? = null
    private var editingExistingScreening: Boolean = false
    private var formReady: Boolean = false
    private var isContactOfKnownTbPatient: Boolean = false
    private val autoSelectSession = KeyPopulationRiskFactorAutoSelect.Session()
    private var lastCommittedRiskFactorIndexes: Set<Int> = emptySet()

    private val hivStatusOptions: List<CodedOption>
        get() = listOf(
            CodedOption(1, "POSITIVE", resources.getString(R.string.positive)),
            CodedOption(2, "REACTIVE", resources.getString(R.string.reactive)),
            CodedOption(3, "NEGATIVE", resources.getString(R.string.negative)),
            CodedOption(4, "UNKNOWN", resources.getString(R.string.unknown))
        )

    private val riskFactorsHeading = FormElement(
        id = 17,
        inputType = InputType.HEADLINE,
        title = resources.getString(R.string.risk_factors),
        required = false
    )

    private val keyPopulationRiskFactors = FormElement(
        id = 18,
        inputType = InputType.CHECKBOXES,
        title = resources.getString(R.string.key_population_risk_factors),
        entries = emptyArray(),
        required = true,
        showAsMultiSelectDialog = true,
        enableSearchInMultiSelect = true
    )

    private val hivStatus = FormElement(
        id = 19,
        inputType = InputType.DROPDOWN,
        title = resources.getString(R.string.hiv_status),
        entries = emptyArray(),
        required = true
    )

    // ── Asymptomatic logic ───────────────────────────────────────────────────

    /** Children (< 15 years) get 2 extra mandatory symptom questions; see [buildFormList] */
    private val isChildBeneficiary: Boolean
        get() = benAgeYears < 15
    private fun requiredSymptomFields(): List<FormElement> {
        val fields = mutableListOf(
            isCoughing, bloodInSputum, isFever, riseOfFever,
            lossOfAppetite, lossOfWeight, nightSweats,
            chestPain, shortnessOfBreath, fatigue,
            historyOfTB, currentlyTakingDrugs, familyHistoryTB
        )
        if (isChildBeneficiary) {
            fields += failureToGainWeightInChildren
            fields += decreasedActivityOrPlayfulnessInChildren
        }
        return fields
    }

    /** IDs of the symptom questions that drive asymptomatic auto-select (mandatory ones, plus "Others") */
    private val symptomQuestionIds: Set<Int>
        get() = requiredSymptomFields().map { it.id }.toSet() + others.id

    /**
     *  - Any symptom (or "Others") = "Yes"       →  Symptomatic
     *  - Every symptom question = "No"           →  Asymptomatic
     *  - Symptom questions still unanswered      →  blank, unless a Yes is already recorded
     */
    private fun computeAsymptomatic(): String? {
        val fields = requiredSymptomFields()
        return when {
            fields.any { isYes(it) } || isYes(others)  -> noValue   // any Yes  → Not asymptomatic
            (fields + others).all { it.value == noValue } -> yesValue  // all No   → Asymptomatic
            else                                        -> null      // still answering → blank
        }
    }


    object TbScreeningUtils {

        /**
         * true  = Presumptive (any symptom answer is Yes)
         * false = Non-presumptive (the ten core answers are No and no later question is Yes)
         * null  = cannot decide (no record / unanswered)
         *
         * Must agree with the screening form, which also counts the later questions as symptoms
         * ([requiredSymptomFields] + [others]). Those are null on older rows, so they only add a Yes.
         */
        fun isPresumptive(saved: TBScreeningCache?): Boolean? {
            if (saved == null) return null

            return decide(
                coreAnswers = listOf(
                    saved.coughMoreThan2Weeks,
                    saved.bloodInSputum,
                    saved.feverMoreThan2Weeks,
                    saved.riseOfFever,
                    saved.lossOfAppetite,
                    saved.lossOfWeight,
                    saved.nightSweats,
                    saved.historyOfTb,
                    saved.takingAntiTBDrugs,
                    saved.familySufferingFromTB
                ),
                laterAnswers = listOf(
                    saved.chestPain,
                    saved.shortnessOfBreath,
                    saved.fatigue,
                    saved.otherSymptoms,
                    saved.failureToGainWeightInChildren,
                    saved.decreasedActivityOrPlayfulnessInChildren
                ),
                asymptomatic = saved.asymptomatic
            )
        }

        /**
         * Same rule, applied to the narrow [TbScreeningSymptoms] projection the beneficiary
         * lists observe instead of the full row.
         */
        fun isPresumptive(saved: TbScreeningSymptoms?): Boolean? {
            if (saved == null) return null

            return decide(
                coreAnswers = listOf(
                    saved.coughMoreThan2Weeks,
                    saved.bloodInSputum,
                    saved.feverMoreThan2Weeks,
                    saved.riseOfFever,
                    saved.lossOfAppetite,
                    saved.lossOfWeight,
                    saved.nightSweats,
                    saved.historyOfTb,
                    saved.takingAntiTBDrugs,
                    saved.familySufferingFromTB
                ),
                laterAnswers = listOf(
                    saved.chestPain,
                    saved.shortnessOfBreath,
                    saved.fatigue,
                    saved.otherSymptoms,
                    saved.failureToGainWeightInChildren,
                    saved.decreasedActivityOrPlayfulnessInChildren
                ),
                asymptomatic = saved.asymptomatic
            )
        }

        private fun decide(coreAnswers: List<Boolean?>, laterAnswers: List<Boolean?>, asymptomatic: String?): Boolean? = when {
            (coreAnswers + laterAnswers).any { answer -> answer == true } -> true
            coreAnswers.all { answer -> answer == false } -> false
            // Fallback to the stored value (asymptomatic YES = not presumptive)
            else -> when (asymptomatic) {
                "NO" -> true
                "YES" -> false
                else -> null
            }
        }
    }

    // ── Page setup ───────────────────────────────────────────────────────────

    suspend fun setUpPage(
        ben: BenRegCache?,
        saved: TBScreeningCache?,
        residentialArea: String? = null,
        residentialAreaId: Int? = null
    ) {
        formReady = false
        editingExistingScreening = saved != null
        residentialAreaLabel = residentialArea
        this.residentialAreaId = residentialAreaId
        autoSelectSession.elderlySuppressedByUser = false
        autoSelectSession.urbanSlumSuppressedByUser = false
        autoSelectSession.elderlyAppliedByAuto = false
        autoSelectSession.urbanSlumAppliedByAuto = false
        autoSelectSession.lastElderly = null
        autoSelectSession.lastUrbanSlum = null
        benCache = ben
        ben?.let {
            dateOfVisit.min = it.regDate
            benAgeYears = if (it.dob > 0L) BenBasicCache.getAgeFromDob(it.dob) else it.age
            isMaleBen = it.gender == Gender.MALE
            // Registration only: pre-selects PREGNANCY on a new screening.
            isPregnantBen = TbReferralRules.isPregnant(it, vitalRiskFactors = null, screeningRiskFactors = null)
        }

        riskFactorOptions = masterRiskFactorOptions().let { all ->
            if (isMaleBen) all.filter { it.code != "PREGNANCY" && it.code != "LACTATING_MOTHER" } else all
        }
        keyPopulationRiskFactors.entries = riskFactorOptions.map { it.label }.toTypedArray()
        val notApplicableIndex = riskFactorOptions.indexOfFirst { it.code == "NOT_APPLICABLE" }
        keyPopulationRiskFactors.exclusiveOptionIndices =
            if (notApplicableIndex >= 0) setOf(notApplicableIndex) else null
        hivStatus.entries = hivStatusOptions.map { it.label }.toTypedArray()

        if (saved == null) {
            otherSymptomsDetails.value = null
            eptbSymptoms.value = null
            showSavedOtherDetailsWithoutOther = false
            isPreEptbScreening = false
            tbTreatmentCompletionDuration.value = null
            tbTreatmentCompletionUnit.value = null
            hideSavedTreatmentCompletion = false
            asymptomaticValue = null
            dateOfVisit.value = getDateFromLong(System.currentTimeMillis())
            val selectedIndexes = mutableSetOf<Int>()
            val pregnancyIndex = riskFactorOptions.indexOfFirst { it.code == "PREGNANCY" }
            if (isPregnantBen && pregnancyIndex >= 0) {
                selectedIndexes.add(pregnancyIndex)
            }
            applyAutoSelectedRiskFactors(ben, selectedIndexes)
            applyContactOfKnownTb(selectedIndexes)
            keyPopulationRiskFactors.value = selectedIndexes.toRiskFactorValue()
            lastCommittedRiskFactorIndexes = selectedIndexes
            hivStatus.value = null
        } else {
            dateOfVisit.value        = getDateFromLong(saved.visitDate)
            isCoughing.value         = boolToYesNo(saved.coughMoreThan2Weeks)
            bloodInSputum.value      = boolToYesNo(saved.bloodInSputum)
            isFever.value            = boolToYesNo(saved.feverMoreThan2Weeks)
            riseOfFever.value        = boolToYesNo(saved.riseOfFever)
            lossOfAppetite.value     = boolToYesNo(saved.lossOfAppetite)
            lossOfWeight.value       = boolToYesNo(saved.lossOfWeight)
            nightSweats.value        = boolToYesNo(saved.nightSweats)
            chestPain.value          = boolToYesNo(saved.chestPain)
            shortnessOfBreath.value  = boolToYesNo(saved.shortnessOfBreath)
            fatigue.value            = boolToYesNo(saved.fatigue)
            failureToGainWeightInChildren.value = boolToYesNo(saved.failureToGainWeightInChildren)
            decreasedActivityOrPlayfulnessInChildren.value = boolToYesNo(saved.decreasedActivityOrPlayfulnessInChildren)
            others.value              = boolToYesNo(saved.otherSymptoms)
            otherSymptomsDetails.value = saved.otherSymptomsDetails
            eptbSymptoms.value       = EptbSymptoms.toSelection(saved.eptbSymptoms)
            showSavedOtherDetailsWithoutOther = !saved.otherSymptomsDetails.isNullOrBlank() &&
                    !EptbSymptoms.hasOther(eptbSymptoms.value)
            isPreEptbScreening = EptbSymptoms.isPreEptbScreening(saved.otherSymptoms, saved.eptbSymptoms)
            historyOfTB.value        = boolToYesNo(saved.historyOfTb)
            currentlyTakingDrugs.value = boolToYesNo(saved.takingAntiTBDrugs)
            familyHistoryTB.value    = boolToYesNo(saved.familySufferingFromTB)
            tbTreatmentCompletionDuration.value = saved.tbTreatmentCompletionDuration?.toString()
            tbTreatmentCompletionUnit.value = tbTreatmentCompletionUnit.entries
                ?.getOrNull(TbHistory.unitIndex(saved.tbTreatmentCompletionDurationUnit))
            hideSavedTreatmentCompletion = saved.tbTreatmentCompletionDuration == null
            asymptomaticValue        = computeAsymptomatic() ?: normalizeAsymptomatic(saved.asymptomatic)

            val savedIds = saved.keyPopulationRiskFactorIds.orEmpty()
            val savedCodes = saved.keyPopulationRiskFactors.orEmpty()
            val selectedIndexes = riskFactorOptions.mapIndexedNotNull { index, option ->
                val matches = savedIds.contains(option.id) ||
                        savedCodes.any { it.equals(option.code, true) || it.equals(option.label, true) }
                if (matches) index else null
            }.toMutableSet()
            applyContactOfKnownTb(selectedIndexes)
            keyPopulationRiskFactors.value = selectedIndexes.toRiskFactorValue()
            lastCommittedRiskFactorIndexes = selectedIndexes

            hivStatus.value = hivStatusOptions.firstOrNull {
                it.id == saved.hivStatusId ||
                        saved.hivStatus.equals(it.code, true) ||
                        saved.hivStatus.equals(it.label, true)
            }?.label
        }

        updateOtherSymptomsDetailsState()
        refreshStatusBanner()
        setUpPage(buildFormList())
        formReady = true
    }

    fun setContactOfKnownTbPatient(isContact: Boolean) {
        isContactOfKnownTbPatient = isContact
    }

    /**
     * Re-reads age, residential area, and household TB contact.
     * Elderly and Urban Slum stay as saved on an existing screening.
     * Contact of Known TB Patients is applied to new and existing screenings.
     * Returns true when the Key Population selection changed.
     */
    fun refreshAutoSelectedRiskFactors(
        ben: BenRegCache?,
        residentialArea: String?,
        residentialAreaId: Int?
    ): Boolean {
        if (!formReady || ben == null) return false
        val selectedIndexes = currentRiskFactorIndexes().toMutableSet()
        var changed = false
        if (!editingExistingScreening) {
            residentialAreaLabel = residentialArea
            this.residentialAreaId = residentialAreaId
            changed = applyAutoSelectedRiskFactors(ben, selectedIndexes)
        }
        if (applyContactOfKnownTb(selectedIndexes)) changed = true
        if (changed) {
            keyPopulationRiskFactors.value = selectedIndexes.toRiskFactorValue()
        }
        lastCommittedRiskFactorIndexes = selectedIndexes
        return changed
    }
    // ── Value change handling ────────────────────────────────────────────────

    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        when (formId) {
            isCoughing.id           -> isCoughing.value           = yesNoFromIndex(index)
            bloodInSputum.id        -> bloodInSputum.value        = yesNoFromIndex(index)
            isFever.id              -> isFever.value              = yesNoFromIndex(index)
            riseOfFever.id          -> riseOfFever.value          = yesNoFromIndex(index)
            lossOfAppetite.id       -> lossOfAppetite.value       = yesNoFromIndex(index)
            lossOfWeight.id         -> lossOfWeight.value         = yesNoFromIndex(index)
            nightSweats.id          -> nightSweats.value          = yesNoFromIndex(index)
            chestPain.id            -> chestPain.value            = yesNoFromIndex(index)
            shortnessOfBreath.id    -> shortnessOfBreath.value    = yesNoFromIndex(index)
            fatigue.id              -> fatigue.value              = yesNoFromIndex(index)
            failureToGainWeightInChildren.id -> failureToGainWeightInChildren.value = yesNoFromIndex(index)
            decreasedActivityOrPlayfulnessInChildren.id -> decreasedActivityOrPlayfulnessInChildren.value = yesNoFromIndex(index)
            others.id -> {
                others.value = yesNoFromIndex(index)
                updateOtherSymptomsDetailsState()
                triggerDependants(others, index, 0, listOf(eptbSymptoms), listOf(otherSymptomsDetails))
            }
            eptbSymptoms.id -> {
                // Shows or hides "Other EPTB Symptoms" as "Other" is chosen or dropped.
                updateOtherSymptomsDetailsState()
                return triggerDependants(
                    eptbSymptoms, if (otherSymptomsDetails.isEnabled) 0 else 1, 0, listOf(otherSymptomsDetails)
                )
            }
            historyOfTB.id          -> {
                historyOfTB.value = yesNoFromIndex(index)
                // Shows the treatment completion questions on Yes; hides and clears them on No.
                triggerDependants(
                    historyOfTB, index, 0, listOf(tbTreatmentCompletionDuration, tbTreatmentCompletionUnit)
                )
            }
            currentlyTakingDrugs.id -> currentlyTakingDrugs.value = yesNoFromIndex(index)
            familyHistoryTB.id      -> familyHistoryTB.value      = yesNoFromIndex(index)
            keyPopulationRiskFactors.id -> {
                enforceNotApplicableExclusivity()
                val selectedIndexes = currentRiskFactorIndexes().toMutableSet()
                if (applyContactOfKnownTb(selectedIndexes)) {
                    keyPopulationRiskFactors.value = selectedIndexes.toRiskFactorValue()
                }
                recordRiskFactorUserEdit()
            }
        }
        // If a symptom question was answered, recompute asymptomatic and signal a
        // list refresh so the fragment can force-rebind the auto-computed field.
        return if (formId in symptomQuestionIds) {
            asymptomaticValue = computeAsymptomatic()
            Log.d("ASYM_TEST", "Computed = $asymptomaticValue")
            refreshStatusBanner()
            listFlow.value.indexOf(isAsymptomatic).takeIf { it >= 0 } ?: -1
        } else -1
    }

    /** STOP-904: TB Care (orange) when any of the three History of TB answers is Yes. */
    private fun refreshStatusBanner() {
        isAsymptomatic.value = if (TbHistory.isTbCare(
                yesNoOrNull(historyOfTB), yesNoOrNull(currentlyTakingDrugs), yesNoOrNull(familyHistoryTB)
            )
        ) TbHistory.TB_CARE_STATUS else asymptomaticValue
    }

    private fun updateOtherSymptomsDetailsState() {
        if (!isYes(others)) {
            eptbSymptoms.value = null
            eptbSymptoms.errorText = null
        }
        val enabled = isOtherEptbDetailsShown()
        otherSymptomsDetails.isEnabled = enabled
        otherSymptomsDetails.required = enabled
        if (!enabled) {
            otherSymptomsDetails.value = null
            otherSymptomsDetails.errorText = null
        }
    }

    /** "Other EPTB Symptoms" is shown when Others = Yes and "Other" is chosen in EPTB Symptoms. */
    private fun isOtherEptbDetailsShown(): Boolean =
        isYes(others) && (EptbSymptoms.hasOther(eptbSymptoms.value) || showSavedOtherDetailsWithoutOther)

    private fun applyAutoSelectedRiskFactors(
        ben: BenRegCache?,
        selectedIndexes: MutableSet<Int>
    ): Boolean {
        val ageYears = ben?.let {
            KeyPopulationRiskFactorAutoSelect.ageInYears(it.dob, it.age, it.ageUnit, it.ageUnitId)
        } ?: 0
        val urbanSlumAreaId = urbanSlumResidentialAreaId()
        val acceptedLabels = urbanSlumLabels()
        return KeyPopulationRiskFactorAutoSelect.apply(
            selected = selectedIndexes,
            elderlyIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.ELDERLY_CODE
            },
            urbanSlumIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.URBAN_SLUM_CODE
            },
            notApplicableIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.NOT_APPLICABLE_CODE
            },
            isElderly = KeyPopulationRiskFactorAutoSelect.isElderly(ageYears),
            isUrbanSlum = KeyPopulationRiskFactorAutoSelect.isUrbanSlumResidentialArea(
                residentialAreaLabel,
                residentialAreaId,
                urbanSlumAreaId,
                acceptedLabels
            ),
            session = autoSelectSession
        )
    }

    private fun applyContactOfKnownTb(selectedIndexes: MutableSet<Int>): Boolean {
        if (!isContactOfKnownTbPatient) return false
        return KeyPopulationRiskFactorAutoSelect.selectContactOfKnownTb(
            selected = selectedIndexes,
            contactIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.CONTACT_OF_KNOWN_TB_CODE
            },
            notApplicableIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.NOT_APPLICABLE_CODE
            }
        )
    }

    private fun recordRiskFactorUserEdit() {
        val current = currentRiskFactorIndexes()
        KeyPopulationRiskFactorAutoSelect.recordUserEdit(
            previous = lastCommittedRiskFactorIndexes,
            current = current,
            elderlyIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.ELDERLY_CODE
            },
            urbanSlumIndex = riskFactorOptions.indexOfFirst {
                it.code == KeyPopulationRiskFactorAutoSelect.URBAN_SLUM_CODE
            },
            isElderly = autoSelectSession.lastElderly == true,
            isUrbanSlum = autoSelectSession.lastUrbanSlum == true,
            session = autoSelectSession
        )
        lastCommittedRiskFactorIndexes = current
    }

    private fun currentRiskFactorIndexes(): Set<Int> =
        keyPopulationRiskFactors.value
            ?.split("|")
            ?.mapNotNull { it.toIntOrNull() }
            ?.toSet()
            .orEmpty()

    private fun Set<Int>.toRiskFactorValue(): String? =
        if (isEmpty()) null else sorted().joinToString("|")

    private fun urbanSlumResidentialAreaId(): Int {
        val english = englishResources.getStringArray(R.array.nbr_residential_area_array)
        val index = english.indexOfFirst {
            it.equals(KeyPopulationRiskFactorAutoSelect.URBAN_SLUM_AREA_LABEL, ignoreCase = true)
        }
        return if (index >= 0) index + 1 else -1
    }

    private fun urbanSlumLabels(): Set<String> {
        val english = englishResources.getStringArray(R.array.nbr_residential_area_array)
        val localized = resources.getStringArray(R.array.nbr_residential_area_array)
        val index = english.indexOfFirst {
            it.equals(KeyPopulationRiskFactorAutoSelect.URBAN_SLUM_AREA_LABEL, ignoreCase = true)
        }
        if (index < 0) return setOf(KeyPopulationRiskFactorAutoSelect.URBAN_SLUM_AREA_LABEL)
        return setOfNotNull(english.getOrNull(index), localized.getOrNull(index))
    }

    private fun enforceNotApplicableExclusivity() {
        val naIndex = riskFactorOptions.indexOfFirst { it.code == "NOT_APPLICABLE" }
        if (naIndex < 0) return
        val selected = keyPopulationRiskFactors.value
            ?.split("|")?.mapNotNull { it.toIntOrNull() }?.toMutableSet() ?: return
        if (selected.size > 1 && selected.contains(naIndex)) {
            selected.remove(naIndex)
            keyPopulationRiskFactors.value =
                if (selected.isEmpty()) null else selected.sorted().joinToString("|")
        }
    }

    // ── Saving ───────────────────────────────────────────────────────────────

    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        (cacheModel as TBScreeningCache).let { form ->
            // dateOfVisit only holds "dd-MM-yyyy"; parsing it back yields local midnight, which
            // dropped the time-of-day. Keep the cache's full timestamp when the day is unchanged.
            form.visitDate = when (dateOfVisit.value) {
                getDateFromLong(form.visitDate) -> form.visitDate
                getDateFromLong(System.currentTimeMillis()) -> System.currentTimeMillis()
                else -> getLongFromDate(dateOfVisit.value)
            }
            form.coughMoreThan2Weeks   = isYes(isCoughing)
            form.bloodInSputum         = isYes(bloodInSputum)
            form.feverMoreThan2Weeks   = isYes(isFever)
            form.riseOfFever           = isYes(riseOfFever)
            form.lossOfAppetite        = isYes(lossOfAppetite)
            form.lossOfWeight          = isYes(lossOfWeight)
            form.nightSweats           = isYes(nightSweats)
            form.chestPain             = isYes(chestPain)
            form.shortnessOfBreath     = isYes(shortnessOfBreath)
            form.fatigue               = isYes(fatigue)
            form.failureToGainWeightInChildren = if (isChildBeneficiary) isYes(failureToGainWeightInChildren) else null
            form.decreasedActivityOrPlayfulnessInChildren = if (isChildBeneficiary) isYes(decreasedActivityOrPlayfulnessInChildren) else null
            form.otherSymptoms         = others.value?.takeIf { it.isNotBlank() }?.let { isYes(others) }
            form.otherSymptomsDetails = if (isOtherEptbDetailsShown()) otherSymptomsDetails.value?.trim() else null
            form.eptbSymptoms = if (isYes(others)) EptbSymptoms.fromSelection(eptbSymptoms.value) else null
            form.historyOfTb           = isYes(historyOfTB)
            form.takingAntiTBDrugs     = isYes(currentlyTakingDrugs)
            form.familySufferingFromTB = isYes(familyHistoryTB)
            form.tbTreatmentCompletionDuration =
                TbHistory.durationToSave(form.historyOfTb, tbTreatmentCompletionDuration.value)
            form.tbTreatmentCompletionDurationUnit = TbHistory.unitToSave(
                form.historyOfTb,
                tbTreatmentCompletionUnit.entries?.indexOf(tbTreatmentCompletionUnit.value) ?: -1
            )
            // The banner may show TB Care; the saved value stays Asymptomatic / Symptomatic.
            form.asymptomatic = when (asymptomaticValue) {
                yesValue -> "YES"
                noValue -> "NO"
                else -> null
            }
            form.familyContactScreeningRequired = requiresFamilyContactScreening()
            val selectedRiskFactors = keyPopulationRiskFactors.value
                ?.split("|")?.mapNotNull { it.toIntOrNull() }
                ?.mapNotNull { riskFactorOptions.getOrNull(it) }
                .orEmpty()
            val selectedIds = selectedRiskFactors.map { it.id }
            val selectedCodes = selectedRiskFactors.map { it.code }
            val withContact = if (isContactOfKnownTbPatient) {
                KeyPopulationRiskFactorAutoSelect.addContactOfKnownTb(selectedIds, selectedCodes)
            } else {
                null
            }
            form.keyPopulationRiskFactorIds = (withContact?.ids ?: selectedIds).takeIf { it.isNotEmpty() }
            form.keyPopulationRiskFactors = (withContact?.codes ?: selectedCodes).takeIf { it.isNotEmpty() }

            val selectedHiv = hivStatusOptions.firstOrNull { it.label == hivStatus.value }
            form.hivStatusId = selectedHiv?.id
            form.hivStatus = selectedHiv?.code
            // Fields no longer collected in TB Screening — clear them
            form.age                             = null
            form.diabetic                        = null
            form.tobaccoUser                     = null
            form.contactWithTBPatient            = null
            form.bmi                             = null
            form.historyOfTBInLastFiveYrs        = null
            form.sympotomatic                    = null
            form.recommandateTest                = null
            form.referredForDigitalChestXray     = null
            form.referredForSputumCollection     = null
            form.sputumSampleSubmittedAt         = null
            form.recommendedForTruenatTest       = null
            form.recommendedForLiquidCultureTest = null
            form.reasonForDenialForGettingTested = null
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    fun requiresFamilyContactScreening(): Boolean = isYes(familyHistoryTB)

    private fun hasSingleStarYes(): Boolean = buildList {
        addAll(listOf(
            isCoughing,
            bloodInSputum,
            isFever,
            riseOfFever,
            lossOfAppetite,
            lossOfWeight,
            nightSweats,
            historyOfTB,
            chestPain,
            shortnessOfBreath,
            fatigue,
            others
        ))
        if (isChildBeneficiary) {
            add(failureToGainWeightInChildren)
            add(decreasedActivityOrPlayfulnessInChildren)
        }
    }.any(::isYes)

    private fun hasDoubleStarYes(): Boolean = listOf(
        currentlyTakingDrugs,
        familyHistoryTB
    ).any(::isYes)

    /** The beneficiary's latest vitals key population codes; one of the pregnancy sources. */
    fun setVitalRiskFactors(codes: List<String>?) {
        vitalRiskFactors = codes
    }

    private fun selectedRiskFactorCodes(): List<String> =
        keyPopulationRiskFactors.value
            ?.split("|")?.mapNotNull { it.toIntOrNull() }
            ?.mapNotNull { riskFactorOptions.getOrNull(it)?.code }
            .orEmpty()

    /** Same rule as the referral the save makes (TbReferralRules). */
    private fun isPregnant(): Boolean =
        TbReferralRules.isPregnant(benCache, vitalRiskFactors, selectedRiskFactorCodes())

    fun getPresumptiveTbAlert(): String? {
        val referText = resources.getString(
            if (isPregnant()) R.string.tb_presumptive_alert_refer_pregnant
            else R.string.tb_presumptive_alert_refer
        )
        val liquidCultureText =
            if (requiresLiquidCultureReferral())
                "\n" + resources.getString(R.string.tb_presumptive_alert_liquid_culture)
            else ""
        return when {
            hasDoubleStarYes() ->
                resources.getString(R.string.tb_presumptive_alert_title) +
                    "\n" + referText +
                    liquidCultureText +
                    "\n" + resources.getString(R.string.tb_presumptive_alert_family)
            hasSingleStarYes() ->
                resources.getString(R.string.tb_presumptive_alert_title) +
                    "\n" + referText +
                    liquidCultureText
            else -> null
        }
    }

    /**
     * Mirrors the TB_SCREENING branch of the Liquid Culture card queries in BenDao
     * (historyOfTb / takingAntiTBDrugs / familySufferingFromTB = 1), so the popup
     * mentions Liquid Culture exactly when the beneficiary will appear on that card.
     */
    private fun requiresLiquidCultureReferral(): Boolean = listOf(
        historyOfTB,
        currentlyTakingDrugs,
        familyHistoryTB
    ).any(::isYes)

    fun getFamilyContactAlert(): String? =
        if (requiresFamilyContactScreening())
            resources.getString(R.string.tb_family_contact_screening_alert)
        else null

    fun getIndexOfDate(): Int        = listFlow.value.indexOf(dateOfVisit)
    fun getIndexOfAsymptomatic(): Int = listFlow.value.indexOf(isAsymptomatic)
    fun getIndexOfKeyPopulationRiskFactors(): Int = listFlow.value.indexOf(keyPopulationRiskFactors)

    private fun buildFormList(): List<FormElement> = buildList {
        addAll(listOf(
            isCoughing,
            bloodInSputum,
            isFever,
            riseOfFever,
            lossOfAppetite,
            lossOfWeight,
            nightSweats,
            chestPain,
            shortnessOfBreath,
            fatigue
        ))
        if (isChildBeneficiary) {
            add(failureToGainWeightInChildren)
            add(decreasedActivityOrPlayfulnessInChildren)
        }
        add(others)
        if (isYes(others)) {
            if (!isPreEptbScreening) add(eptbSymptoms)
            if (isOtherEptbDetailsShown()) add(otherSymptomsDetails)
        }
        addAll(listOf(
            otherDetailsHeading,
            historyOfTB
        ))
        if (isYes(historyOfTB) && !hideSavedTreatmentCompletion) {
            add(tbTreatmentCompletionDuration)
            add(tbTreatmentCompletionUnit)
        }
        addAll(listOf(
            currentlyTakingDrugs,
            familyHistoryTB,
            riskFactorsHeading,
            keyPopulationRiskFactors,
            hivStatus
        ))
        add(isAsymptomatic)
    }

    private fun yesNoFromIndex(index: Int): String? = if (index == 0) yesValue else noValue

    private fun boolToYesNo(value: Boolean?): String = when (value) {
        true -> yesValue
        false -> noValue
        null  -> ""
    }

    private fun isYes(formElement: FormElement): Boolean = formElement.value == yesValue

    private fun yesNoOrNull(formElement: FormElement): Boolean? = when (formElement.value) {
        yesValue -> true
        noValue -> false
        else -> null
    }

    /** Saved records store YES/NO; the form compares against the localized Yes/No labels. */
    private fun normalizeAsymptomatic(stored: String?): String? = when (stored?.trim()?.uppercase()) {
        "YES", yesValue.uppercase() -> yesValue
        "NO", noValue.uppercase() -> noValue
        else -> null
    }

    companion object {
        /** Typed into: the form must not redraw the whole list while it changes, or focus is lost. */
        const val TREATMENT_COMPLETION_DURATION_ID = 29
    }
}
