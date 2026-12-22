package org.piramalswasthya.stoptb.repositories

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.google.gson.Gson
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.helpers.AmritApiCaller
import org.piramalswasthya.stoptb.helpers.AmritCallResult
import org.piramalswasthya.stoptb.helpers.RefreshBudget
import org.piramalswasthya.stoptb.model.ClinicalAssessment
import org.piramalswasthya.stoptb.model.CxrRetest
import org.piramalswasthya.stoptb.model.dynamicEntity.ServerCounsellingResponseDto
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.network.SyncChangesRequest
import org.piramalswasthya.stoptb.repositories.contactTracing.IContactTracingRepository
import org.piramalswasthya.stoptb.repositories.dynamicRepo.ICounsellingRepository
import org.piramalswasthya.stoptb.repositories.tb.ClinicalAssessmentRepo
import org.piramalswasthya.stoptb.repositories.tb.CxrRetestRepo
import org.piramalswasthya.stoptb.ui.counselling_activity.FormType
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pulls through the hub's changes feed (flw-api/stoptb/sync/changes) instead of the per-dataset
 * getAll endpoints. The first call downloads everything in scope in pages; later calls return only
 * what changed since the saved token, so a pull with nothing new is one small request.
 *
 * Records arrive in the same JSON each getAll endpoint returns and are saved through the same repo
 * functions, so local edits are protected exactly as in the full pull. The token is saved only after
 * a page has been applied: if the app is killed halfway, the next pull re-reads that page.
 *
 * Any failure while saving a page throws, so the token isn't saved past unsaved records and the worker
 * falls back to the full pull. Records whose beneficiary isn't on the tablet are skipped, as in the
 * full pull; the feed sends a beneficiary before its records within a page, and a snapshot sends all
 * beneficiaries first.
 *
 * Form responses (counselling, contact tracing, TPT) and diagnostic orders come from the feed too;
 * PullTBFromAmritWorker and DiagnosticResultPollWorker skip their own endpoints while it is active.
 */

/**
 * The last changes-feed page this process applied: when (elapsedRealtime) and from which hub. The
 * "feed active" pref stays true while pulls fail (hub busy, network, auth), so screens that skip
 * their own status refresh while the feed is active also check that it is actually delivering.
 * Recorded only after a page is saved, and cleared when a pull fails.
 */
private class FeedPage(val atElapsed: Long, val hubUrl: String?)

@Volatile private var lastFeedPage: FeedPage? = null

/** elapsedRealtime of the last failed pull in this process; null while none has failed. */
@Volatile private var lastFeedFailureAt: Long? = null

/** True when the feed is active and applied a page from [hubUrl] within [maxAgeMs]. */
/**
 * The feed is on but this process's first pull is still running: no page applied, no pull failed,
 * and the process started less than [graceMs] ago. That pull can take ~30 s on a busy hub, and
 * polling every order meanwhile cost one order/result call per pending order on every app start.
 */
fun isChangesFeedStarting(feedActive: Boolean, graceMs: Long = 2 * 60_000L): Boolean = feedStarting(
    feedActive = feedActive,
    hasPage = lastFeedPage != null,
    hasFailed = lastFeedFailureAt != null,
    processAgeMs = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime(),
    graceMs = graceMs
)

internal fun feedStarting(feedActive: Boolean, hasPage: Boolean, hasFailed: Boolean, processAgeMs: Long, graceMs: Long): Boolean =
    feedActive && !hasPage && !hasFailed && processAgeMs < graceMs

fun isChangesFeedHealthy(feedActive: Boolean, hubUrl: String?, maxAgeMs: Long = 2 * 60_000L): Boolean {
    val last = lastFeedPage ?: return false
    return feedActive && last.hubUrl == hubUrl &&
            android.os.SystemClock.elapsedRealtime() - last.atElapsed < maxAgeMs
}

