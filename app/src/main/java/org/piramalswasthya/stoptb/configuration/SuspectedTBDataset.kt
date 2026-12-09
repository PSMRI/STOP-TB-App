package org.piramalswasthya.stoptb.configuration

import android.content.Context
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.configuration.tb.OrderStatusView
import org.piramalswasthya.stoptb.configuration.tb.TbReferralRules
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.AgeUnit
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.InputType
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.model.VitalCache
import org.piramalswasthya.stoptb.utils.Log

class SuspectedTBDataset(
    context: Context,
    currentLanguage: Languages
) : Dataset(context, currentLanguage) {

    private val yesValue get() = resources.getStringArray(R.array.yes_no)[0]
    private val noValue get() = resources.getStringArray(R.array.yes_no)[1]
    private val positiveNegativeEntries get() = resources.getStringArray(R.array.tb_test_result)
    private var benCache: BenRegCache? = null
    private var screeningCache: TBScreeningCache? = null
    private var vitalCache: VitalCache? = null
    private var diagnosticsCache: TBDiagnosticsCache? = null
    private var savedCache: TBSuspectedCache? = null
    private var isQuickPrefillLockActive: Boolean = false

    private val dateOfVisit = FormElement(
        id = 1,
        inputType = InputType.DATE_PICKER,
        title = resources.getString(R.string.tracking_date),
        required = true,
        max = System.currentTimeMillis(),
        isEnabled = false
    )

    private val sputumSampleSubmittedAtScreeningCamp = FormElement(
        id = 20,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.sputum_sample_submitted_at_screening_camp),
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        isEnabled = false
    )

    private val sputumCollected = FormElement(
        id = 2,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.is_sputum_sample_collected),
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        hasDependants = true
    )

    // This form is always view-only, so show the single stored value as plain text
    // instead of a 6-option disabled radio group (entries kept only for the
    // getLocalValueInArray lookup used to localize the raw stored value).
    private val sputumSubmittedAt = FormElement(
        id = 3,
        inputType = InputType.TEXT_VIEW,
        title = resources.getString(R.string.sputum_sample_submitted_at),
        arrayId = R.array.tb_diagnostics_sputum_submitted_at,
        entries = resources.getStringArray(R.array.tb_diagnostics_sputum_submitted_at),
        required = false,
        hasDependants = true
    )

