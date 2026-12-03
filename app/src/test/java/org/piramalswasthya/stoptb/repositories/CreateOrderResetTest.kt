package org.piramalswasthya.stoptb.repositories

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.invocation.InvocationOnMock
import org.piramalswasthya.stoptb.configuration.tb.TbReferralRules
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.database.room.dao.BenDao
import org.piramalswasthya.stoptb.database.room.dao.TBDao
import org.piramalswasthya.stoptb.database.room.dao.VitalDao
import org.piramalswasthya.stoptb.model.VitalCache
import org.piramalswasthya.stoptb.repositories.tb.LIVE_ORDER_KEPT
import org.piramalswasthya.stoptb.repositories.tb.Reorder
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.model.BenRegCache
import org.piramalswasthya.stoptb.model.OrderPushedData
import org.piramalswasthya.stoptb.model.OrderPushedResponse
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.repositories.tb.BenIdLocks
import org.piramalswasthya.stoptb.repositories.tb.DeviceIntegrationRepo
import org.piramalswasthya.stoptb.repositories.tb.DiagnosticOrderRepo
import org.piramalswasthya.stoptb.repositories.tb.TbLocalRepo
import org.piramalswasthya.stoptb.repositories.tb.TbPushRepo
import org.piramalswasthya.stoptb.repositories.tb.declineToResendFor
import retrofit2.Response

/**
 * DiagnosticOrderRepo.createOrder writes the row a new order starts from.
 * The network and Room are mocked; the row passed to TBDao.saveTbDiagnostics is checked.
 *
 * Suspend DAO / API methods are answered by method name: a suspend call carries a Continuation
 * argument that ordinary argument matching cannot match, and the mockito-kotlin helpers that
 * handle it are inline functions this module's JVM 1.8 test target cannot use.
 */
class CreateOrderResetTest {

    private val benId = 288697198209L

    private val savedRows = mutableListOf<TBDiagnosticsCache>()

    /** A mock that answers [answers] by method name and gives defaults otherwise. */
    private fun <T> mockAnswering(type: Class<T>, answers: Map<String, (InvocationOnMock) -> Any?>): T =
        mock(type) { invocation ->
            answers[invocation.method.name]?.invoke(invocation)
                ?: Mockito.RETURNS_DEFAULTS.answer(invocation)
        }

    /** A repository whose hub is reachable, with a logged-in user, the beneficiary, [stored] and the server's answer. */
    private var pushCalls = 0
    private var resultFetches = 0
    private var lastPushRequest: org.piramalswasthya.stoptb.network.DiagnosticOrderPushRequest? = null

    private fun repoForOrderPush(
        stored: TBDiagnosticsCache,
        serverStatus: String,
        externalOrderId: String = "new-mtb",
        providerOrderId: String? = externalOrderId,
        serverRowId: Long? = null,
        pushFails: Boolean = false,
        pregnant: Boolean = false
    ): DiagnosticOrderRepo {
        val user = mock(User::class.java)
        Mockito.`when`(user.serviceMapId).thenReturn(1734)
        val ben = mock(BenRegCache::class.java)
        Mockito.`when`(ben.beneficiaryId).thenReturn(benId)
        Mockito.`when`(ben.firstName).thenReturn("MAC")
        Mockito.`when`(ben.lastName).thenReturn("PANDEY")

        val preferenceDao = mockAnswering(PreferenceDao::class.java, mapOf("getLoggedInUser" to { _ -> user }))
        val benDao = mockAnswering(BenDao::class.java, mapOf("getBen" to { _ -> ben }))
        val tbDao = mockAnswering(TBDao::class.java, mapOf(
            "getTbDiagnosticsByBenId" to { _ -> savedRows.lastOrNull() ?: stored },
            "saveTbDiagnostics" to { invocation ->
                savedRows.add(invocation.arguments[0] as TBDiagnosticsCache)
                1L
            }
        ))
        val api = mockAnswering(AmritApiService::class.java, mapOf(
            "fetchOrderResult" to { _ ->
                resultFetches++
                throw java.io.IOException("timeout")
            },
            "pushDiagnosticOrder" to { invocation ->
                pushCalls++
                lastPushRequest = invocation.arguments[0] as org.piramalswasthya.stoptb.network.DiagnosticOrderPushRequest
                if (pushFails) throw java.io.IOException("timeout")
                Response.success(
                    OrderPushedResponse(
                        statusCode = 200,
                        data = OrderPushedData(
                            externalOrderId = externalOrderId, providerOrderId = providerOrderId,
                            status = serverStatus, id = serverRowId
                        )
                    )
                )
            }
        ))
        val vitals = mock(VitalCache::class.java)
        Mockito.`when`(vitals.keyPopulationRiskFactors).thenReturn(if (pregnant) listOf(TbReferralRules.PREGNANCY) else null)
        val vitalDao = mockAnswering(VitalDao::class.java, mapOf("getVitals" to { _ -> vitals }))
        val context = mock(Context::class.java)
        Mockito.`when`(context.getString(Mockito.anyInt())).thenReturn("error")
        // createOrder lives in DiagnosticOrderRepo (split out of TBRepo).
        return DiagnosticOrderRepo(
            tbDao, benDao, preferenceDao, api, context,
            mock(TbLocalRepo::class.java), mock(TbPushRepo::class.java),
            DeviceIntegrationRepo(preferenceDao, api, mock(Context::class.java)), BenIdLocks(), vitalDao
        )
    }