@Singleton
class ChangesFeedRepo @Inject constructor(
    private val api: AmritApiService,
    private val preferenceDao: PreferenceDao,
    private val amritApiCaller: AmritApiCaller,
    private val benRepo: BenRepo,
    private val tbRepo: TBRepo,
    private val vitalRepo: VitalRepo,
    private val counsellingRepository: ICounsellingRepository,
    private val contactTracingRepository: IContactTracingRepository,
    private val db: InAppDb,
    private val cxrRetestRepo: CxrRetestRepo,
    private val clinicalAssessmentRepo: ClinicalAssessmentRepo,
) {

    enum class Outcome {
        /** Everything up to the hub's current state is applied. */
        DONE,
        /** This server has no changes feed: use the getAll endpoints. */
        UNSUPPORTED
    }

    companion object {
        // PR 7.6: the hub's maximum (StopTBSyncServiceImpl.MAX_LIMIT). Fewer round trips while
        // catching up; the token is still saved after each page, and re-applying a page is idempotent.
        private const val PAGE_SIZE = 500
        private const val MAX_PAGES_PER_RUN = 500

        // Applied in this order within a page, so a beneficiary is saved before its TB records.
        // CxrRetest.FEED_TYPE (CXR Assessment) and ClinicalAssessment.FEED_TYPE are saved apart
        // from the rest (CxrRetestRepo, ClinicalAssessmentRepo), since their deletes are applied;
        // their lists join beneficiaries when read, so order doesn't matter.
        val APPLIED_TYPES = listOf(
            "beneficiary", "tbScreening", "generalExamination", "generalOpd", "generalOpdLegacy",
            "diagnostics", "tbSuspected", "tbConfirmed", "formResponse", "diagnosticOrder", CxrRetest.FEED_TYPE,
            ClinicalAssessment.FEED_TYPE
        )
    }

    /**
     * Pulls every page until the hub has nothing more. Throws IOException on network errors (the
     * worker retries) and IllegalStateException when the server rejects the request.
     */
    suspend fun pull(): Outcome = withContext(Dispatchers.IO) {
        try {
            pullPages()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed pull or page save: screens fall back to their own status refresh.
            lastFeedPage = null
            lastFeedFailureAt = android.os.SystemClock.elapsedRealtime()
            throw e
        }
    }

    private suspend fun pullPages(): Outcome {
        val user = preferenceDao.getLoggedInUser() ?: throw IllegalStateException("No user logged in")
        // Every village assigned to the user, so the tablet holds all of them and works offline in
        // any; the selected village is only a view filter. The selected village is always included,
        // in case the user record carries no village list.
        val selectedVillage = preferenceDao.getLocationRecord()?.village?.id
        val villages = (user.villages.map { it.id } + listOfNotNull(selectedVillage))
            .filter { it > 0 }.distinct().sorted()
        if (villages.isEmpty()) throw IllegalStateException("No village assigned or selected")
        val scope = "${user.serviceMapId}|${villages.joinToString(",")}|${APPLIED_TYPES.joinToString(",")}"

        var token = preferenceDao.getChangesFeedToken(scope)
        // One token refresh for the whole sync, shared by every page (was the refreshedToken flag).
        val refreshBudget = RefreshBudget.shared()
        var pages = 0
        while (true) {
            // Body statusCode of the last attempt, for the "not authorised" message as before.
            var lastStatus = 0
            // An expired login (body statusCode 401/5002) is refreshed and the page retried once
            // inside AmritApiCaller.
            val result = amritApiCaller.call(
                request = {
                    api.getSyncChanges(
                        SyncChangesRequest(token, user.serviceMapId, villages, APPLIED_TYPES, PAGE_SIZE)
                    )
                },
                readBody = { response ->
                    response.body()?.string()?.also { lastStatus = JSONObject(it).optInt("statusCode") }
                },
                refreshBudget = refreshBudget,
                // As before, an HTTP 401 is handled with the other HTTP errors below, not refreshed.
                refreshOnHttp401 = false,
            )
            val body = when (result) {
                is AmritCallResult.Success -> JSONObject(result.body)
                is AmritCallResult.HttpError -> when (val code = result.httpCode) {
                    // The server doesn't have the feed yet: use the full pull.
                    404, 405, 501 -> {
                        preferenceDao.setChangesFeedActive(false)
                        return Outcome.UNSUPPORTED
                    }
                    // Hub busy or unreachable through a proxy: retry later.
                    408, 429, 502, 503, 504 -> throw IOException("Changes feed HTTP $code")
                    // Any other server error: the worker falls back to the full pull.
                    else -> throw IllegalStateException("Changes feed HTTP $code")
                }
                is AmritCallResult.EmptyBody -> throw IOException("Changes feed: empty body")
                is AmritCallResult.AuthFailed -> throw IllegalStateException("Changes feed: not authorised ($lastStatus)")
            }
            val status = body.optInt("statusCode")
            if (status != 200) {
                throw IllegalStateException(
                    "Changes feed failed: $status ${body.optString("errorMessage")}"
                )
            }
            val data = when (val d = body.opt("data")) {
                is JSONObject -> d
                is String -> JSONObject(d)
                else -> throw IllegalStateException("Changes feed: no data")
            }
            if (!data.optBoolean("supported", false)) {
                preferenceDao.setChangesFeedActive(false)
                return Outcome.UNSUPPORTED
            }
            preferenceDao.setChangesFeedActive(true)

            val items = data.optJSONArray("items") ?: JSONArray()
            applyPage(items)
            token = data.getString("nextToken")
            preferenceDao.setChangesFeedToken(scope, token)
            lastFeedPage = FeedPage(android.os.SystemClock.elapsedRealtime(), preferenceDao.getStoredCampHubUrl())
            pages++
            Timber.d(
                "Changes feed page $pages: ${items.length()} items, snapshot=${data.optBoolean("snapshot")}, " +
                        "hasMore=${data.optBoolean("hasMore")}"
            )
            if (!data.optBoolean("hasMore")) return Outcome.DONE
            if (pages >= MAX_PAGES_PER_RUN) {
                // Keep each run bounded; the next pull continues from the saved token.
                Timber.w("Changes feed: stopping after $pages pages, continuing next pull")
                return Outcome.DONE
            }
        }
    }

    private suspend fun applyPage(items: JSONArray) {
        val upserts = linkedMapOf<String, JSONArray>()
        var deletes = 0
        // CXR Assessment requests are removed on delete (the request was resolved), so its
        // items keep their op and order instead of going through the upsert-only path below.
        val cxrItems = mutableListOf<CxrRetestRepo.FeedItem>()
        val clinicalAssessmentItems = mutableListOf<CxrRetestRepo.FeedItem>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val type = item.optString("type")
            if (type == CxrRetest.FEED_TYPE || type == ClinicalAssessment.FEED_TYPE) {
                val feedItem = CxrRetestRepo.FeedItem(
                    deleted = item.optString("op") == "delete",
                    dataJson = item.optJSONObject("data")?.toString()
                )
                if (type == CxrRetest.FEED_TYPE) cxrItems += feedItem else clinicalAssessmentItems += feedItem
                continue
            }
            if (item.optString("op") == "delete") {
                // Removing records on the tablet is not decided yet; the next full download after
                // re-login leaves them out.
                deletes++
                continue
            }
            val record = item.optJSONObject("data") ?: continue
            upserts.getOrPut(type) { JSONArray() }.put(record)
        }
        if (deletes > 0) Timber.i("Changes feed: $deletes deleted records not removed locally")

        for (type in APPLIED_TYPES) {
            val records = upserts[type] ?: continue
            try {
                when (type) {
                    "beneficiary" -> benRepo.applyFeedBeneficiaries(records)
                    "tbScreening" -> tbRepo.applyFeedTbScreenings(records)
                    "generalExamination" -> vitalRepo.applyFeedGeneralExaminations(records)
                    "generalOpd", "generalOpdLegacy" -> tbRepo.applyFeedGeneralOpd(records)
                    "diagnostics" -> tbRepo.applyFeedDiagnostics(records)
                    "tbSuspected" -> tbRepo.applyFeedTbSuspected(records)
                    "tbConfirmed" -> tbRepo.applyFeedTbConfirmed(records)
                    "formResponse" -> applyFormResponses(records)
                    "diagnosticOrder" -> tbRepo.applyFeedDiagnosticOrders(records)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Don't move the token past records that weren't saved.
                throw IllegalStateException("Changes feed: could not save $type records", e)
            }
        }

        if (cxrItems.isNotEmpty()) {
            try {
                cxrRetestRepo.applyFeed(cxrItems)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("Changes feed: could not save ${CxrRetest.FEED_TYPE} records", e)
            }
        }

        if (clinicalAssessmentItems.isNotEmpty()) {
            try {
                clinicalAssessmentRepo.applyFeed(clinicalAssessmentItems)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IllegalStateException("Changes feed: could not save ${ClinicalAssessment.FEED_TYPE} records", e)
            }
        }
    }

    // Form responses arrive for every form in scope; each is matched to its form by the server formId,
    // which is the local form definition's id. Definitions are downloaded once if a formId is
    // unknown; a form the app doesn't use is skipped, but a failed download fails the page so the
    // token isn't saved past responses that couldn't be read.
    private suspend fun applyFormResponses(records: JSONArray) {
        val gson = Gson()
        val responses = (0 until records.length()).mapNotNull { i ->
            records.optJSONObject(i)?.let { gson.fromJson(it.toString(), ServerCounsellingResponseDto::class.java) }
        }
        val metadataDao = db.dynamicFormMetadataDao()
        var downloadedForms = false
        for ((formId, forForm) in responses.groupBy { it.formId }) {
            var form = metadataDao.getFormById(formId)
            if (form == null && !downloadedForms) {
                downloadedForms = true
                if (!counsellingRepository.downloadAndStoreAllForms()) {
                    throw IllegalStateException("Changes feed: form definitions could not be downloaded")
                }
                form = metadataDao.getFormById(formId)
            }
            val formType = form?.let { runCatching { FormType.valueOf(it.formType) }.getOrNull() } ?: continue
            when (formType) {
                FormType.TB_COUNSELLING_V2 -> counsellingRepository.applyFeedCounsellingResponses(forForm)
                FormType.COMMUNITY_CONTACT_TRACING, FormType.OCCUPATION_CONTACT_TRACING,
                FormType.CONTACT_FOLLOW_UP, FormType.TPT_FOLLOW_UP ->
                    contactTracingRepository.applyFeedFormResponses(formType, forForm)
                FormType.TB_COUNSELLING -> Unit
            }
        }
    }
}