//    private val sputumTestResult = FormElement(
//        id = 4,
//        inputType = InputType.RADIO,
//        title = resources.getString(R.string.sputum_test_result),
//        arrayId = R.array.tb_test_result,
//        entries = resources.getStringArray(R.array.tb_test_result),
//        required = false,
//        hasDependants = true
//    )

    private val digitalChestXRayConducted = FormElement(
        id = 5,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_is_digital_chest_xray_conducted),
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        hasDependants = true
    )

    private val digitalChestXRayResult = FormElement(
        id = 6,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_digital_chest_xray_result),
        arrayId = R.array.tb_test_result,
        entries = resources.getStringArray(R.array.tb_test_result),
        required = false,
        hasDependants = true
    )

    private val naatConducted = FormElement(
        id = 9,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_naat_conducted),
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        hasDependants = true
    )

    private val naatResult = FormElement(
        id = 10,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_naat_result),
        arrayId = R.array.tb_test_result,
        entries = resources.getStringArray(R.array.tb_test_result),
        required = false,
        hasDependants = true
    )

    private val liquidCultureConducted = FormElement(
        id = 16,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_liquid_culture_conducted),
        entries = resources.getStringArray(R.array.yes_no),
        required = false,
        hasDependants = true
    )

    private val liquidCultureResult = FormElement(
        id = 17,
        inputType = InputType.RADIO,
        title = resources.getString(R.string.tb_liquid_culture_result),
        arrayId = R.array.tb_test_result,
        entries = resources.getStringArray(R.array.tb_test_result),
        required = false,
        hasDependants = true
    )

    private val nikshayId = FormElement(
        id = 11,
        inputType = InputType.EDIT_TEXT,
        title = resources.getString(R.string.nikshay_id),
        required = false
    )

    suspend fun setUpPage(
        ben: BenRegCache?,
        screening: TBScreeningCache?,
        diagnostics: TBDiagnosticsCache?,
        saved: TBSuspectedCache?,
        vital: VitalCache? = null
    ) {
        benCache = ben
        screeningCache = screening
        vitalCache = vital
        diagnosticsCache = diagnostics
        savedCache = saved
        isQuickPrefillLockActive = saved?.visitLabel.isNullOrBlank() && saved != null
        ben?.let {
            dateOfVisit.min = it.regDate
        }
        // TBScreeningCache.sputumSampleSubmittedAt is never populated (hardcoded to null in
        // TBScreeningDataset) — the device-integration flow writes this onto TBDiagnosticsCache
        // instead, so that's the real source; screening is kept only as a legacy fallback.
        val submitted = diagnostics?.sputumSubmittedAt ?: saved?.sputumSubmittedAt ?: screening?.sputumSampleSubmittedAt
        sputumSampleSubmittedAtScreeningCamp.value = when {
            submitted.equals("TB Screening Camp", ignoreCase = true) || submitted.equals("Yes", ignoreCase = true) -> yesValue
            else -> noValue
        }

        if (saved == null) {
            dateOfVisit.value = getDateFromLong(System.currentTimeMillis())
            prefillFromDiagnostics(diagnostics)
        } else {
            dateOfVisit.value = getDateFromLong(saved.visitDate)
            sputumCollected.value = boolToYesNo(saved.isSputumCollected)
            sputumSubmittedAt.value = getLocalValueInArray(
                R.array.tb_diagnostics_sputum_submitted_at,
                saved.sputumSubmittedAt
            )
//            sputumTestResult.value = getLocalValueInArray(R.array.tb_test_result, saved.sputumTestResult)
            digitalChestXRayConducted.value = boolToYesNo(saved.isChestXRayDone)
            digitalChestXRayResult.value = mapToPositiveNegative(saved.chestXRayResult)
            naatConducted.value = boolToYesNo(saved.isNaatConducted)
            naatResult.value = mapToPositiveNegative(saved.naatResult)
            liquidCultureConducted.value = boolToYesNo(saved.isLiquidCultureConducted)
            liquidCultureResult.value = getLocalValueInArray(R.array.tb_test_result, saved.liquidCultureResult)
            nikshayId.value = saved.nikshayId
            if (saved.visitLabel.isNullOrBlank()) {
                prefillMissingFromDiagnostics(diagnostics)
            }
        }
        if (nikshayId.value.isNullOrBlank()) {
            nikshayId.value = ben?.nikshayId?.takeIf { it.isNotBlank() }
        }

        diagnostics?.let { diag ->
            if (!diag.chestXRayResult.isNullOrBlank()) {
                digitalChestXRayConducted.value = yesValue
                digitalChestXRayResult.value = getLocalValueInArray(R.array.tb_test_result, diag.chestXRayResult) ?: diag.chestXRayResult
            }
            if (!diag.naatResult.isNullOrBlank()) {
                sputumCollected.value = yesValue
                naatConducted.value = yesValue
                naatResult.value = getLocalValueInArray(R.array.tb_truenat_mtb_result, mapMtbResultForUi(diag.naatResult)) ?: mapMtbResultForUi(diag.naatResult)
            }
        }

        syncFieldStates()
        applyOrderViews()
        setUpPage(buildFormList())
    }

    override suspend fun handleListOnValueChanged(formId: Int, index: Int): Int {
        if (formId == digitalChestXRayResult.id) {
            return refreshXRayDependentFields(digitalChestXRayResult)
        }

        if (formId == digitalChestXRayConducted.id && !isYes(digitalChestXRayConducted)) {
            digitalChestXRayResult.value = null
            syncFieldStates()
            val addItems = mutableListOf<FormElement>()
            val removeItems = mutableListOf(digitalChestXRayResult)

            if (isSputumReferralEnabled()) {
                addItems.add(sputumCollected)
                if (isYes(sputumCollected)) addItems.add(sputumSubmittedAt)
            } else {
                removeItems.addAll(listOf(sputumSubmittedAt, sputumCollected))
            }

            if (isNaatReferralEnabled()) {
                addItems.add(naatConducted)
                if (isYes(naatConducted)) addItems.add(naatResult)
            } else {
                removeItems.addAll(listOf(naatResult, naatConducted))
            }

            val updateIndex = triggerDependants(
                source = digitalChestXRayConducted,
                removeItems = removeItems,
                addItems = addItems
            )
            updateNikshayVisibility()
            return updateIndex
        }

        syncFieldStates()
        triggerDependants(
            source = sputumCollected,
            passedIndex = if (isYes(sputumCollected)) 1 else 0,
            triggerIndex = 1,
//            target = listOf(sputumSubmittedAt, sputumTestResult)
            target = listOf(sputumSubmittedAt)
        )
        triggerDependants(
            source = digitalChestXRayConducted,
            passedIndex = if (isYes(digitalChestXRayConducted)) 1 else 0,
            triggerIndex = 1,
            target = digitalChestXRayResult
        )
        triggerDependants(
            source = naatConducted,
            passedIndex = if (isYes(naatConducted)) 1 else 0,
            triggerIndex = 1,
            target = naatResult
        )
        triggerDependants(
            source = liquidCultureConducted,
            passedIndex = if (isYes(liquidCultureConducted)) 1 else 0,
            triggerIndex = 1,
            target = liquidCultureResult
        )
        updateNikshayVisibility()
        return 0
    }

    private fun refreshXRayDependentFields(source: FormElement): Int {
        syncFieldStates()
        val addItems = mutableListOf<FormElement>()
        val removeItems = mutableListOf<FormElement>()

        if (isSputumReferralEnabled()) {
            addItems.add(sputumCollected)
            if (isYes(sputumCollected)) addItems.add(sputumSubmittedAt)
        } else {
            removeItems.addAll(listOf(sputumSubmittedAt, sputumCollected))
        }

        if (isNaatReferralEnabled()) {
            addItems.add(naatConducted)
            if (isYes(naatConducted)) addItems.add(naatResult)
        } else {
            removeItems.addAll(listOf(naatResult, naatConducted))
        }

        val updateIndex = triggerDependants(
            source = source,
            removeItems = removeItems,
            addItems = addItems
        )
        updateNikshayVisibility()
        return updateIndex
    }

    override fun mapValues(cacheModel: FormDataModel, pageNumber: Int) {
        (cacheModel as TBSuspectedCache).let { form ->
            val confirmed = isMarkedConfirmed()
            Log.d("checkValue",""+confirmed)

            form.visitDate = getLongFromDate(dateOfVisit.value)
            form.visitLabel = resources.getString(R.string.visit_format, 1)
            form.typeOfTBCase = null
            form.reasonForSuspicion = null
            form.otherReasonForSuspicion = null
            form.hasSymptoms = true
            form.isSputumCollected = isYes(sputumCollected).takeIf { isSputumReferralEnabled() }
            form.sputumSubmittedAt =
                getEnglishValueInArray(R.array.tb_diagnostics_sputum_submitted_at, sputumSubmittedAt.value)
//            form.sputumTestResult = getEnglishValueInArray(R.array.tb_test_result, sputumTestResult.value)
            form.isChestXRayDone = isYes(digitalChestXRayConducted).takeIf { isDigitalChestXRayReferralEnabled() }
            form.chestXRayResult = getEnglishValueInArray(R.array.tb_test_result, digitalChestXRayResult.value)
            form.isAICoughAssessmentDone = null
            form.aiCoughAssessmentResult = null
            form.isNaatConducted = isYes(naatConducted).takeIf { isNaatReferralEnabled() }
            form.naatResult = getEnglishValueInArray(R.array.tb_test_result, naatResult.value)
            form.isLiquidCultureConducted = isYes(liquidCultureConducted)
            form.liquidCultureResult = getEnglishValueInArray(R.array.tb_test_result, liquidCultureResult.value)
            form.nikshayId = nikshayId.value?.trim()?.takeIf { it.isNotEmpty() }
            form.referralFacility = null
            form.isTBConfirmed = confirmed
            form.isDRTBConfirmed = null
            form.isConfirmed = confirmed
        }
    }

    fun getSubmissionIndex(): Int = getIndexOfElement(dateOfVisit)

    fun getAlerts(): String? =
        if (isMarkedConfirmed()) resources.getString(R.string.tb_suspected_alert_confirmed) else null

