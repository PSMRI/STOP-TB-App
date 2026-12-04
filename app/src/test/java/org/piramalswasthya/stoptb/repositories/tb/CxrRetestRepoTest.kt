package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.database.room.dao.CxrRetestDao
import org.piramalswasthya.stoptb.model.CxrRetestListRow
import org.piramalswasthya.stoptb.model.CxrRetestRequest
import org.piramalswasthya.stoptb.repositories.tb.CxrRetestRepo.FeedItem

/** CXR Assessment items from the changes feed (type cxrAssessment) saved into CXR_RETEST_REQUEST. */
class CxrRetestRepoTest {

    /** Records each applyChanges call; the paging / count queries are not used here. */
    private class FakeDao : CxrRetestDao {
        val calls = mutableListOf<Pair<List<CxrRetestRequest>, List<Long>>>()
        val deleted = mutableListOf<List<Long>>()
        override suspend fun insertAll(rows: List<CxrRetestRequest>) = Unit
        override suspend fun deleteByIds(ids: List<Long>) {
            deleted += ids
        }
        override suspend fun applyChanges(upserts: List<CxrRetestRequest>, deletedIds: List<Long>) {
            calls += upserts to deletedIds
        }
        override suspend fun listPage(
            villageIds: List<Int>, filterType: Int, query: String, ftsQuery: String, limit: Int, offset: Int,
            excludeIds: List<Long>
        ): List<CxrRetestListRow> = emptyList()
        override fun countForVillage(villageId: Int): Flow<Int> = flowOf(0)
    }

    private val dao = FakeDao()
    private val repo = CxrRetestRepo(dao, Moshi.Builder().build())

    private fun upsert(json: String) = FeedItem(deleted = false, dataJson = json)
    private fun delete(json: String?) = FeedItem(deleted = true, dataJson = json)

    // Shaped like the backend's data object: HONEY DOSHI has an X-ray and a NAAT request.
    private val honeyXray = """{"retestRequestId": 20, "testType": "XRAY", "orderType": "XRAY_CHEST",
        "reason": "#13", "requestedAt": "2026-11-27T09:24:16.000+00:00", "beneficiaryId": 276044160064,
        "benRegId": 9065029, "firstName": "HONEY", "lastName": "DOSHI", "villageId": 65947,
        "doctorName": "Dr. Arjun Shah", "assessmentOutcome": "INCONCLUSIVE"}"""
    private val honeyNaat = """{"retestRequestId": 21, "testType": "NAAT", "orderType": "MTB",
        "requestedAt": "2026-11-27T09:24:16.000+00:00", "beneficiaryId": 276044160064}"""

    private val honeyXrayRow =
        CxrRetestRequest(20, 276044160064, "XRAY", "XRAY_CHEST", "2026-11-27T09:24:16.000+00:00")
    private val honeyNaatRow =
        CxrRetestRequest(21, 276044160064, "NAAT", "SPUTUM_TRUENAT", "2026-11-27T09:24:16.000+00:00")

    @Test
    fun upserts_storeOneRowPerRequest() = runBlocking {
        repo.applyFeed(listOf(upsert(honeyXray), upsert(honeyNaat)))

        assertEquals(listOf(listOf(honeyXrayRow, honeyNaatRow) to emptyList<Long>()), dao.calls)
    }

    @Test
    fun delete_removesTheRequestById() = runBlocking {
        repo.applyFeed(listOf(delete("""{"retestRequestId": 20}""")))

        assertEquals(listOf(emptyList<CxrRetestRequest>() to listOf(20L)), dao.calls)
    }

    @Test
    fun laterItemForTheSameRequestWins() = runBlocking {
        // Added then resolved in the same page: removed. Resolved then re-added: kept.
        repo.applyFeed(
            listOf(
                upsert(honeyXray), delete("""{"retestRequestId": 20}"""),
                delete("""{"retestRequestId": 21}"""), upsert(honeyNaat)
            )
        )

        assertEquals(listOf(listOf(honeyNaatRow) to listOf(20L)), dao.calls)
    }

    @Test
    fun unusableItemsAreSkippedWithoutFailingTheRest() = runBlocking {
        repo.applyFeed(
            listOf(
                upsert("""{"retestRequestId": 5, "orderType": "MTB"}"""),  // no beneficiary
                upsert("not json"),
                FeedItem(deleted = false, dataJson = null),
                delete(null),                                               // delete without an id
                upsert(honeyXray)
            )
        )

        assertEquals(listOf(listOf(honeyXrayRow) to emptyList<Long>()), dao.calls)
    }

    @Test
    fun nothingUsable_doesNotTouchTheDatabase() = runBlocking {
        repo.applyFeed(listOf(upsert("{}"), delete("{}")))

        assertTrue(dao.calls.isEmpty())
    }

    @Test
    fun removeAfterResult_removesOnlyThatRequest() = runBlocking {
        // HONEY's X-ray result saved: request 20 goes, her NAAT request 21 stays.
        repo.removeAfterResult(20)

        assertEquals(listOf(listOf(20L)), dao.deleted)
    }

    @Test
    fun removeAfterResult_ignoresTheNotFromCxrListValue() = runBlocking {
        // -1 is the nav default: the screen wasn't opened from a CXR Assessment card.
        repo.removeAfterResult(-1)
        repo.removeAfterResult(0)

        assertTrue(dao.deleted.isEmpty())
    }
}
