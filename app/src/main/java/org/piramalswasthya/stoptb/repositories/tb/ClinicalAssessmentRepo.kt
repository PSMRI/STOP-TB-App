package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import org.piramalswasthya.stoptb.database.room.dao.ClinicalAssessmentDao
import org.piramalswasthya.stoptb.model.ClinicalAssessmentBen
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Clinical Assessment list: saves the changes feed's `clinicalAssessment` items (ChangesFeedRepo)
 * into CLINICAL_ASSESSMENT_BEN. An upsert puts the beneficiary on the list; a delete (no longer
 * eligible on the server) takes them off.
 */
@Singleton
class ClinicalAssessmentRepo @Inject constructor(
    private val dao: ClinicalAssessmentDao,
    moshi: Moshi
) {

    /** `data` of a `clinicalAssessment` feed item. */
    @JsonClass(generateAdapter = true)
    data class ItemDto(val beneficiaryId: Long?)

    private val dtoAdapter = moshi.adapter(ItemDto::class.java)

    /**
     * Applies [items] in feed order (a later item for the same beneficiary wins). Items without a
     * usable beneficiaryId are logged and skipped; a database error throws, so the feed token isn't
     * saved past these records.
     */
    suspend fun applyFeed(items: List<CxrRetestRepo.FeedItem>) {
        // benId -> true to keep, false to remove.
        val latest = linkedMapOf<Long, Boolean>()
        for (item in items) {
            val benId = item.dataJson?.let { parse(it) }?.beneficiaryId?.takeIf { it > 0 }
            if (benId == null) {
                Timber.w("Clinical Assessment feed: skipped item without beneficiaryId: ${item.dataJson}")
                continue
            }
            latest[benId] = !item.deleted
        }
        if (latest.isEmpty()) return
        val upserts = latest.filterValues { it }.keys.map { ClinicalAssessmentBen(it) }
        val deletedIds = latest.filterValues { !it }.keys.toList()
        dao.applyChanges(upserts, deletedIds)
        Timber.i("Clinical Assessment feed: saved ${upserts.size}, removed ${deletedIds.size}")
    }

    private fun parse(json: String): ItemDto? = try {
        dtoAdapter.fromJson(json)
    } catch (e: Exception) {
        Timber.w(e, "Clinical Assessment feed: unreadable record")
        null
    }
}