//    private fun buildFormList(): List<FormElement> = listOf(
//        dateOfVisit,
//    ).toMutableList().apply {
//        add(digitalChestXRayConducted)
//        if (isYes(digitalChestXRayConducted)) add(digitalChestXRayResult)
//        if (isSputumReferralEnabled()) {
//            add(sputumCollected)
////            if (isYes(sputumCollected)) addAll(listOf(sputumSubmittedAt, sputumTestResult))
//            if (isYes(sputumCollected)) addAll(listOf(sputumSubmittedAt))
//        }
//        if (isNaatReferralEnabled()) {
//            add(naatConducted)
//            if (isYes(naatConducted)) add(naatResult)
//        }
//        if (isLiquidCultureReferralEnabled()) {
//            add(liquidCultureConducted)
//            if (isYes(liquidCultureConducted)) add(liquidCultureResult)
//        }
//        if (shouldEnableNikshayId()) add(nikshayId)
//    }

    private fun buildFormList(): List<FormElement> = listOf(
        dateOfVisit,
        sputumSampleSubmittedAtScreeningCamp,
    ).toMutableList().apply {

        if (isDigitalChestXRayReferralEnabled()) {
            add(digitalChestXRayConducted)
            if (isYes(digitalChestXRayConducted) || !digitalChestXRayResult.value.isNullOrBlank()) {
                add(digitalChestXRayResult)
            }
        }

        if (isSputumReferralEnabled()) {
            add(sputumCollected)
            if (isYes(sputumCollected)) {
                add(sputumSubmittedAt)
            }
        }

        if (isNaatReferralEnabled()) {
            add(naatConducted)
            if (isYes(naatConducted) || !naatResult.value.isNullOrBlank()) {
                add(naatResult)
            }
        }

        if (isLiquidCultureReferralEnabled()) {
            add(liquidCultureConducted)
            if (isYes(liquidCultureConducted)) {
                add(liquidCultureResult)
            }
        }

        if (shouldEnableNikshayId()) {
            add(nikshayId)
        }
    }
    private fun syncFieldStates() {
        if (isChestXRayPositive() && naatConducted.value.isNullOrBlank()) {
            naatConducted.value = yesValue
        }

        syncReferralDrivenField(
            radioField = digitalChestXRayConducted,
            referralEnabled =  isDigitalChestXRayReferralEnabled(),
            locked = shouldLockDigitalChestXRayConducted()
        )
        syncReferralDrivenField(
            radioField = naatConducted,
            referralEnabled = isNaatReferralEnabled(),
            locked = shouldLockTrueNatConducted()
        )
        syncReferralDrivenField(
            radioField = liquidCultureConducted,
            referralEnabled = isLiquidCultureReferralEnabled(),
            locked = shouldLockLiquidCultureConducted()
        )
        syncReferralDrivenField(
            radioField = sputumCollected,
            referralEnabled = isSputumReferralEnabled(),
            locked = shouldLockSputumCollected()
        )

        sputumSubmittedAt.isEnabled = isSputumReferralEnabled() && isYes(sputumCollected)
//        sputumSubmittedAt.required = sputumSubmittedAt.isEnabled
        sputumSubmittedAt.required = false
        if (!sputumSubmittedAt.isEnabled) resetField(sputumSubmittedAt)

//        sputumTestResult.isEnabled = isSputumReferralEnabled() && isYes(sputumCollected)
//        sputumTestResult.required = sputumTestResult.isEnabled
//        if (!sputumTestResult.isEnabled) resetField(sputumTestResult)

        digitalChestXRayResult.isEnabled =
            isDigitalChestXRayReferralEnabled() &&
            isYes(digitalChestXRayConducted) &&
            !shouldLockDigitalChestXRayResult()
        digitalChestXRayResult.required = digitalChestXRayResult.isEnabled
        if (!digitalChestXRayResult.isEnabled && !shouldLockDigitalChestXRayResult()) resetField(digitalChestXRayResult)

        naatResult.isEnabled = isNaatReferralEnabled() && isYes(naatConducted) && !shouldLockTrueNatResult()
        naatResult.required = naatResult.isEnabled
        if (!naatResult.isEnabled && !shouldLockTrueNatResult()) resetField(naatResult)

        liquidCultureResult.isEnabled =
            isLiquidCultureReferralEnabled() &&
            isYes(liquidCultureConducted) &&
            !shouldLockLiquidCultureResult()
        liquidCultureResult.required = liquidCultureResult.isEnabled
        if (!liquidCultureResult.isEnabled && !shouldLockLiquidCultureResult()) resetField(liquidCultureResult)

        nikshayId.isEnabled = shouldEnableNikshayId()
        if (!nikshayId.isEnabled) resetField(nikshayId)

    }

    private fun syncReferralDrivenField(radioField: FormElement, referralEnabled: Boolean, locked: Boolean = false) {
        radioField.isEnabled = referralEnabled && !locked
        radioField.required = referralEnabled
        if (!referralEnabled && !locked) {
            resetField(radioField)
        }
    }

    private fun shouldLockDigitalChestXRayConducted(): Boolean =
        isQuickPrefillLockActive && (savedCache?.isChestXRayDone != null || diagnosticsCache?.isChestXRayDone != null)

    private fun shouldLockDigitalChestXRayResult(): Boolean =
        isQuickPrefillLockActive && (!savedCache?.chestXRayResult.isNullOrBlank() || !diagnosticsCache?.chestXRayResult.isNullOrBlank())

    private fun shouldLockSputumCollected(): Boolean =
        isQuickPrefillLockActive && (savedCache?.isSputumCollected != null || diagnosticsCache?.isReferredForSputum != null)

    private fun shouldLockTrueNatConducted(): Boolean =
        isQuickPrefillLockActive && (savedCache?.isNaatConducted != null || diagnosticsCache?.isNaatConducted != null)

    private fun shouldLockTrueNatResult(): Boolean =
        isQuickPrefillLockActive && (!savedCache?.naatResult.isNullOrBlank() || !diagnosticsCache?.naatResult.isNullOrBlank())

    private fun shouldLockLiquidCultureConducted(): Boolean =
        isQuickPrefillLockActive && (savedCache?.isLiquidCultureConducted != null || diagnosticsCache?.isLiquidCultureConducted != null)

    private fun shouldLockLiquidCultureResult(): Boolean =
        isQuickPrefillLockActive && (!savedCache?.liquidCultureResult.isNullOrBlank() || !diagnosticsCache?.liquidCultureResult.isNullOrBlank())

    private fun shouldEnableNikshayId(): Boolean =
        isYes(sputumCollected) ||
            isYes(digitalChestXRayConducted) ||
            isYes(naatConducted)

    private fun isMarkedConfirmed(): Boolean =
            naatResult.value == positiveNegativeEntries.getOrNull(0) ||
            liquidCultureResult.value == positiveNegativeEntries.getOrNull(0)

    private fun isSputumReferralEnabled(): Boolean =
        isChestXRayPositive() ||
            diagnosticsCache?.isReferredForSputum == true ||
            screeningCache?.historyOfTb == true ||
            isPregnant() ||
            screeningCache?.takingAntiTBDrugs == true ||
            savedCache?.isSputumCollected != null

    private fun isDigitalChestXRayReferralEnabled(): Boolean =
        !isPregnant() || diagnosticsCache?.isChestXRayDone != null || savedCache?.isChestXRayDone != null

    private fun isNaatReferralEnabled(): Boolean =
        isChestXRayPositive() ||
            hasActiveOrder(diagnosticsCache?.trueNatOrderStatus) ||
            isYes(sputumCollected) ||
            diagnosticsCache?.isNaatConducted != null ||
            savedCache?.isNaatConducted != null

    // Liquid Culture is enabled when any one of the three "Other Details" questions is Yes:
    // History of TB, currently taking anti-TB drugs, or family history of TB — matching
    // TBSuspectedQuickDataset.shouldShowLiquidCultureConducted().
    private fun isLiquidCultureReferralEnabled(): Boolean =
        screeningCache?.historyOfTb == true ||
            screeningCache?.takingAntiTBDrugs == true ||
            screeningCache?.familySufferingFromTB == true ||
            diagnosticsCache?.isLiquidCultureConducted != null ||
            savedCache?.isLiquidCultureConducted != null

    private fun isChestXRayPositive(): Boolean =
        digitalChestXRayResult.value == positiveNegativeEntries.getOrNull(0)

    private fun isUnderFive(): Boolean {
        val ben = benCache ?: return false
        return when (ben.ageUnit) {
            AgeUnit.YEARS -> ben.age <= 5
            AgeUnit.MONTHS, AgeUnit.DAYS -> true
            else -> false
        }
    }

    private fun isPregnant(): Boolean = TbReferralRules.isPregnant(
        benCache, vitalCache?.keyPopulationRiskFactors, screeningCache?.keyPopulationRiskFactors
    )

    private fun resetField(formElement: FormElement) {
        formElement.value = null
        formElement.errorText = null
    }

    private fun prefillFromDiagnostics(diagnostics: TBDiagnosticsCache?) {
        diagnostics ?: return
        val isSputumCollectedVal = diagnostics.isReferredForSputum == true || !diagnostics.naatResult.isNullOrBlank()
        sputumCollected.value = boolToYesNo(if (isSputumCollectedVal) true else diagnostics.isReferredForSputum)
        sputumSubmittedAt.value = getLocalValueInArray(
            R.array.tb_diagnostics_sputum_submitted_at,
            diagnostics.sputumSubmittedAt
        )
        val isXrayDone = diagnostics.isChestXRayDone == true || !diagnostics.chestXRayResult.isNullOrBlank()
        digitalChestXRayConducted.value = boolToYesNo(if (isXrayDone) true else diagnostics.isChestXRayDone)
        digitalChestXRayResult.value = getLocalValueInArray(R.array.tb_test_result, diagnostics.chestXRayResult) ?: diagnostics.chestXRayResult
        val isNaatDone = diagnostics.isNaatConducted == true || !diagnostics.naatResult.isNullOrBlank()
        naatConducted.value = boolToYesNo(
            if (isNaatDone) true else (diagnostics.isNaatConducted ?: diagnostics.chestXRayResult.isPositiveTestResult().takeIf { it })
        )
        naatResult.value = getLocalValueInArray(R.array.tb_truenat_mtb_result, mapMtbResultForUi(diagnostics.naatResult)) ?: mapMtbResultForUi(diagnostics.naatResult)
        liquidCultureConducted.value = boolToYesNo(
            diagnostics.isLiquidCultureConducted ?: diagnostics.recommendedForLiquidCultureTest
        )
        liquidCultureResult.value = getLocalValueInArray(R.array.tb_test_result, diagnostics.liquidCultureResult)
        nikshayId.value = diagnostics.nikshayId
    }

    private fun prefillMissingFromDiagnostics(diagnostics: TBDiagnosticsCache?) {
        diagnostics ?: return
        if (sputumCollected.value.isNullOrBlank()) {
            val isSputumCollectedVal = diagnostics.isReferredForSputum == true || !diagnostics.naatResult.isNullOrBlank()
            sputumCollected.value = boolToYesNo(if (isSputumCollectedVal) true else diagnostics.isReferredForSputum)
        }
        if (sputumSubmittedAt.value.isNullOrBlank()) {
            sputumSubmittedAt.value = getLocalValueInArray(
                R.array.tb_diagnostics_sputum_submitted_at,
                diagnostics.sputumSubmittedAt
            )
        }
        if (digitalChestXRayConducted.value.isNullOrBlank()) {
            val isXrayDone = diagnostics.isChestXRayDone == true || !diagnostics.chestXRayResult.isNullOrBlank()
            digitalChestXRayConducted.value = boolToYesNo(if (isXrayDone) true else diagnostics.isChestXRayDone)
        }
        if (digitalChestXRayResult.value.isNullOrBlank()) {
            digitalChestXRayResult.value = getLocalValueInArray(R.array.tb_test_result, diagnostics.chestXRayResult) ?: diagnostics.chestXRayResult
        }
        if (naatConducted.value.isNullOrBlank()) {
            val isNaatDone = diagnostics.isNaatConducted == true || !diagnostics.naatResult.isNullOrBlank()
            naatConducted.value = boolToYesNo(
                if (isNaatDone) true else (diagnostics.isNaatConducted ?: diagnostics.chestXRayResult.isPositiveTestResult().takeIf { it })
            )
        }
        if (naatResult.value.isNullOrBlank()) {
            naatResult.value = getLocalValueInArray(R.array.tb_truenat_mtb_result, mapMtbResultForUi(diagnostics.naatResult)) ?: mapMtbResultForUi(diagnostics.naatResult)
        }
        if (liquidCultureConducted.value.isNullOrBlank()) {
            liquidCultureConducted.value = boolToYesNo(
                diagnostics.isLiquidCultureConducted ?: diagnostics.recommendedForLiquidCultureTest
            )
        }
        if (liquidCultureResult.value.isNullOrBlank()) {
            liquidCultureResult.value = getLocalValueInArray(R.array.tb_test_result, diagnostics.liquidCultureResult)
        }
        if (nikshayId.value.isNullOrBlank()) nikshayId.value = diagnostics.nikshayId
    }

    private fun mapToPositiveNegative(rawValue: String?): String? {
        if (rawValue.isNullOrBlank()) return null
        getLocalValueInArray(R.array.tb_test_result, rawValue)?.let { return it }
        val clean = rawValue.trim().lowercase()
        val isPositive = clean == "tb presumptive" || clean == "tb positive" || clean == "mtb detected" || clean == "positive"
        return positiveNegativeEntries.getOrNull(if (isPositive) 0 else 1)
    }

    private fun hasActiveOrder(status: String?): Boolean = !status.isNullOrBlank()

    // ── Each test follows its own order's status ──────────────────────────────

    private fun applyOrderViews() {
        val d = diagnosticsCache
        showOrder(
            view = OrderStatusView.of(d?.xrayOrderStatus, !d?.chestXRayResult.isNullOrBlank()),
            conducted = digitalChestXRayConducted,
            result = digitalChestXRayResult,
            savedConducted = savedCache?.isChestXRayDone ?: d?.isChestXRayDone,
            storedResult = d?.chestXRayResult?.let { getLocalValueInArray(R.array.tb_test_result, it) ?: it },
            closedReason = d?.reasonNotConductedChestXray?.let {
                getLocalValueInArray(R.array.tb_reason_not_conducted_xray, it) ?: it
            }
        )
        showOrder(
            view = OrderStatusView.of(d?.trueNatOrderStatus, !d?.naatResult.isNullOrBlank()),
            conducted = naatConducted,
            result = naatResult,
            savedConducted = savedCache?.isNaatConducted ?: d?.isNaatConducted,
            storedResult = mapMtbResultForUi(d?.naatResult)?.let {
                getLocalValueInArray(R.array.tb_truenat_mtb_result, it) ?: it
            },
            closedReason = d?.reasonNotConductedNaat?.let {
                getLocalValueInArray(R.array.tb_reason_not_conducted_naat, it) ?: it
            }
        )
    }

    private fun showOrder(
        view: OrderStatusView,
        conducted: FormElement,
        result: FormElement,
        savedConducted: Boolean?,
        storedResult: String?,
        closedReason: String?
    ) {
        // No order but an answer saved without one (e.g. recorded online): keep what was saved.
        if (view == OrderStatusView.NO_ORDER && savedConducted != null) return
        conducted.value = boolToYesNo(view.conducted)
        conducted.isEnabled = false
        result.inputType = InputType.TEXT_VIEW
        result.isEnabled = false
        result.required = false
        result.value = when (view) {
            OrderStatusView.COMPLETED -> storedResult
            OrderStatusView.WAITING -> resources.getString(R.string.tb_order_waiting_result)
            OrderStatusView.INVALID -> resources.getString(R.string.tb_order_invalid_retesting)
            OrderStatusView.FAILED -> resources.getString(R.string.tb_order_failed_retry)
            OrderStatusView.NO_ORDER -> resources.getString(R.string.tb_order_not_created)
            OrderStatusView.CLOSED -> closedReason?.let { resources.getString(R.string.tb_order_not_conducted, it) }
                ?: resources.getString(R.string.tb_order_closed)
        }
    }

    private fun boolToYesNo(value: Boolean?): String =
        when (value) {
            true -> yesValue
            false -> noValue
            null -> ""
    }

    private fun isYes(formElement: FormElement): Boolean = formElement.value == yesValue

    private fun String?.isPositiveTestResult(): Boolean {
        if (isNullOrBlank()) return false
        return trim().lowercase() == "tb presumptive"
    }

    private fun updateNikshayVisibility() {
        val anchor = when {
            isNaatReferralEnabled() && isYes(naatConducted) -> naatResult
            isNaatReferralEnabled() -> naatConducted
            isDigitalChestXRayReferralEnabled() && isYes(digitalChestXRayConducted) -> digitalChestXRayResult
            isDigitalChestXRayReferralEnabled() -> digitalChestXRayConducted
//            isSputumReferralEnabled() && isYes(sputumCollected) -> sputumTestResult
            else -> sputumCollected
        }
        triggerDependants(
            source = anchor,
            passedIndex = if (shouldEnableNikshayId()) 1 else 0,
            triggerIndex = 1,
            target = nikshayId
        )
    }


    private fun mapMtbResultForUi(value: String?): String? {
        if (value == null) return null
        return when {
            value.equals("TB Positive", ignoreCase = true) || value.equals("MTB detected", ignoreCase = true) -> "MTB detected"
            value.equals("TB Negative", ignoreCase = true) || value.equals("MTB not detected", ignoreCase = true) -> "MTB not detected"
            else -> value
        }
    }

    companion object {
        private const val TB_REFERRAL_CHEST_XRAY = "Digital Chest X-ray"
    }
}
