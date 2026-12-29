package org.piramalswasthya.stoptb.configuration

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Calendar
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.piramalswasthya.stoptb.R
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.helpers.Languages
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.FormElement
import org.piramalswasthya.stoptb.model.Gender
import org.piramalswasthya.stoptb.model.InputType
import org.piramalswasthya.stoptb.model.LocationEntity
import org.piramalswasthya.stoptb.model.LocationRecord
import org.piramalswasthya.stoptb.model.OrderAction
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBScreeningCache
import org.piramalswasthya.stoptb.utils.HelperUtil.getLocalizedResources

/**
 * The sputum collection date runs from the registration day up to tomorrow. A saved date, and the
 * submission center saved with it, are read-only once an MTB result is saved. A saved "sputum not
 * collected" belongs to its own order and is not carried into a new one.
 */
@RunWith(AndroidJUnit4::class)
class TBSuspectedQuickDatasetSputumDateTest {

    private val benId = 1L
    private val registeredDaysAgo = -30
    private val collectionDateId = 25
    private val dateOfVisitId = 19
    private val referredForSputumId = 2
    private val submissionCenterId = 16
    private val trueNatResultId = 6
    private val denialReasonId = 14
    private val denialOtherId = 15
    private val notConductedReasonId = 17

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val english = getLocalizedResources(context, Languages.ENGLISH)
    private val rangeError = english.getString(R.string.tb_sputum_collection_date_range_error)

    private val openOrderStatuses = listOf(OrderStatus.PENDING, OrderStatus.MANUAL_ENTRY, OrderStatus.INVALID)
    private val lastDenialReason = english.getStringArray(R.array.tb_reason_for_denial_sputum).lastIndex
    private val oldReason = "Unable to produce sputum|Others"
    private val oldReasonIndexes = "1|$lastDenialReason"
    private val oldOtherText = "Old order text"