    /** The previous order's "RIF not conducted" must not carry over to the new MTB order. */
    @Test
    fun newMtbOrderClearsThePreviousRifCloseReason() = runBlocking {
        val closed = TBDiagnosticsCache(benId = benId).copy(
            trueNatOrderId = "old-mtb", trueNatOrderStatus = OrderStatus.CLOSED.name, naatResult = "TB Positive",
            rifOrderId = "old-mtb", rifOrderStatus = OrderStatus.CLOSED.name,
            reasonNotConductedRif = "Other", reasonNotConductedRifOther = "Machine down",
            trueNatManualResultPendingSync = true, rifManualResultPendingSync = true,
            syncState = SyncState.SYNCED
        )
        val repo = repoForOrderPush(closed, serverStatus = "PENDING")

        val response = repo.createOrder(benId, "SPUTUM_TRUENAT")

        assertTrue(response is NetworkResponse.Success)
        val row = savedRows.first()
        assertEquals("new-mtb", row.trueNatOrderId)
        assertEquals(OrderStatus.PENDING.name, row.trueNatOrderStatus)
        assertNull(row.naatResult)
        assertNull(row.rifOrderId)
        assertNull(row.rifOrderStatus)
        assertNull(row.reasonNotConductedRif)
        assertNull(row.reasonNotConductedRifOther)
        // The old order's pending results must not be replayed onto the new order.
        assertEquals(false, row.trueNatManualResultPendingSync)
        assertEquals(false, row.rifManualResultPendingSync)
        // A new order is a new test, not TB confirmed until its result.
        assertEquals(false, row.isTBConfirmed)
        assertEquals(false, row.isConfirmed)
    }

    @Test
    fun newMtbOrderStaysConfirmedOnAPositiveLiquidCulture() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(
            trueNatOrderId = "old-mtb", trueNatOrderStatus = OrderStatus.CLOSED.name, naatResult = "TB Positive",
            liquidCultureResult = "Positive", isTBConfirmed = true, isConfirmed = true
        )
        val repo = repoForOrderPush(stored, serverStatus = "PENDING")

        repo.createOrder(benId, "SPUTUM_TRUENAT")

