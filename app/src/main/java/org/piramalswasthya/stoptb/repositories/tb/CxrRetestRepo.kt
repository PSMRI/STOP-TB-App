package org.piramalswasthya.stoptb.repositories.tb

import com.squareup.moshi.Moshi
import org.piramalswasthya.stoptb.database.room.dao.CxrRetestDao
import org.piramalswasthya.stoptb.model.CxrRetest
import org.piramalswasthya.stoptb.model.CxrRetestRequest
import org.piramalswasthya.stoptb.network.RetestRequestDto
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * CXR Assessment list: saves the changes feed's `cxrAssessment` items (ChangesFeedRepo) into
 * CXR_RETEST_REQUEST, which the screen pages from. An upsert adds or updates a request; a
 * delete (the server's way of saying the request is resolved) removes its card.
 */
@Singleton
class CxrRetestRepo @Inject constructor(
    private val cxrRetestDao: CxrRetestDao,
    moshi: Moshi
) {

    /** One feed item of type [CxrRetest.FEED_TYPE]: its `op` and its `data` as JSON text. */
    data class FeedItem(val deleted: Boolean, val dataJson: String?)

    private val dtoAdapter = moshi.adapter(RetestRequestDto::class.java)

    /**
     * Applies [items] in feed order (a later item for the same request wins). Items that can't
     * be used are logged and skipped rather than failing the page, so one bad record can't stop
     * the whole feed. A database error throws, so the feed token isn't saved past these records.
     */
    suspend fun applyFeed(items: List<FeedItem>) {
        // requestId -> row to keep, or null to delete.
        val latest = linkedMapOf<Long, CxrRetestRequest?>()
        for (item in items) {
            val dto = item.dataJson?.let { parse(it) }
            if (item.deleted) {
                val id = dto?.retestRequestId
                if (id == null) Timber.w("CXR feed: delete without retestRequestId: ${item.dataJson}")
                else latest[id] = null
                continue
            }
            val row = dto?.let { CxrRetest.toEntity(it) }
            if (row == null) Timber.w("CXR feed: skipped unusable request ${item.dataJson}")
            else latest[row.retestRequestId] = row
        }
        if (latest.isEmpty()) return
        val deletedIds = latest.filterValues { it == null }.keys.toList()
        val upserts = latest.values.filterNotNull()
        cxrRetestDao.applyChanges(upserts, deletedIds)
        Timber.i("CXR feed: saved ${upserts.size}, removed ${deletedIds.size} requests")
    }

    /**
     * Removes one request's card right after its re-test result is saved on this tablet, so the
     * card can't offer Create New Order again while the result syncs. The server's delete for the
     * request makes it final (and removes it on other tablets).
     */
    suspend fun removeAfterResult(retestRequestId: Long) {
        if (retestRequestId <= 0) return
        cxrRetestDao.deleteByIds(listOf(retestRequestId))
        Timber.i("CXR: request $retestRequestId removed after its result was saved")
    }

    private fun parse(json: String): RetestRequestDto? = try {
        dtoAdapter.fromJson(json)
    } catch (e: Exception) {
        Timber.w(e, "CXR feed: unreadable record")
        null
    }
}