    private fun day(offset: Int, hour: Int = 0, minute: Int = 0): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, offset)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ben(regDate: Long) = BenRegCache(
        beneficiaryId = benId, isDeath = false, reasonOfDeathId = 0, placeOfDeathId = 0, ashaId = 1,
        isKid = false, isAdult = true,
        locationRecord = LocationRecord(
            country = LocationEntity(1, "India"), state = LocationEntity(2, "State"),
            district = LocationEntity(3, "District"), block = LocationEntity(4, "Block"),
            village = LocationEntity(101, "Village")
        ),
        syncState = SyncState.UNSYNCED, isDraft = false, gender = Gender.MALE
    ).apply { this.regDate = regDate }

    /** Opens the TrueNat form with an optional saved date. */
    private fun open(ben: BenRegCache?, savedDate: Long? = null) = runBlocking {
        TBSuspectedQuickDataset(context, Languages.ENGLISH).apply {
            setUpPage(
                ben = ben, screening = null,
                saved = TBDiagnosticsCache(benId = benId, isReferredForSputum = true, sputumCollectionDate = savedDate),
                referralType = 7
            )
        }
    }

    /** MTB Detected is saved and the order waits for RIF. */
    private fun mtbDetected(savedDate: Long?, center: String? = null) = TBDiagnosticsCache(
        benId = benId, isReferredForSputum = true, isSputumCollected = true,
        sputumCollectionDate = savedDate, sputumSubmittedAt = center,
        isNaatConducted = true, naatResult = "MTB Detected", trueNatOrderStatus = OrderStatus.MANUAL_ENTRY.name
    )

    private fun openForRif(
        savedDate: Long?, center: String? = null, language: Languages = Languages.ENGLISH
    ) = runBlocking {
        TBSuspectedQuickDataset(context, language).apply {
            setUpPage(
                ben = ben(day(registeredDaysAgo)), screening = null,
                saved = mtbDetected(savedDate, center), referralType = 7
            )
            assertTrue("RIF can be entered", canEnterRif())
        }
    }

    /** Opens the full form with a locked date and center, then sets the referral to No and back to Yes. */
    private fun switchReferralOffAndOn() = runBlocking {
        TBSuspectedQuickDataset(context, Languages.ENGLISH).apply {
            setUpPage(
                ben = ben(day(registeredDaysAgo)),
                screening = TBScreeningCache(benId = benId, coughMoreThan2Weeks = true),
                saved = mtbDetected(day(-10), "DMC"), referralType = 0
            )
            updateList(referredForSputumId, 1)
            assertFalse(listFlow.value.any { it.id == collectionDateId || it.id == submissionCenterId })
            updateList(referredForSputumId, 0)
        }
    }

    private fun assertEditableCenter(expected: String, field: FormElement) {
        assertEquals(expected, field.value)
        assertEquals(InputType.DROPDOWN, field.inputType)
        assertTrue(field.isEnabled)
    }

    private fun assertReadOnlyCenter(expected: String, field: FormElement) {
        assertEquals(expected, field.value)
        assertEquals(InputType.TEXT_VIEW, field.inputType)
        assertFalse(field.isEnabled)
    }

    /** The center as the form saves it, into a record that starts without one. */
    private fun TBSuspectedQuickDataset.savedCenter(): String? =
        TBDiagnosticsCache(benId = benId).also { mapValues(it, 0) }.sputumSubmittedAt

    private fun TBSuspectedQuickDataset.field(id: Int): FormElement = listFlow.value.single { it.id == id }

    private fun TBSuspectedQuickDataset.shows(id: Int): Boolean = listFlow.value.any { it.id == id }

    private fun TBSuspectedQuickDataset.sputumCollected(): FormElement =
        english.getString(R.string.tb_is_sputum_collected).let { title -> listFlow.value.single { it.title == title } }

    /** A row that still holds "sputum not collected", with the given TrueNat order status. */
    private fun notCollected(status: OrderStatus?, mtbResult: String? = null, referred: Boolean = true) = TBDiagnosticsCache(
        benId = benId, isReferredForSputum = referred, isSputumCollected = false,
        reasonForDenialSputum = oldReason, reasonForDenialSputumOther = oldOtherText,
        naatResult = mtbResult, trueNatOrderStatus = status?.name
    )

    private fun openNotCollected(
        saved: TBDiagnosticsCache, action: OrderAction? = null, viewOnly: Boolean = false, referralType: Int = 7
    ) = runBlocking {
        TBSuspectedQuickDataset(context, Languages.ENGLISH).apply {
            setUpPage(
                ben = ben(day(registeredDaysAgo)),
                screening = TBScreeningCache(benId = benId, coughMoreThan2Weeks = true),
                saved = saved, referralMode = viewOnly, referralType = referralType, manualEntryAction = action?.name
            )
        }
    }

    private fun TBSuspectedQuickDataset.assertOldDenialShown(message: String) {
        assertEquals(message, oldReasonIndexes, field(denialReasonId).value)
        assertEquals(message, oldOtherText, field(denialOtherId).value)
    }

    /** Picks a date as the screen does, and returns the error shown. */
    private fun TBSuspectedQuickDataset.pick(date: Long): String? = runBlocking {
        field(collectionDateId).value = Dataset.getDateFromLong(date)
        updateList(collectionDateId, 0)
        field(collectionDateId).errorText
    }

    @Test
    fun registrationDayToTomorrowIsAccepted() {
        val ds = open(ben(day(registeredDaysAgo)))

        listOf(registeredDaysAgo, -10, 0, 1).forEach { assertNull("day $it", ds.pick(day(it))) }
    }

    @Test
    fun outsideTheRangeShowsTheRangeError() {
        val ds = open(ben(day(registeredDaysAgo)))

        listOf(registeredDaysAgo - 1, 2).forEach { assertEquals("day $it", rangeError, ds.pick(day(it))) }
    }

    @Test
    fun aSavedDateIsCheckedWhenTheFormOpens() {
        val ben = ben(day(registeredDaysAgo))

        assertNull(open(ben, day(registeredDaysAgo)).field(collectionDateId).errorText)
        assertEquals(rangeError, open(ben, day(registeredDaysAgo - 1)).field(collectionDateId).errorText)
    }

    @Test
    fun aRegistrationTimeOfDayStillAllowsTheRegistrationDay() {
        val ds = open(ben(day(registeredDaysAgo, hour = 15, minute = 30)))

        assertNull(ds.pick(day(registeredDaysAgo)))
        assertEquals(rangeError, ds.pick(day(registeredDaysAgo - 1)))
        assertEquals(day(registeredDaysAgo), ds.field(collectionDateId).min)
    }

    @Test
    fun withoutARegistrationDateThereIsNoMinimum() {
        listOf(ben(regDate = 0L), null).forEach { ben ->
            val ds = open(ben)

            assertNull(ds.field(collectionDateId).min)
            assertNull(ds.pick(day(-3650)))
            assertEquals(rangeError, ds.pick(day(2)))
        }
    }

    @Test
    fun anEmptySavedDateDefaultsToToday() {
        val field = open(ben(day(registeredDaysAgo))).field(collectionDateId)

        assertEquals(Dataset.getDateFromLong(day(0)), field.value)
        assertNull(field.errorText)
    }

    @Test
    fun onlyTheCollectionDateGetsTheLimits() {
        val ds = open(ben(day(registeredDaysAgo)))

        assertEquals(day(registeredDaysAgo), ds.field(collectionDateId).min)
        // The last millisecond of tomorrow.
        assertEquals(day(2) - 1, ds.field(collectionDateId).max)

        val visit = ds.field(dateOfVisitId)
        assertNull(visit.min)
        assertTrue(visit.max!! <= System.currentTimeMillis())
        assertEquals(Dataset.getDateFromLong(day(0)), visit.value)
        assertNull(visit.errorText)
    }

    @Test
    fun aSavedDateIsReadOnlyWhenRifIsEntered() {
        // The second date is before registration, where an editable field shows the range error.
        listOf(-10, registeredDaysAgo - 1).forEach {
            val field = openForRif(day(it)).field(collectionDateId)

            assertEquals("day $it", Dataset.getDateFromLong(day(it)), field.value)
            assertEquals("day $it", InputType.TEXT_VIEW, field.inputType)
            assertFalse("day $it", field.isEnabled)
            assertFalse("day $it", field.required)
            assertNull("day $it", field.errorText)
        }
    }

    @Test
    fun aReadOnlyDateIsSavedUnchanged() {
        listOf(day(-10), day(-10, hour = 15, minute = 30)).forEach { savedDate ->
            val ds = openForRif(savedDate)
            // Starts without a date, so the value can only come from the form.
            val form = TBDiagnosticsCache(benId = benId)

            ds.mapValues(form, 0)

            assertEquals(savedDate, form.sputumCollectionDate)
        }
    }

    @Test
    fun aMissingDateCanStillBeEnteredWithRif() {
        val ds = openForRif(savedDate = null)

        val field = ds.field(collectionDateId)
        assertEquals(InputType.DATE_PICKER, field.inputType)
        assertTrue(field.isEnabled)
        assertTrue(field.required)
        assertEquals(Dataset.getDateFromLong(day(0)), field.value)
        assertNull(ds.pick(day(registeredDaysAgo)))
        assertEquals(rangeError, ds.pick(day(registeredDaysAgo - 1)))
        assertEquals(rangeError, ds.pick(day(2)))
    }

    @Test
    fun theDateIsEditableAgainForARowWithoutAnMtbResult() = runBlocking {
        val ds = openForRif(day(-10))

        ds.setUpPage(
            ben = ben(day(registeredDaysAgo)), screening = null,
            saved = TBDiagnosticsCache(benId = benId, isReferredForSputum = true, sputumCollectionDate = day(-5)),
            referralType = 7
        )

        val field = ds.field(collectionDateId)
        assertEquals(InputType.DATE_PICKER, field.inputType)
        assertTrue(field.isEnabled)
        assertTrue(field.required)
        assertEquals(Dataset.getDateFromLong(day(-5)), field.value)
    }

    @Test
    fun switchingTheReferralOffAndOnBringsTheSavedDateBack() {
        val field = switchReferralOffAndOn().field(collectionDateId)

        assertEquals(Dataset.getDateFromLong(day(-10)), field.value)
        assertEquals(InputType.TEXT_VIEW, field.inputType)
        assertFalse(field.isEnabled)
    }

    @Test
    fun aSavedCenterIsReadOnlyWhenRifIsEntered() {
        // The second center is not one of the app's options, and must be saved unchanged too.
        listOf("DMC", "Other centre").forEach { center ->
            val ds = openForRif(day(-10), center)

            assertReadOnlyCenter(center, ds.field(submissionCenterId))
            assertEquals(center, ds.savedCenter())
        }
    }

    @Test
    fun theCenterIsEditableWithoutAnMtbResultADateOrACenter() = runBlocking {
        val withoutMtbResult = TBSuspectedQuickDataset(context, Languages.ENGLISH)
        withoutMtbResult.setUpPage(
            ben = ben(day(registeredDaysAgo)), screening = null,
            saved = TBDiagnosticsCache(
                benId = benId, isReferredForSputum = true, sputumCollectionDate = day(-10), sputumSubmittedAt = "DMC"
            ),
            referralType = 7
        )

        assertEditableCenter("DMC", withoutMtbResult.field(submissionCenterId))
        assertEditableCenter("DMC", openForRif(savedDate = null, center = "DMC").field(submissionCenterId))
        // Without a saved center the first option is the default.
        assertEditableCenter("TB Screening Camp", openForRif(day(-10), center = null).field(submissionCenterId))
    }

    @Test
    fun switchingTheReferralOffAndOnBringsTheSavedCenterBack() {
        val ds = switchReferralOffAndOn()

        assertReadOnlyCenter("DMC", ds.field(submissionCenterId))
        assertEquals("DMC", ds.savedCenter())
    }

    @Test
    fun theCenterIsEditableAgainForARowWithoutAnMtbResult() = runBlocking {
        val ds = openForRif(day(-10), "DMC")

        ds.setUpPage(
            ben = ben(day(registeredDaysAgo)), screening = null,
            saved = TBDiagnosticsCache(
                benId = benId, isReferredForSputum = true, sputumCollectionDate = day(-5), sputumSubmittedAt = "PHC"
            ),
            referralType = 7
        )

        assertEditableCenter("PHC", ds.field(submissionCenterId))
    }

    @Test
    fun aReadOnlyCenterIsShownInHindiAndSavedInEnglish() {
        val hindi = getLocalizedResources(context, Languages.HINDI)
            .getStringArray(R.array.tb_diagnostics_sputum_submitted_at).first()
        // This option has a different text in Hindi; "DMC" does not.
        assertNotEquals("TB Screening Camp", hindi)

        val ds = openForRif(day(-10), "TB Screening Camp", Languages.HINDI)

        assertReadOnlyCenter(hindi, ds.field(submissionCenterId))
        assertEquals("TB Screening Camp", ds.savedCenter())
    }

    @Test
    fun aNewOrderOpensAsCollectedToEnterAResult() {
        openOrderStatuses.forEach { status ->
            val ds = openNotCollected(notCollected(status), OrderAction.COMPLETE)

            assertEquals("$status", ds.yesValue, ds.sputumCollected().value)
            assertTrue("$status", ds.sputumCollected().isEnabled)
            assertEquals("$status", ds.yesValue, ds.field(ds.trueNatConducted.id).value)
            assertEquals("$status", Dataset.getDateFromLong(day(0)), ds.field(collectionDateId).value)
            assertEquals("$status", InputType.RADIO, ds.field(trueNatResultId).inputType)
            assertTrue("$status", ds.field(trueNatResultId).isEnabled)
            assertFalse("$status", ds.shows(denialReasonId))
        }
    }

    @Test
    fun aNewOrderOpensAsCollectedForNotConducted() {
        openOrderStatuses.forEach { status ->
            val ds = openNotCollected(notCollected(status), OrderAction.NOT_CONDUCTED)

            assertEquals("$status", ds.yesValue, ds.sputumCollected().value)
            assertEquals("$status", ds.noValue, ds.field(ds.trueNatConducted.id).value)
            assertTrue("$status", ds.shows(notConductedReasonId))
            assertFalse("$status", ds.shows(denialReasonId))
        }
    }

    @Test
    fun refusingOnANewOrderDoesNotBringBackTheOldReason() = runBlocking {
        val ds = openNotCollected(notCollected(OrderStatus.PENDING), OrderAction.COMPLETE)

        ds.updateList(ds.sputumCollected().id, 1)
        assertEquals(ds.noValue, ds.sputumCollected().value)
        // The form's own default, the first reason.
        assertEquals("0", ds.field(denialReasonId).value)

        // Choosing "Others" opens its text field, which must be empty.
        ds.field(denialReasonId).value = "$lastDenialReason"
        ds.updateList(denialReasonId, lastDenialReason)
        assertNull(ds.field(denialOtherId).value)
    }

    @Test
    fun anMtbResultOnAnOpenOrderShowsCollectedAndTheRifRows() {
        openOrderStatuses.forEach { status ->
            val ds = openNotCollected(notCollected(status, mtbResult = "MTB Detected"), OrderAction.COMPLETE)

            assertEquals("$status", ds.yesValue, ds.sputumCollected().value)
            assertFalse("$status", ds.sputumCollected().isEnabled)
            assertTrue("$status", ds.shows(ds.rifConducted.id))
            assertTrue("$status", ds.shows(ds.trueNatRifResult.id))
        }
    }

    @Test
    fun aClosedOrFailedOrderKeepsNotCollectedAndItsReason() {
        mapOf(OrderStatus.CLOSED to true, OrderStatus.FAILED to false).forEach { (status, viewOnly) ->
            val ds = openNotCollected(notCollected(status), viewOnly = viewOnly)

            assertEquals("$status", ds.noValue, ds.sputumCollected().value)
            ds.assertOldDenialShown("$status")
        }
    }

    @Test
    fun aRefusedReferralWithoutAnOrderKeepsItsReason() {
        val ds = openNotCollected(notCollected(status = null, referred = false), referralType = 0)

        assertEquals(ds.noValue, ds.field(referredForSputumId).value)
        ds.assertOldDenialShown("no order")
    }

    @Test
    fun savingAResultOnANewOrderClearsTheOldDenial() = runBlocking {
        val ds = openNotCollected(notCollected(OrderStatus.PENDING), OrderAction.COMPLETE)
        ds.updateList(trueNatResultId, ds.field(trueNatResultId).entries!!.indexOf("MTB Not Detected"))
        // The stored row, still with the old denial.
        val form = notCollected(OrderStatus.PENDING)

        ds.mapValues(form, 0)

        assertEquals("MTB Not Detected", form.naatResult)
        assertEquals(true, form.isSputumCollected)
        assertNull(form.reasonForDenialSputum)
        assertNull(form.reasonForDenialSputumOther)
    }

    /** A new order's row as createOrder leaves it: "no" only means that there is no sample yet. */
    private fun noSampleYet(status: OrderStatus, mtbResult: String? = null) = notCollected(status, mtbResult).copy(
        reasonForDenialSputum = null, reasonForDenialSputumOther = null, sputumSubmittedAt = "TB Screening Camp"
    )

    @Test
    fun aSavedNoCountsAsNotCollectedOnlyWithAReason() {
        (openOrderStatuses + OrderStatus.FAILED + OrderStatus.CLOSED).forEach { status ->
            val ds = openNotCollected(noSampleYet(status))

            assertEquals("$status", ds.yesValue, ds.sputumCollected().value)
            assertFalse("$status", ds.shows(denialReasonId))
        }

        val closed = openNotCollected(notCollected(OrderStatus.CLOSED))
        assertEquals(closed.noValue, closed.sputumCollected().value)
        closed.assertOldDenialShown("closed with a reason")
    }

    @Test
    fun anMtbResultOnANewOrderLeavesTheDateAndCenterEditable() {
        val ds = openNotCollected(noSampleYet(OrderStatus.MANUAL_ENTRY, mtbResult = "MTB Detected"))

        val date = ds.field(collectionDateId)
        assertEquals(InputType.DATE_PICKER, date.inputType)
        assertTrue(date.isEnabled)
        assertEquals(Dataset.getDateFromLong(day(0)), date.value)
        assertEditableCenter("TB Screening Camp", ds.field(submissionCenterId))
    }
}
