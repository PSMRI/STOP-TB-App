package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.Moshi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.piramalswasthya.stoptb.database.room.dao.ClinicalAssessmentDao
import org.piramalswasthya.stoptb.model.BenBasicCache
import org.piramalswasthya.stoptb.model.ClinicalAssessmentBen
import org.piramalswasthya.stoptb.repositories.tb.CxrRetestRepo.FeedItem

/** Clinical Assessment items from the changes feed (type clinicalAssessment) saved into CLINICAL_ASSESSMENT_BEN. */
class ClinicalAssessmentRepoTest {

    /** Records each applyChanges call; the list query is not used here. */
    private class FakeDao : ClinicalAssessmentDao {
        val calls = mutableListOf<Pair<List<ClinicalAssessmentBen>, List<Long>>>()
        override suspend fun insertAll(rows: List<ClinicalAssessmentBen>) = Unit
        override suspend fun deleteByIds(ids: List<Long>) = Unit
        override suspend fun applyChanges(upserts: List<ClinicalAssessmentBen>, deletedIds: List<Long>) {
            calls += upserts to deletedIds
        }
        override suspend fun listPage(
            villageIds: List<Int>, filterType: Int, query: String, ftsQuery: String, limit: Int, offset: Int,
            excludeIds: List<Long>
        ): List<BenBasicCache> = emptyList()
    }

    private val dao = FakeDao()
    private val repo = ClinicalAssessmentRepo(dao, Moshi.Builder().build())

    private fun upsert(json: String?) = FeedItem(deleted = false, dataJson = json)
    private fun delete(json: String?) = FeedItem(deleted = true, dataJson = json)

    @Test
    fun upserts_putTheBeneficiariesOnTheList() = runBlocking {
        repo.applyFeed(
            listOf(upsert("""{"beneficiaryId": 990000006700}"""), upsert("""{"beneficiaryId": 283974828563}"""))
        )

        assertEquals(
            listOf(listOf(ClinicalAssessmentBen(990000006700), ClinicalAssessmentBen(283974828563)) to emptyList<Long>()),
            dao.calls
        )
    }

    @Test
    fun delete_takesTheBeneficiaryOff() = runBlocking {
        repo.applyFeed(listOf(delete("""{"beneficiaryId": 276044160064}""")))

        assertEquals(listOf(emptyList<ClinicalAssessmentBen>() to listOf(276044160064L)), dao.calls)
    }

    @Test
    fun laterItemForTheSameBeneficiaryWins() = runBlocking {
        repo.applyFeed(
            listOf(
                upsert("""{"beneficiaryId": 1}"""), delete("""{"beneficiaryId": 1}"""),
                delete("""{"beneficiaryId": 2}"""), upsert("""{"beneficiaryId": 2}""")
            )
        )

        assertEquals(listOf(listOf(ClinicalAssessmentBen(2)) to listOf(1L)), dao.calls)
    }

    @Test
    fun itemsWithoutAUsableBeneficiaryIdAreSkipped() = runBlocking {
        repo.applyFeed(
            listOf(
                upsert(null), upsert("{}"), upsert("""{"beneficiaryId": 0}"""), upsert("""{"beneficiaryId": -5}"""),
                upsert("not json"), delete("""{"villageId": 10}"""), upsert("""{"beneficiaryId": 7, "villageId": 10}""")
            )
        )

        assertEquals(listOf(listOf(ClinicalAssessmentBen(7)) to emptyList<Long>()), dao.calls)
    }

    @Test
    fun nothingUsable_doesNotTouchTheDatabase() = runBlocking {
        repo.applyFeed(emptyList())
        repo.applyFeed(listOf(upsert("{}")))

        assertTrue(dao.calls.isEmpty())
    }
}
