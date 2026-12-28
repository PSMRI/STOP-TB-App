package org.piramalswasthya.stoptb.repositories

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.model.DiagnosticResultEntry
import org.piramalswasthya.stoptb.model.OrderResultData
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.repositories.tb.OrderResultMerger
import org.piramalswasthya.stoptb.repositories.tb.mergedDiagnosticsRow
import org.piramalswasthya.stoptb.repositories.tb.suspectedFromDiagnostics

/**
 * The pure pieces the changes-feed order apply is built from. The feed applies a page of orders
 * in one transaction and skips rows that come out unchanged, so applying the same result twice
 * must give an identical row.
 */
class FeedDiagnosticOrderMergeTest {

    private val benId = 422455468513L

    // The form-save merge lives in TbLocalRepo.
    private val local = org.piramalswasthya.stoptb.repositories.tb.TbLocalRepo(
        mock(TBDao::class.java), mock(BenDao::class.java),
        org.piramalswasthya.stoptb.repositories.tb.BenIdLocks(), mock(InAppDb::class.java)
    )

    private fun result(status: String, summary: String? = null, id: String = "ext-1") =
        OrderResultData(externalOrderId = id, status = status, resultSummary = summary)

    private fun merge(existing: TBDiagnosticsCache?, type: String, data: OrderResultData) =
        OrderResultMerger.mergeOrderResult(existing, benId, type, data, data.status ?: "IN_PROGRESS")

    /** An order in the `results` list shape: one entry per test. */
    private fun mtbOrder(
        status: String, mtb: String? = null, rif: String? = null, id: String = "ext-mtb",
        reasonToCloseMTB: String? = null, reasonToCloseMDRRIF: String? = null
    ) = OrderResultData(
        externalOrderId = id, orderType = "MTB", status = status,
        results = listOfNotNull(
            mtb?.let { DiagnosticResultEntry(resultType = "MTB", providerStatus = status, resultSummary = it) },
            rif?.let { DiagnosticResultEntry(resultType = "MDR_RIF", providerStatus = "COMPLETED", resultSummary = it) }
        ),
        reasonToCloseMTB = reasonToCloseMTB, reasonToCloseMDRRIF = reasonToCloseMDRRIF
    )

    @Test
    fun pendingXrayOrderOnANewRow() {
        val merged = merge(null, "XRAY_CHEST", result("PENDING"))
        assertEquals(OrderStatus.PENDING.name, merged.xrayOrderStatus)
        assertEquals("ext-1", merged.xrayOrderId)
        assertEquals(true, merged.isReferredForDigitalChestXray)
    }

    @Test
    fun unrecognisedStatusIsHeldAsPending() {
        val merged = merge(null, "SPUTUM_TRUENAT", result("SOMETHING_NEW"))
        assertEquals(OrderStatus.PENDING.name, merged.trueNatOrderStatus)
        assertEquals("ext-1", merged.trueNatOrderId)
    }

    @Test
    fun applyingTheSameResultTwiceGivesTheSameRow() {
        for ((type, data) in listOf(
            "XRAY_CHEST" to result("PENDING"),
            "XRAY_CHEST" to result("COMPLETED", "Normal"),
            "SPUTUM_TRUENAT" to result("COMPLETED", "MTB Not Detected"),
            "MDR_RIF" to result("FAILED")
        )) {
            val once = merge(null, type, data).copy(syncState = SyncState.SYNCED)
            val twice = merge(once, type, data).copy(syncState = SyncState.SYNCED)
            assertEquals("$type ${data.status}", once, twice)
        }
    }

    // ── A new order's "no sample yet" marker that the server hasn't accepted ─────────────────

    @Test
    fun aFeedOrderKeepsAnUnsentNoSampleMarkerQueued() {
        // createOrder's row after a failed upload.
        val marked = TBDiagnosticsCache(
            benId = benId, trueNatOrderId = "ext-new", trueNatOrderStatus = OrderStatus.PENDING.name,
            isReferredForSputum = true, isSputumCollected = false, syncState = SyncState.UNSYNCED
        )
        listOf(
            "SPUTUM_TRUENAT" to mtbOrder("PENDING", mtb = "TB Positive", id = "ext-new"),
            "XRAY_CHEST" to result("COMPLETED", "Normal")
        ).forEach { (type, order) ->
            val row = mergedDiagnosticsRow(merge(marked, type, order))

            assertEquals(type, SyncState.UNSYNCED, row.syncState)
            assertEquals(type, false, row.isSputumCollected)
            assertNull(type, row.sputumCollectionDate)
        }
    }