        assertEquals(true, savedRows.first().isTBConfirmed)
    }

    /** A declined sputum referral is stored CLOSED and not done, not as a pending test. */
    @Test
    fun declinedSputumReferralIsStoredClosedAndNotConducted() = runBlocking {
        val repo = repoForOrderPush(TBDiagnosticsCache(benId = benId), serverStatus = "CLOSED")

        val response = repo.createOrder(benId, "SPUTUM_TRUENAT", reasonForRefusal = "Patient refused")

        assertTrue(response is NetworkResponse.Success)
        val row = savedRows.first()
        assertEquals(OrderStatus.CLOSED.name, row.trueNatOrderStatus)
        assertEquals(false, row.isNaatConducted)
        assertEquals(false, row.isReferredForSputum)
    }

    /** The id the feed and order/result use is stored, not the vendor's. */
    @Test
    fun orderIsStoredUnderItsExternalOrderIdWithItsServerRowId() = runBlocking {
        val repo = repoForOrderPush(
            TBDiagnosticsCache(benId = benId), serverStatus = "PENDING",
            externalOrderId = "ext-77", providerOrderId = "vendor-77", serverRowId = 77L
        )

        repo.createOrder(benId, "XRAY_CHEST")

        val row = savedRows.first()
        assertEquals("ext-77", row.xrayOrderId)
        assertEquals(77L, row.xrayOrderServerId)
    }

    /** A retry that gets back the same order (its first answer was lost) keeps its result. */
    @Test
    fun retryReturningTheSameCompletedOrderKeepsItsResult() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(
            trueNatOrderId = "mtb-1", trueNatOrderStatus = OrderStatus.FAILED.name,
            naatResult = "TB Positive", isTBConfirmed = true, isConfirmed = true
        )
        val repo = repoForOrderPush(stored, serverStatus = "COMPLETED", externalOrderId = "mtb-1")

        repo.createOrder(benId, "SPUTUM_TRUENAT")

        val row = savedRows.first()
        assertEquals("mtb-1", row.trueNatOrderId)
        assertEquals(OrderStatus.COMPLETED.name, row.trueNatOrderStatus)
        assertEquals("TB Positive", row.naatResult)
        assertEquals(true, row.isTBConfirmed)
    }

    /** The server's own status is kept: an order waiting for manual entry is not PENDING. */
    @Test
    fun manualEntryOrderIsNotStoredAsPending() = runBlocking {
        val repo = repoForOrderPush(TBDiagnosticsCache(benId = benId), serverStatus = "MANUAL_ENTRY")

        repo.createOrder(benId, "XRAY_CHEST")

        assertEquals(OrderStatus.MANUAL_ENTRY.name, savedRows.first().xrayOrderStatus)
    }

    /** A decline whose push failed stays a decline, so Retry cannot order the test. */
    @Test
    fun failedDeclineIsKeptAsDeclinedWithItsReason() = runBlocking {
        val repo = repoForOrderPush(TBDiagnosticsCache(benId = benId), serverStatus = "CLOSED", pushFails = true)

        val response = repo.createOrder(benId, "XRAY_CHEST", reasonForRefusal = "Other: Travelling")

        assertTrue(response is NetworkResponse.Error)
        val row = savedRows.last()
        assertEquals(OrderStatus.FAILED.name, row.xrayOrderStatus)
        assertEquals(false, row.isReferredForDigitalChestXray)
        assertEquals("Other", row.reasonForDenialChestXray)
        assertEquals("Travelling", row.reasonForDenialChestXrayOther)
        assertEquals("Other: Travelling", row.declineToResendFor("XRAY_CHEST"))
    }

    /** Retry skips the push when another push already created a live order. */
    @Test
    fun retrySkipsThePushWhenALiveOrderExists() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(xrayOrderId = "ext-1", xrayOrderStatus = OrderStatus.PENDING.name)
        val repo = repoForOrderPush(stored, serverStatus = "PENDING")

        val response = repo.createOrder(benId, "XRAY_CHEST", onlyIfNoLiveOrder = true)

        assertTrue(response is NetworkResponse.Success)
        // Told apart from a created order, so Retry doesn't say "New order created".
        assertEquals(org.piramalswasthya.stoptb.repositories.tb.LIVE_ORDER_KEPT, response.data)
        assertEquals(0, pushCalls)
        assertTrue(savedRows.isEmpty())
    }

    @Test
    fun retryPushesWhenTheOrderFailed() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(xrayOrderId = "ext-1", xrayOrderStatus = OrderStatus.FAILED.name)
        val repo = repoForOrderPush(stored, serverStatus = "PENDING", externalOrderId = "ext-2")

        repo.createOrder(benId, "XRAY_CHEST", onlyIfNoLiveOrder = true)

        assertEquals(1, pushCalls)
        assertEquals("ext-2", savedRows.first().xrayOrderId)
        assertEquals(null, lastPushRequest?.reasonToCloseXray)
    }

    /** A different, already finished order starts clean: the old order's result is not shown under it. */
    @Test
    fun differentCompletedOrderDoesNotKeepTheOldResult() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(
            trueNatOrderId = "mtb-old", trueNatOrderStatus = OrderStatus.FAILED.name, naatResult = "TB Positive"
        )
        val repo = repoForOrderPush(stored, serverStatus = "COMPLETED", externalOrderId = "mtb-new")

        repo.createOrder(benId, "SPUTUM_TRUENAT")

        val row = savedRows.first()
        assertEquals("mtb-new", row.trueNatOrderId)
        assertNull(row.naatResult)
    }

    /** A decline the server answers with a FAILED order stays a decline with its reason, not a referral. */
    @Test
    fun declineAnsweredFailedIsKeptAsDeclined() = runBlocking {
        val repo = repoForOrderPush(TBDiagnosticsCache(benId = benId), serverStatus = "FAILED")

        repo.createOrder(benId, "XRAY_CHEST", reasonForRefusal = "Other: Travelling")

        val row = savedRows.last()
        assertEquals(OrderStatus.FAILED.name, row.xrayOrderStatus)
        assertEquals(false, row.isReferredForDigitalChestXray)
        assertEquals("Other: Travelling", row.declineToResendFor("XRAY_CHEST"))
    }

    /** A late PENDING reply for an order already completed here does not reopen it. */
    @Test
    fun staleReplyDoesNotReopenACompletedOrder() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(
            xrayOrderId = "ext-1", xrayOrderStatus = OrderStatus.COMPLETED.name, chestXRayResult = "Normal"
        )
        val repo = repoForOrderPush(stored, serverStatus = "PENDING", externalOrderId = "ext-1")

        repo.createOrder(benId, "XRAY_CHEST")

        assertEquals(OrderStatus.COMPLETED.name, savedRows.first().xrayOrderStatus)
        assertEquals("Normal", savedRows.first().chestXRayResult)
        assertEquals(0, resultFetches)
    }

    /** The same order, completed on the server but with no result here, has its result fetched. */
    @Test
    fun sameCompletedOrderWithoutAResultFetchesIt() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(trueNatOrderId = "mtb-1", trueNatOrderStatus = OrderStatus.PENDING.name)
        val repo = repoForOrderPush(stored, serverStatus = "COMPLETED", externalOrderId = "mtb-1")

        repo.createOrder(benId, "SPUTUM_TRUENAT")

        assertEquals(OrderStatus.COMPLETED.name, savedRows.first().trueNatOrderStatus)
        assertEquals(1, resultFetches)
    }

    /** A queued X-ray push for a beneficiary since recorded as pregnant orders nothing. */
    @Test
    fun xrayIsNotOrderedForAPregnantBeneficiary() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(
            isReferredForDigitalChestXray = true, xrayOrderStatus = OrderStatus.PENDING.name
        )
        val repo = repoForOrderPush(stored, serverStatus = "PENDING", pregnant = true)

        val response = repo.createOrder(benId, "XRAY_CHEST")

        assertTrue(response is NetworkResponse.Error)
        assertEquals(0, pushCalls)
        val row = savedRows.last()
        assertEquals(false, row.isReferredForDigitalChestXray)
        assertNull(row.xrayOrderStatus)
    }

    /** TrueNat is still ordered for a pregnant beneficiary. */
    @Test
    fun trueNatIsOrderedForAPregnantBeneficiary() = runBlocking {
        val repo = repoForOrderPush(TBDiagnosticsCache(benId = benId), serverStatus = "PENDING", pregnant = true)

        repo.createOrder(benId, "SPUTUM_TRUENAT")

        assertEquals(1, pushCalls)
    }

    /** A second Create New Order tap, queued after the first made a new live order, is skipped. */
    @Test
    fun secondReorderTapIsSkipped() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(xrayOrderId = "ext-2", xrayOrderStatus = OrderStatus.PENDING.name)
        val repo = repoForOrderPush(stored, serverStatus = "PENDING", externalOrderId = "ext-3")

        val response = repo.createOrder(benId, "XRAY_CHEST", reorder = Reorder(replacingOrderId = "ext-1"))

        assertEquals(LIVE_ORDER_KEPT, (response as NetworkResponse.Success).data)
        assertEquals(0, pushCalls)
    }

    /** Create New Order on a completed order pushes a new one. */
    @Test
    fun reorderOfACompletedOrderPushes() = runBlocking {
        val stored = TBDiagnosticsCache(benId = benId).copy(
            xrayOrderId = "ext-1", xrayOrderStatus = OrderStatus.COMPLETED.name, chestXRayResult = "Normal"
        )
        val repo = repoForOrderPush(stored, serverStatus = "PENDING", externalOrderId = "ext-2")

        repo.createOrder(benId, "XRAY_CHEST", reorder = Reorder(replacingOrderId = "ext-1"))

        assertEquals(1, pushCalls)
        assertEquals("ext-2", savedRows.first().xrayOrderId)
    }
}