    @Test
    fun aMergedRowWithoutTheMarkerIsSynced() {
        val row = TBDiagnosticsCache(benId = benId, syncState = SyncState.UNSYNCED)
        listOf(
            row.copy(isSputumCollected = false, reasonForDenialSputum = "Patient refused"),
            row.copy(isSputumCollected = false, sputumCollectionDate = 1789324200000L),
            row.copy(isSputumCollected = true),
            row
        ).forEach { assertEquals(it.copy(syncState = SyncState.SYNCED), mergedDiagnosticsRow(it)) }
    }

    // ── MTB and RIF on one order ─────────────────────────────────────────────

    @Test
    fun mtbPositiveWithoutRifKeepsTheOrderOpenForRif() { // M2 after the manual entry
        val row = merge(null, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive"))
        assertEquals(OrderStatus.PENDING.name, row.trueNatOrderStatus)
        assertEquals("TB Positive", row.naatResult)
        assertEquals(true, row.isTBConfirmed)
        assertEquals("ext-mtb", row.rifOrderId)
        assertEquals(OrderStatus.PENDING.name, row.rifOrderStatus)
        assertNull(row.trueNatRifResult)
    }

    @Test
    fun rifResultComesFromTheSameOrder() { // M2 after the poll, M6
        val row = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive", rif = "DR TB"))
        assertEquals(OrderStatus.COMPLETED.name, row.trueNatOrderStatus)
        assertEquals("DR TB", row.trueNatRifResult)
        assertEquals(OrderStatus.COMPLETED.name, row.rifOrderStatus)
        assertEquals("ext-mtb", row.rifOrderId)
        assertEquals(true, row.isDrTbConfirmed)
    }

    @Test
    fun vendorNegativeReplacingAManualPositiveClearsRif() {
        val manualPositive = merge(null, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive"))
        val row = merge(manualPositive, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Negative"))
        assertEquals("TB Negative", row.naatResult)
        assertEquals(false, row.isTBConfirmed)
        assertNull(row.rifOrderStatus)
        assertNull(row.rifOrderId)
        assertNull(row.trueNatRifResult)
        assertEquals(false, row.isDrTbConfirmed)
    }

    @Test
    fun vendorPositiveReplacingAManualNegativeAddsRif() { // M3
        val manualNegative = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Negative"))
        val row = merge(manualNegative, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive", rif = "Non DR TB"))
        assertEquals("TB Positive", row.naatResult)
        assertEquals("Non DR TB", row.trueNatRifResult)
        assertEquals(false, row.isDrTbConfirmed)
    }

    @Test
    fun vendorRifReplacesTheManualRif() { // M4
        val manual = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive", rif = "Non DR TB"))
        val row = merge(manual, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive", rif = "DR TB"))
        assertEquals("DR TB", row.trueNatRifResult)
        assertEquals(true, row.isDrTbConfirmed)
    }

    @Test
    fun mtbClosedBeforeAnyResult() { // C1
        val row = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", reasonToCloseMTB = "Other: Patient refused sputum collection"))
        assertEquals(OrderStatus.CLOSED.name, row.trueNatOrderStatus)
        assertNull(row.naatResult)
        assertEquals(false, row.isNaatConducted)
        assertEquals("Other", row.reasonNotConductedNaat)
        assertEquals("Patient refused sputum collection", row.reasonNotConductedNaatOther)
        assertNull(row.rifOrderStatus)
    }

    @Test
    fun rifClosedKeepsTheMtbResult() { // C3
        val row = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", mtb = "TB Positive", reasonToCloseMDRRIF = "Sample insufficient for MDR RIF"))
        assertEquals("TB Positive", row.naatResult)
        assertEquals(OrderStatus.CLOSED.name, row.rifOrderStatus)
        assertEquals("Sample insufficient for MDR RIF", row.reasonNotConductedRif)
        assertNull(row.trueNatRifResult)
    }

    @Test
    fun aManualResultStillWaitingToSyncIsNotOverwritten() {
        val local = TBDiagnosticsCache(
            benId = benId, trueNatOrderId = "ext-mtb", trueNatOrderStatus = OrderStatus.PENDING.name,
            naatResult = "TB Positive", trueNatManualResultPendingSync = true
        )
        val row = merge(local, "SPUTUM_TRUENAT", mtbOrder("PENDING"))
        assertEquals("TB Positive", row.naatResult)
        assertEquals(true, row.trueNatManualResultPendingSync)
    }

    // An older server: the MTB order comes in the flat shape and RIF on its own MDR_RIF order.
    @Test
    fun aLegacyRifOrderFillsRifOfALegacyMtbOrder() {
        val mtbPositive = merge(null, "SPUTUM_TRUENAT",
            OrderResultData(externalOrderId = "ext-mtb", orderType = "MTB", status = "COMPLETED", resultSummary = "MTB detected"))
        val legacy = OrderResultData(externalOrderId = "ext-rif", orderType = "MDR_RIF", status = "COMPLETED", resultSummary = "Rif Resistance Detected")
        val withLegacy = merge(mtbPositive, "MDR_RIF", legacy)
        assertEquals("DR TB", withLegacy.trueNatRifResult)

        val ownRif = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive", rif = "Non DR TB"))
        assertEquals("Non DR TB", merge(ownRif, "MDR_RIF", legacy).trueNatRifResult)
    }
    @Test
    fun aLegacyRifOrderNeverFillsANewMtbOrderWaitingForItsRif() {
        val waiting = merge(null, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive", id = "ext-new"))
        assertEquals("ext-new", waiting.rifOrderId)
        val legacy = OrderResultData(externalOrderId = "ext-old-rif", orderType = "MDR_RIF", status = "COMPLETED", resultSummary = "Rif Resistance Detected")
        val after = merge(waiting, "MDR_RIF", legacy)
        assertNull(after.trueNatRifResult)
        assertEquals("ext-new", after.rifOrderId)
        assertEquals(OrderStatus.PENDING.name, after.rifOrderStatus)
    }

    // An MTB Positive the machine then reports as Error-2 no longer confirms TB on
    // TB_DIAGNOSTICS either (isKnownTbCase reads these flags).
    @Test
    fun error2AfterMtbPositiveClearsTheConfirmation() {
        val positive = merge(null, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive"))
        assertEquals(true, positive.isTBConfirmed)
        val invalid = merge(positive, "SPUTUM_TRUENAT", mtbOrder("INVALID", mtb = "Error-2"))
        assertNull(invalid.naatResult)
        assertEquals(false, invalid.isTBConfirmed)
        assertEquals(false, invalid.isConfirmed)
    }

    @Test
    fun aPositiveLiquidCultureStillConfirmsWithoutAnMtbResult() {
        val positive = merge(null, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive"))
            .copy(liquidCultureResult = "Positive")
        val invalid = merge(positive, "SPUTUM_TRUENAT", mtbOrder("INVALID", mtb = "Error-2"))
        assertEquals(true, invalid.isTBConfirmed)
    }

    // The form save takes results, statuses and the RIF close reason from the stored row,
    // and derives confirmation from the final values.
    @Test
    fun formSaveKeepsRepositoryOwnedFieldsFromTheStoredRow() {
        val stored = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", mtb = "TB Positive", reasonToCloseMDRRIF = "Patient refused"))
        assertEquals("Patient refused", stored.reasonNotConductedRif)
        // The form, with RIF not open for entry, mapped the RIF reason away and holds a stale result.
        val form = stored.copy(reasonNotConductedRif = null, naatResult = "TB Negative", trueNatOrderStatus = "PENDING")
        val saved = local.formRowOverStored(form, stored)
        assertEquals("Patient refused", saved.reasonNotConductedRif)
        assertEquals("TB Positive", saved.naatResult)
        assertEquals(OrderStatus.CLOSED.name, saved.trueNatOrderStatus)
        assertEquals(true, saved.isTBConfirmed)
    }

    @Test
    fun formSaveConfirmsTbOnAPositiveLiquidCultureItEntered() {
        val stored = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Negative"))
        assertEquals(false, stored.isTBConfirmed)
        val form = stored.copy(isLiquidCultureConducted = true, liquidCultureResult = "Positive", isTBConfirmed = true, isConfirmed = true)
        val saved = local.formRowOverStored(form, stored)
        assertEquals("Positive", saved.liquidCultureResult)
        assertEquals(true, saved.isTBConfirmed)
        assertEquals(true, saved.isConfirmed)
    }

    @Test
    fun olderServerFlatShapeStillReadsTheMtbResult() {
        val row = merge(null, "SPUTUM_TRUENAT",
            OrderResultData(externalOrderId = "ext-1", orderType = "MTB", status = "COMPLETED", resultSummary = "MTB detected"))
        assertEquals("TB Positive", row.naatResult)
        assertEquals(true, row.isTBConfirmed)
    }

    @Test
    fun suspectedDropsRifOnceTheServerSaysMtbNegative() {
        val positive = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive", rif = "DR TB"))
        val suspected = suspectedFromDiagnostics(null, benId, positive)!!
        assertEquals("DR TB", suspected.mdrRifResult)
        val negative = merge(positive, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Negative"))
        val updated = suspectedFromDiagnostics(suspected.copy(syncState = SyncState.SYNCED), benId, negative)!!
        assertEquals("TB Negative", updated.sputumTestResult)
        assertNull(updated.mdrRifResult)
        assertEquals(false, updated.isDRTBConfirmed)
    }

    // A manual MTB Detected later reported as Error-2 must not leave TB_SUSPECTED "TB confirmed".
    @Test
    fun suspectedDropsMtbResultWhenTheMachineReportsError2() {
        val positive = merge(null, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive"))
        val suspected = suspectedFromDiagnostics(null, benId, positive)!!
        assertEquals(true, suspected.isTBConfirmed)
        val invalid = merge(positive, "SPUTUM_TRUENAT", mtbOrder("INVALID", mtb = "Error-2"))
        assertNull(invalid.naatResult)
        val updated = suspectedFromDiagnostics(suspected.copy(syncState = SyncState.SYNCED), benId, invalid)!!
        assertNull(updated.sputumTestResult)
        assertNull(updated.naatResult)
        assertEquals(false, updated.isTBConfirmed)
        assertNull(updated.mdrRifResult)
    }

    // A new MTB order (Create New Order) is a new test: until its result arrives the beneficiary
    // is not TB confirmed and the earlier MTB / RIF results go.
    @Test
    fun suspectedDropsEarlierResultsWhileANewOrderWaitsForItsResult() {
        val earlier = merge(null, "SPUTUM_TRUENAT",
            mtbOrderWithRifStatus("CLOSED", mtb = "TB Positive", rif = "Invalid/Error", rifStatus = "CLOSED"))
        val existing = suspectedFromDiagnostics(null, benId, earlier)!!.copy(syncState = SyncState.SYNCED)
        assertEquals("TB Positive", existing.sputumTestResult)
        assertEquals("Invalid/Error", existing.mdrRifResult)

        val newOrder = merge(earlier, "SPUTUM_TRUENAT", mtbOrder("PENDING", id = "ext-new"))
        assertEquals(false, newOrder.isTBConfirmed)
        val updated = suspectedFromDiagnostics(existing, benId, newOrder)!!
        assertNull(updated.sputumTestResult)
        assertNull(updated.naatResult)
        assertNull(updated.mdrRifResult)
        assertEquals(false, updated.isTBConfirmed)
    }

    // RIF Invalid/Error, Create New Order, MTB Detected on the new order: TB_SUSPECTED must not
    // keep the earlier order's RIF "Invalid/Error" while the new RIF is pending.
    @Test
    fun suspectedDropsAnEarlierRifResultWhileTheNewOrderWaitsForItsRif() {
        val earlier = merge(null, "SPUTUM_TRUENAT",
            mtbOrderWithRifStatus("CLOSED", mtb = "TB Positive", rif = "Invalid/Error", rifStatus = "CLOSED"))
        val existing = suspectedFromDiagnostics(null, benId, earlier)!!.copy(syncState = SyncState.SYNCED)
        assertEquals("Invalid/Error", existing.mdrRifResult)

        val newOrderMtbPositive = merge(earlier, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive", id = "ext-new"))
        assertEquals("ext-new", newOrderMtbPositive.rifOrderId)
        val updated = suspectedFromDiagnostics(existing, benId, newOrderMtbPositive)!!
        assertEquals("TB Positive", updated.sputumTestResult)
        assertNull(updated.mdrRifResult)
        assertEquals(false, updated.isDRTBConfirmed)
        assertEquals(true, updated.isTBConfirmed)
    }

    // Without any MTB order the diagnostics row says nothing about MTB, so the stored value stays.
    @Test
    fun suspectedKeepsItsMtbResultWhenThereIsNoMtbOrder() {
        val withResult = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Positive"))
        val existing = suspectedFromDiagnostics(null, benId, withResult)!!.copy(syncState = SyncState.SYNCED)
        val noMtbOrder = merge(null, "XRAY_CHEST", result("PENDING"))
        val updated = suspectedFromDiagnostics(existing, benId, noMtbOrder) ?: existing
        assertEquals("TB Positive", updated.sputumTestResult)
        assertEquals(true, updated.isTBConfirmed)
    }

    // MTB Negative with a positive liquid culture confirms TB_SUSPECTED, as on TB_DIAGNOSTICS.
    @Test
    fun suspectedIsConfirmedByAPositiveLiquidCulture() {
        val negative = merge(null, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Negative"))
        val existing = suspectedFromDiagnostics(null, benId, negative)!!.copy(syncState = SyncState.SYNCED)
        assertEquals(false, existing.isTBConfirmed)
        val withCulture = negative.copy(isLiquidCultureConducted = true, liquidCultureResult = "Positive")
        val updated = suspectedFromDiagnostics(existing, benId, withCulture)!!
        assertEquals("TB Negative", updated.sputumTestResult)
        assertEquals(true, updated.isTBConfirmed)
        assertEquals(true, updated.isConfirmed)
    }

    // After RIF Not Conducted and Create New Order, the previous "RIF not conducted" reason
    // must not stay on TB_SUSPECTED while the new order waits for RIF.
    @Test
    fun suspectedDropsTheRifReasonOfAPreviousOrder() {
        val closed = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", mtb = "TB Positive", reasonToCloseMDRRIF = "Sample rejected", id = "ext-old"))
        val suspected = suspectedFromDiagnostics(null, benId, closed)!!.copy(syncState = SyncState.SYNCED)
        assertEquals("Sample rejected", suspected.reasonForRefusalMDRRIF)

        val newOrderWaitingForRif = merge(closed, "SPUTUM_TRUENAT", mtbOrder("PENDING", mtb = "TB Positive", id = "ext-new"))
        assertNull(newOrderWaitingForRif.reasonNotConductedRif)
        val updated = suspectedFromDiagnostics(suspected, benId, newOrderWaitingForRif)!!
        assertNull(updated.reasonForRefusalMDRRIF)
    }

    // After MTB Not Conducted and Create New Order, the old reason must not stay on TB_SUSPECTED.
    @Test
    fun suspectedDropsTheMtbReasonOfAPreviousOrder() {
        val closed = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", reasonToCloseMTB = "Cartridge unavailable", id = "ext-old"))
        val suspected = suspectedFromDiagnostics(null, benId, closed)!!.copy(syncState = SyncState.SYNCED)
        assertEquals("Cartridge unavailable", suspected.reasonForRefusalMTB)

        // A new order through the feed (e.g. raised by the server): the merge itself drops the reason.
        val newOrder = merge(closed, "SPUTUM_TRUENAT", mtbOrder("PENDING", id = "ext-new"))
        assertNull(newOrder.reasonNotConductedNaat)
        val updated = suspectedFromDiagnostics(suspected, benId, newOrder)!!
        assertNull(updated.reasonForRefusalMTB)
    }

    // ── Sputum fields of the tb/suspected/saveAll body, on the rows createOrder leaves behind ──

    private fun openMtbOrder(id: String) = TBDiagnosticsCache(
        benId = benId, trueNatOrderId = id, trueNatOrderStatus = OrderStatus.PENDING.name,
        isReferredForSputum = true, isNaatConducted = true, sputumSubmittedAt = "TB Screening Camp"
    )

    private val closedNotCollected = openMtbOrder("ext-old").copy(
        trueNatOrderStatus = OrderStatus.CLOSED.name, isNaatConducted = false, sputumSubmittedAt = null,
        isSputumCollected = false, reasonForDenialSputum = "Patient refused"
    )

    /** TB_SUSPECTED after "sputum not collected", already uploaded. */
    private fun suspectedNotCollected() =
        suspectedFromDiagnostics(null, benId, closedNotCollected)!!.copy(syncState = SyncState.SYNCED).also {
            assertEquals(false, it.isSputumCollected)
            assertNull(it.sputumSubmittedAt)
            assertEquals("Patient refused", it.reasonForRefusalSputum)
        }

    @Test
    fun suspectedBodyOfAFirstOrderSaysCollectedWithoutARefusal() {
        val body = suspectedFromDiagnostics(null, benId, openMtbOrder("ext-1"))!!.toDTO()

        assertEquals(true, body.isSputumCollected)
        assertEquals("TB Screening Camp", body.sputumSubmittedAt)
        assertNull(body.reasonForRefusalSputum)
    }

    @Test
    fun suspectedBodyOfANewOrderDropsTheOldSputumRefusal() {
        // createOrder's marker for "no sample yet" must not reach this body.
        val newOrder = openMtbOrder("ext-new").copy(isSputumCollected = false)

        val updated = suspectedFromDiagnostics(suspectedNotCollected(), benId, newOrder)!!

        assertEquals(SyncState.UNSYNCED, updated.syncState)
        val body = updated.toDTO()
        assertEquals(true, body.isSputumCollected)
        assertEquals("TB Screening Camp", body.sputumSubmittedAt)
        assertNull(body.reasonForRefusalSputum)
        // Nothing further to upload for the same row.
        assertNull(suspectedFromDiagnostics(updated.copy(syncState = SyncState.SYNCED), benId, newOrder))
    }

    @Test
    fun suspectedKeepsTheSputumRefusalOnlyWithoutAnOpenOrderOrAResult() {
        // The diagnostics row no longer carries the reason itself.
        val closed = closedNotCollected.copy(reasonForDenialSputum = null)
        fun reasonAfter(diag: TBDiagnosticsCache): String? {
            val suspected = suspectedNotCollected()
            return (suspectedFromDiagnostics(suspected, benId, diag) ?: suspected).reasonForRefusalSputum
        }

        assertEquals("Patient refused", reasonAfter(closed))
        assertEquals("Patient refused", reasonAfter(closed.copy(trueNatOrderId = null, trueNatOrderStatus = null)))
        assertNull(reasonAfter(closed.copy(naatResult = "TB Positive")))
        assertNull(reasonAfter(closed.copy(trueNatOrderStatus = OrderStatus.COMPLETED.name, naatResult = "TB Negative")))
    }

    @Test
    fun anXrayOrderLeavesTheSuspectedSputumFieldsAlone() {
        val suspected = suspectedNotCollected()

        val updated = suspectedFromDiagnostics(suspected, benId, merge(null, "XRAY_CHEST", result("PENDING")))!!

        assertEquals(true, updated.isChestXRayDone)
        assertEquals(suspected.isSputumCollected, updated.isSputumCollected)
        assertEquals(suspected.sputumSubmittedAt, updated.sputumSubmittedAt)
        assertEquals(suspected.reasonForRefusalSputum, updated.reasonForRefusalSputum)
    }

    // After X-ray Not Conducted and Create New X-Ray Order, the old reason must not stay on
    // TB_SUSPECTED while the new X-ray order is pending.
    @Test
    fun suspectedDropsTheXrayReasonOfAPreviousOrder() {
        val closed = merge(null, "XRAY_CHEST", OrderResultData(
            externalOrderId = "ext-x-old", orderType = "XRAY_CHEST", status = "CLOSED", results = emptyList(),
            reasonToCloseXray = "Other: Film jammed"))
        val suspected = suspectedFromDiagnostics(null, benId, closed)!!.copy(syncState = SyncState.SYNCED)
        assertEquals("Other", suspected.reasonForRefusalXray)

        val newOrder = merge(closed, "XRAY_CHEST", result("PENDING", id = "ext-x-new"))
        assertNull(newOrder.reasonNotConductedChestXray)
        val updated = suspectedFromDiagnostics(suspected, benId, newOrder)!!
        assertNull(updated.reasonForRefusalXray)
    }

    // A result on the same X-ray order replaces its "not conducted" reason.
    @Test
    fun anXrayResultClearsTheNotConductedReasonOfTheSameOrder() {
        val closed = merge(null, "XRAY_CHEST", OrderResultData(
            externalOrderId = "ext-x", orderType = "XRAY_CHEST", status = "CLOSED", results = emptyList(),
            reasonToCloseXray = "Power issue"))
        val withResult = merge(closed, "XRAY_CHEST", OrderResultData(
            externalOrderId = "ext-x", orderType = "XRAY_CHEST", status = "COMPLETED",
            results = listOf(DiagnosticResultEntry(resultType = "XRAY_CHEST", providerStatus = "COMPLETED", resultSummary = "Normal"))))
        assertEquals("Normal", withResult.chestXRayResult)
        assertNull(withResult.reasonNotConductedChestXray)
        val suspected = suspectedFromDiagnostics(null, benId, withResult)!!
        assertNull(suspected.reasonForRefusalXray)
    }

    // General form (referralType 0): with RIF read-only the form holds no RIF reason, so the
    // stored ones stay; its own X-ray / MTB results are kept.
    @Test
    fun generalFormSaveKeepsStoredRifReasons() {
        val stored = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", mtb = "TB Positive", reasonToCloseMDRRIF = "Other: Cartridge expired"))
        assertEquals("Other", stored.reasonNotConductedRif)
        assertEquals("Cartridge expired", stored.reasonNotConductedRifOther)
        val form = stored.copy(reasonNotConductedRif = null, reasonNotConductedRifOther = null, chestXRayResult = "Normal")
        val saved = local.withStoredRifReasons(form, stored)
        assertEquals("Other", saved.reasonNotConductedRif)
        assertEquals("Cartridge expired", saved.reasonNotConductedRifOther)
        assertEquals("Normal", saved.chestXRayResult)
        assertEquals("TB Positive", saved.naatResult)
    }

    // The form save keeps the MTB / X-ray close reasons written by the feed while the form was open.
    @Test
    fun formSaveKeepsStoredMtbAndXrayCloseReasons() {
        val stored = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", reasonToCloseMTB = "Other: Sample leaked"))
            .copy(reasonNotConductedChestXray = "Power issue")
        val form = stored.copy(reasonNotConductedNaat = null, reasonNotConductedNaatOther = null, reasonNotConductedChestXray = null)
        val saved = local.formRowOverStored(form, stored)
        assertEquals("Other", saved.reasonNotConductedNaat)
        assertEquals("Sample leaked", saved.reasonNotConductedNaatOther)
        assertEquals("Power issue", saved.reasonNotConductedChestXray)
    }

    @Test
    fun suspectedKeepsTheRifReasonWhileTheRifTestIsClosed() {
        val closed = merge(null, "SPUTUM_TRUENAT",
            mtbOrder("CLOSED", mtb = "TB Positive", reasonToCloseMDRRIF = "Sample rejected"))
        val suspected = suspectedFromDiagnostics(null, benId, closed)!!.copy(syncState = SyncState.SYNCED)
        // A later save of the same closed order (reason not carried on this copy) keeps it.
        val updated = suspectedFromDiagnostics(suspected, benId, closed.copy(reasonNotConductedRif = null))
            ?: suspected
        assertEquals("Sample rejected", updated.reasonForRefusalMDRRIF)
    }

    private fun mtbOrderWithRifStatus(status: String, mtb: String, rif: String?, rifStatus: String) = OrderResultData(
        externalOrderId = "ext-mtb", orderType = "MTB", status = status,
        results = listOfNotNull(
            DiagnosticResultEntry(resultType = "MTB", providerStatus = "COMPLETED", resultSummary = mtb),
            DiagnosticResultEntry(resultType = "MDR_RIF", providerStatus = rifStatus, resultSummary = rif)
        )
    )

    @Test
    fun invalidMtbRunIsNotStoredAsAResult() { // v4 T1
        val row = merge(null, "SPUTUM_TRUENAT", mtbOrder("INVALID", mtb = "Error-2"))
        assertEquals(OrderStatus.INVALID.name, row.trueNatOrderStatus)
        assertNull(row.naatResult)
        assertNull(row.rifOrderStatus)
        val retested = merge(row, "SPUTUM_TRUENAT", mtbOrder("COMPLETED", mtb = "TB Negative")) // T2
        assertEquals("TB Negative", retested.naatResult)
        assertEquals(OrderStatus.COMPLETED.name, retested.trueNatOrderStatus)
    }

    @Test
    fun invalidRifRunWaitsForTheRetest() { // v4 T3
        val row = merge(null, "SPUTUM_TRUENAT", mtbOrderWithRifStatus("INVALID", "TB Positive", "Error-2", "INVALID"))
        assertEquals("TB Positive", row.naatResult)
        assertNull(row.trueNatRifResult)
        assertEquals(OrderStatus.INVALID.name, row.rifOrderStatus)
    }

    @Test
    fun manualRifInvalidClosesRif() {
        val row = merge(null, "SPUTUM_TRUENAT", mtbOrderWithRifStatus("CLOSED", "TB Positive", "Invalid/Error", "CLOSED"))
        assertEquals(OrderStatus.CLOSED.name, row.trueNatOrderStatus)
        assertEquals(OrderStatus.CLOSED.name, row.rifOrderStatus)
        assertEquals("Invalid/Error", row.trueNatRifResult)
        assertEquals(false, row.isDrTbConfirmed)
    }

    @Test
    fun failedRifKeepsMtbAndMarksRifFailed() {
        val row = merge(null, "SPUTUM_TRUENAT", mtbOrderWithRifStatus("FAILED", "TB Positive", null, "FAILED"))
        assertEquals("TB Positive", row.naatResult)
        assertEquals(OrderStatus.FAILED.name, row.trueNatOrderStatus)
        assertEquals(OrderStatus.FAILED.name, row.rifOrderStatus)
    }

    @Test
    fun suspectedRowIsCreatedOnceThenLeftAlone() {
        val diag = merge(null, "XRAY_CHEST", result("PENDING")).copy(syncState = SyncState.SYNCED)
        val created = suspectedFromDiagnostics(null, benId, diag)
        assertNotNull(created)
        assertEquals(SyncState.UNSYNCED, created!!.syncState)
        assertEquals(true, created.isChestXRayDone)
        assertNull(suspectedFromDiagnostics(created.copy(syncState = SyncState.SYNCED), benId, diag))
    }

    // ── Server row id: an older order's late feed row must not replace a newer order ─────────

    @Test
    fun feedRowIdIsStoredWithTheOrder() {
        val merged = OrderResultMerger.mergeOrderResult(
            null, benId, "XRAY_CHEST", result("PENDING", id = "ext-9"), "PENDING", serverRowId = 9L
        )
        assertEquals(9L, merged.xrayOrderServerId)
        val mtb = OrderResultMerger.mergeOrderResult(
            null, benId, "SPUTUM_TRUENAT", mtbOrder("PENDING"), "PENDING", serverRowId = 12L
        )
        assertEquals(12L, mtb.trueNatOrderServerId)
    }

    @Test
    fun aFeedRowForAnOlderOrderIsRecognised() {
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-new", xrayOrderServerId = 20L,
            trueNatOrderId = "mtb-new", trueNatOrderServerId = 30L)
        assertTrue(OrderResultMerger.isOlderThanStoredOrder(stored, "XRAY_CHEST", 19L))
        assertFalse(OrderResultMerger.isOlderThanStoredOrder(stored, "XRAY_CHEST", 20L))
        assertFalse(OrderResultMerger.isOlderThanStoredOrder(stored, "XRAY_CHEST", 21L))
        assertTrue(OrderResultMerger.isOlderThanStoredOrder(stored, "SPUTUM_TRUENAT", 29L))
        // Unknown on either side: applied as before.
        assertFalse(OrderResultMerger.isOlderThanStoredOrder(stored, "XRAY_CHEST", null))
        assertFalse(OrderResultMerger.isOlderThanStoredOrder(stored.copy(xrayOrderServerId = null), "XRAY_CHEST", 1L))
        assertFalse(OrderResultMerger.isOlderThanStoredOrder(null, "XRAY_CHEST", 1L))
        assertFalse(OrderResultMerger.isOlderThanStoredOrder(stored, "MDR_RIF", 1L))
    }

    @Test
    fun aResponseWithoutRowIdKeepsItForTheSameOrderAndDropsItForAnother() {
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-1", xrayOrderStatus = "PENDING", xrayOrderServerId = 5L)
        assertEquals(5L, merge(stored, "XRAY_CHEST", result("COMPLETED", "Normal", id = "ext-1")).xrayOrderServerId)
        assertNull(merge(stored, "XRAY_CHEST", result("PENDING", id = "ext-2")).xrayOrderServerId)
    }

    @Test
    fun aFeedRowForANewerOrderIsRecognised() {
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-1", xrayOrderServerId = 20L)
        assertTrue(OrderResultMerger.isNewerThanStoredOrder(stored, "XRAY_CHEST", 21L))
        assertFalse(OrderResultMerger.isNewerThanStoredOrder(stored, "XRAY_CHEST", 20L))
        assertFalse(OrderResultMerger.isNewerThanStoredOrder(stored, "XRAY_CHEST", null))
        assertFalse(OrderResultMerger.isNewerThanStoredOrder(stored.copy(xrayOrderServerId = null), "XRAY_CHEST", 21L))
    }

    @Test
    fun aNewXrayOrderWithoutResultsDropsThePreviousResult() {
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-1", xrayOrderStatus = "COMPLETED",
            chestXRayResult = "Normal", isChestXRayDone = true)
        val merged = merge(stored, "XRAY_CHEST", result("PENDING", id = "ext-2"))
        assertEquals("ext-2", merged.xrayOrderId)
        assertNull(merged.chestXRayResult)
        // The same order with no results keeps what it had.
        assertEquals("Normal", merge(stored, "XRAY_CHEST", result("COMPLETED", id = "ext-1")).chestXRayResult)
    }

    @Test
    fun formSaveKeepsEachServerRowIdWithItsOrderId() {
        // The form still holds order A; a reorder has since stored order B.
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-b", xrayOrderServerId = 101L)
        val form = stored.copy(xrayOrderId = "ext-a", xrayOrderServerId = 100L)
        val saved = local.formRowOverStored(form, stored)
        assertEquals("ext-b", saved.xrayOrderId)
        assertEquals(101L, saved.xrayOrderServerId)
        // No stored order: the form's order and its row id are taken together.
        val fromForm = local.formRowOverStored(form, stored.copy(xrayOrderId = null, xrayOrderServerId = null))
        assertEquals("ext-a", fromForm.xrayOrderId)
        assertEquals(100L, fromForm.xrayOrderServerId)
    }

    @Test
    fun aNewCompletedXrayOrderWithoutResultsDropsThePreviousDoneFlag() {
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-1", xrayOrderStatus = "COMPLETED",
            chestXRayResult = "Normal", isChestXRayDone = true)
        val merged = merge(stored, "XRAY_CHEST", result("COMPLETED", id = "ext-2"))
        assertNull(merged.chestXRayResult)
        assertNull(merged.isChestXRayDone)
    }

    @Test
    fun aRowIdWithoutAnOrderIdIsNotStored() {
        val stored = TBDiagnosticsCache(benId = benId, xrayOrderId = "ext-1", xrayOrderServerId = 100L)
        val noOrderId = OrderResultData(externalOrderId = null, status = "PENDING")
        val merged = OrderResultMerger.mergeOrderResult(stored, benId, "XRAY_CHEST", noOrderId, "PENDING", serverRowId = 200L)
        assertEquals(100L, merged.xrayOrderServerId)
        val mtb = OrderResultMerger.mergeOrderResult(
            stored.copy(trueNatOrderId = "mtb-1", trueNatOrderServerId = 50L), benId, "SPUTUM_TRUENAT",
            noOrderId.copy(orderType = "MTB"), "PENDING", serverRowId = 300L
        )
        assertEquals(50L, mtb.trueNatOrderServerId)
    }
}
