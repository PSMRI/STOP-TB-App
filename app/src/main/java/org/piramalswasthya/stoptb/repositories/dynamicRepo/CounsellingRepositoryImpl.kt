package org.piramalswasthya.stoptb.repositories.dynamicRepo

import org.piramalswasthya.stoptb.helpers.SyncDailyStore

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.piramalswasthya.stoptb.database.room.InAppDb
import org.piramalswasthya.stoptb.model.dynamicEntity.*
import org.piramalswasthya.stoptb.network.AmritApiService
import org.piramalswasthya.stoptb.helpers.dynamicMapper.PayloadBuilder
import org.piramalswasthya.stoptb.helpers.dynamicMapper.QuestionIdStrategy
import org.piramalswasthya.stoptb.helpers.dynamicMapper.VERSION_SCOPED_ID_FORMS
import org.piramalswasthya.stoptb.helpers.dynamicMapper.storeFormSchemaInDb
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.ui.counselling_activity.FormType
import org.piramalswasthya.stoptb.ui.counselling_activity.SectionPhase
import timber.log.Timber
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

// Bump to force one re-download when the local counselling schema storage changes
// (1 = STOP-504: several helper-text rows per question). Top-level, not a companion: a companion here breaks kapt.
internal const val SCHEMA_STORE_FORMAT = 1

@Singleton
class CounsellingRepositoryImpl @Inject constructor(
    private val db: InAppDb,
    @Named("gsonAmritApi") private val amritApiService: AmritApiService,
    private val preferenceDao: PreferenceDao
) : ICounsellingRepository {

    private val metadataDao = db.dynamicFormMetadataDao()
    private val responseDao = db.counsellingFormResponseDao()
    override suspend fun getFormDefinition(formType: FormType): CompleteFormDefinition? {
        return metadataDao.getFormDefinition(formType)
    }

    override suspend fun getSectionsByPhase(
        formType: FormType,
        phase: SectionPhase
    ): List<FormSectionWithQuestions> {
        val versionId = metadataDao.getActiveVersionId(formType) ?: return emptyList()
        return metadataDao.getSectionsByPhase(versionId, phase.value)
    }

    override suspend fun downloadAndStoreAllForms(forceUpdate: Boolean): Boolean {
        return try {
            val jwt = preferenceDao.getJWTAmritToken()
            val authHeader = jwt ?: run {
                Timber.w("downloadAndStoreAllForms: JWT token is null, API call will likely fail")
                return false
            }
            val response = amritApiService.getAllForms(authHeader)
            if (response.isSuccessful) {
                val apiSchemas = response.body()?.data ?: return false
                db.withTransaction {
                    val nullQuestions = metadataDao.getQuestionsWithNullServerIdCount()
                    val nullOptions = metadataDao.getOptionsWithNullServerIdCount()
                    val forceRefresh = nullQuestions > 0 || nullOptions > 0
                    if (forceRefresh) {
                        Timber.d("downloadAndStoreAllForms: Detected null server ID columns in metadata database. Forcing schema updates.")
                    }

                    apiSchemas.forEach { apiSchema ->
                        val formId = apiSchema.formId.toIntOrNull() ?: 0
                        // CFU / TPT: getAllForms only stores schemas (every version, never wiped);
                        // the active version is getLatestFormVersions' call (refreshFormsIfOutdated).
                        if (apiSchema.formType in VERSION_SCOPED_ID_FORMS) {
                            val activeVersion = metadataDao.getActiveVersionNumber(formId)
                            if (forceUpdate || forceRefresh || activeVersion == null ||
                                !metadataDao.hasVersion(formId, apiSchema.versionNumber)
                            ) {
                                storeAllFormVersions(formId, apiSchema, activeVersion)
                            }
                            return@forEach
                        }
                        if (forceUpdate) {
                            // Login refresh: overwrite in place so same-version backend edits apply. No wipe —
                            // t_form_response RESTRICTs deleting a version that has responses, and upsert keeps answers.
                            storeFormSchemaInDb(apiSchema, wipeExistingVersions = false)
                            val versionId = formId * 1000 + apiSchema.versionNumber
                            metadataDao.deactivateOtherVersions(formId, versionId)
                            return@forEach
                        }
                        val activeVersion = metadataDao.getActiveVersionNumber(formId)
                        if (activeVersion == null || apiSchema.versionNumber > activeVersion || forceRefresh) {
                            // STOP-964: keep older versions, as the force path does. t_form_response RESTRICTs
                            // deleting a version that has responses, which failed the download and stuck the pull.
                            storeFormSchemaInDb(apiSchema, wipeExistingVersions = false)
                            metadataDao.deactivateOtherVersions(formId, formId * 1000 + apiSchema.versionNumber)
                        }
                    }
                }
                // Only the force path rewrites every form (the other skips forms already on their version), and only a
                // response that actually carried the counselling form has repaired it.
                val counsellingRestored = apiSchemas.any { apiSchema -> apiSchema.formUuid == FormType.TB_COUNSELLING_V2.name }
                if (forceUpdate && counsellingRestored) {
                    preferenceDao.setCounsellingSchemaStoreFormat(SCHEMA_STORE_FORMAT)
                }
                true
            } else {
                false
            }
        } catch (e: Exception) {
            Timber.e(e, "downloadAndStoreAllForms failed")
            false
        }
    }


    // Re-pulls all forms via getAllForms when the backend currentVersionNumber of any given form differs from its local active versionNumber.
    override suspend fun refreshFormsIfOutdated(formTypes: List<FormType>): Boolean {
        return try {
            val authHeader = preferenceDao.getJWTAmritToken() ?: run {
                Timber.w("refreshFormsIfOutdated: JWT token is null, skipping version check")
                return false
            }
            val response = amritApiService.getLatestFormVersions(authHeader)
            if(!response.isSuccessful){
                Timber.w("response is not successful, code=${response.code()}")
                return false
            }
            val latestVersions = response.body()?.data
            if (latestVersions == null) {
                Timber.w("refreshFormsIfOutdated: version check failed, code=${response.code()}")
                return false
            }
            val formUuids = formTypes.map { it.name }.toSet()
            val outdated = latestVersions
                .filter { it.formUuid in formUuids }
                .filter { latest ->
                    val localVersion = metadataDao.getActiveVersionNumber(latest.formId)
                    Timber.d("refreshFormsIfOutdated: ${latest.formUuid} local=$localVersion backend=${latest.currentVersionNumber}")
                    localVersion != latest.currentVersionNumber
                }
            val storedInOlderFormat = preferenceDao.getCounsellingSchemaStoreFormat() < SCHEMA_STORE_FORMAT
            if (storedInOlderFormat) {
                Timber.d("refreshFormsIfOutdated: local schema predates store format $SCHEMA_STORE_FORMAT, re-downloading")
            }
            if (outdated.isEmpty() && !storedInOlderFormat) return true

            // CFU / TPT switch to the backend's current version, higher or lower, downloading only
            // when that version isn't stored yet. Other forms re-pull as before; an older local
            // store format always forces one re-download.
            val (versionSwitchable, others) = outdated.partition { it.formUuid in VERSION_SCOPED_ID_FORMS }
            val needsDownload = storedInOlderFormat || others.isNotEmpty() ||
                    versionSwitchable.any { !metadataDao.hasVersion(it.formId, it.currentVersionNumber) }
            // forceUpdate: the non-force path wipes old versions, which t_form_response RESTRICTs.
            val downloaded = !needsDownload || downloadAndStoreAllForms(forceUpdate = true)
            db.withTransaction {
                versionSwitchable.forEach { latest ->
                    if (metadataDao.hasVersion(latest.formId, latest.currentVersionNumber)) {
                        metadataDao.setActiveVersion(latest.formId, latest.currentVersionNumber)
                    } else {
                        Timber.w("refreshFormsIfOutdated: ${latest.formUuid} v${latest.currentVersionNumber} not in getAllForms, active version unchanged")
                    }
                }
            }
            downloaded
        } catch (e: Exception) {
            Timber.e(e, "refreshFormsIfOutdated failed")
            false
        }
    }

    private val gson = com.google.gson.Gson()

    private suspend fun storeFormSchemaInDb(apiSchema: FormSchemaDto, wipeExistingVersions: Boolean = true) {
        storeFormSchemaInDb(
            metadataDao = metadataDao,
            gson = gson,
            apiSchema = apiSchema,
            idStrategy = QuestionIdStrategy.HASH_BASED,
            wipeExistingVersions = wipeExistingVersions
        )
    }

    /** CFU / TPT: stores every version in apiSchema.versions (plus the top-level one) and never
     * wipes, so answers saved against any version stay readable. An already-active stored version
     * stays active; only when none is active yet does getAllForms' top-level version become active. */
    private suspend fun storeAllFormVersions(formId: Int, apiSchema: FormSchemaDto, currentActiveVersion: Int?) {
        val allVersions = apiSchema.versions.orEmpty()
            .filter { it.versionNumber != apiSchema.versionNumber } + apiSchema
        allVersions.sortedBy { it.versionNumber }.forEach { version ->
            storeFormSchemaInDb(
                version.copy(
                    formId = apiSchema.formId,
                    formUuid = apiSchema.formUuid,
                    formName = apiSchema.formName,
                    formType = apiSchema.formType,
                    versions = null
                ),
                wipeExistingVersions = false
            )
        }
        val active = currentActiveVersion?.takeIf { metadataDao.hasVersion(formId, it) }
            ?: apiSchema.versionNumber
        metadataDao.setActiveVersion(formId, active)
    }


    override suspend fun getOrCreateDraft(beneficiaryId: Long, formVersionId: Int): CompleteFormResponse {
        return db.withTransaction {
            val existing = responseDao.getFormResponseForBeneficiary(beneficiaryId, formVersionId)
            if (existing != null) {
                existing
            } else {
                val newForm = FormResponseEntity(
                    beneficiaryId = beneficiaryId,
                    formVersionId = formVersionId,
                    status = "DRAFT",
                    lastVisitedSectionId = null,
                    syncStatus = "UNSYNCED"
                )
                val responseId = responseDao.insertFormResponse(newForm)

                val formDef = metadataDao.getFormDefinitionByVersionId(formVersionId)
                val activeVersion = formDef?.versions?.find { it.version.versionId == formVersionId }
                val sections = activeVersion?.sections ?: emptyList()

                val sectionResponses = sections.map {
                    SectionResponseEntity(
                        formResponseId = responseId,
                        sectionId = it.section.sectionId
                    )
                }
                responseDao.insertSectionResponses(sectionResponses)

                responseDao.getFormResponseForBeneficiary(beneficiaryId, formVersionId)!!
            }
        }
    }

    override suspend fun saveDraftSection(
        responseId: Long,
        sectionId: Int,
        nextSectionId: Int?,
        answers: List<QuestionResponseEntity>
    ) {
        db.withTransaction {
            val formResponseWithDetails = responseDao.getFormResponseById(responseId)
                ?: return@withTransaction

            val sectionResponse = formResponseWithDetails.sectionResponses.find { it.sectionResponse.sectionId == sectionId }
                ?: return@withTransaction

            responseDao.deleteQuestionResponsesForSection(sectionResponse.sectionResponse.sectionResponseId)

            val mappedAnswers = answers.map { it.copy(sectionResponseId = sectionResponse.sectionResponse.sectionResponseId) }
            responseDao.insertQuestionResponses(mappedAnswers)
            Timber.d("saveDraftSection: responseId=$responseId, sectionId=$sectionId, savedAnswers=${mappedAnswers.size}")

            // Mark this section pending re-submission via submitBulk, whether it's the first
            // save or a re-edit of an already-synced section (Navigate Up + edit + Next again).
            responseDao.updateSectionResponse(
                sectionResponse.sectionResponse.copy(
                    completedAt = null,
                    updatedAt = System.currentTimeMillis()
                )
            )

            responseDao.updateFormResponse(
                formResponseWithDetails.formResponse.copy(
                    lastVisitedSectionId = nextSectionId ?: sectionId,
                    syncStatus = "UNSYNCED",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    override suspend fun replaceQuestionAnswers(
        responseId: Long,
        sectionId: Int,
        questionIds: List<Int>,
        answers: List<QuestionResponseEntity>
    ) {
        if (questionIds.isEmpty()) return
        db.withTransaction {
            val formResponseWithDetails = responseDao.getFormResponseById(responseId)
                ?: return@withTransaction
            val sectionResponse = formResponseWithDetails.sectionResponses
                .find { it.sectionResponse.sectionId == sectionId }
                ?: return@withTransaction
            val sectionResponseId = sectionResponse.sectionResponse.sectionResponseId
            responseDao.deleteQuestionResponsesForQuestions(sectionResponseId, questionIds)
            if (answers.isNotEmpty()) {
                responseDao.insertQuestionResponses(
                    answers.map {
                        it.copy(questionResponseId = 0, sectionResponseId = sectionResponseId)
                    }
                )
            }
            responseDao.updateFormResponse(
                formResponseWithDetails.formResponse.copy(
                    syncStatus = "UNSYNCED",
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun submitSectionWithPhase(
        responseId: Long,
        answers: List<QuestionResponseEntity>,
        phase: String,
        status: String
    ) {
        var savedForDiagnostics = false
        db.withTransaction {
            val formResponseWithDetails = responseDao.getFormResponseById(responseId)
                ?: return@withTransaction

            val formVersionId = formResponseWithDetails.formResponse.formVersionId
            val formDef = metadataDao.getFormDefinitionByVersionId(formVersionId)
                ?: return@withTransaction

            val activeVersion = formDef.versions.find { it.version.versionId == formVersionId }
                ?: return@withTransaction

            val sectionDef = when (phase) {
                "PRE_SUBMIT" -> activeVersion.sections
                    .filter { it.section.sectionPhase == "PRE_SUBMIT" }
                    .maxByOrNull { it.section.sectionOrder }
                "GENERAL_INFO" -> activeVersion.sections
                    .find { it.section.sectionPhase == "GENERAL_INFO" }
                else -> activeVersion.sections
                    .find { it.section.sectionPhase == "POST_SUBMIT" }
            } ?: activeVersion.sections.maxByOrNull { it.section.sectionOrder }
            ?: return@withTransaction

            val sectionResponse = formResponseWithDetails.sectionResponses.find { it.sectionResponse.sectionId == sectionDef.section.sectionId }
                ?: return@withTransaction

            val secId = sectionResponse.sectionResponse.sectionResponseId
            responseDao.deleteQuestionResponsesForSection(secId)

            val mappedAnswers = answers.map { it.copy(sectionResponseId = secId) }
            responseDao.insertQuestionResponses(mappedAnswers)
            Timber.d("submitSectionWithPhase: responseId=$responseId, phase=$phase, sectionId=${sectionDef.section.sectionId}, savedAnswers=${mappedAnswers.size}")

            responseDao.updateFormResponse(
                formResponseWithDetails.formResponse.copy(
                    status = status,
                    syncStatus = "UNSYNCED",
                    updatedAt = System.currentTimeMillis()
                )
            )
            savedForDiagnostics = true
        }
        if (savedForDiagnostics) SyncDailyStore.record("COUNSELLING", listOf(responseId), "SAVE", "SUCCESS")
    }

    override suspend fun submitSectionE(responseId: Long, answers: List<QuestionResponseEntity>) {
        submitSectionWithPhase(responseId, answers, "PRE_SUBMIT", "SUBMITTED")
    }

    override suspend fun submitSectionF(responseId: Long, answers: List<QuestionResponseEntity>) {
        submitSectionWithPhase(responseId, answers, "POST_SUBMIT", "COMPLETED")
    }

    override suspend fun submitSectionGeneralInfo(responseId: Long, answers: List<QuestionResponseEntity>) {
        submitSectionWithPhase(responseId, answers, "GENERAL_INFO", "REFUSED")
    }

    /**
     * @return true only when the server has accepted this section. Callers treat true as
     *   confirmation and write `syncStatus = "SYNCED"`, so the no-op paths below must not
     *   return it: doing so marked a REFUSED counselling record SYNCED without any API call
     *   ever being made, and the refusal was never transmitted.
     */
    override suspend fun submitSectionBulk(responseId: Long, sectionId: Int): Boolean {
        val resp = responseDao.getFormResponseById(responseId)
        if (resp == null) {
            // Nothing to transmit and nothing to mark - the row is gone.
            Timber.w("submitSectionBulk: responseId=$responseId no longer exists, nothing to sync")
            return true
        }
        val sectionResponse = resp.sectionResponses.find { it.sectionResponse.sectionId == sectionId }
        if (sectionResponse == null) {
            Timber.e("submitSectionBulk: responseId=$responseId has no section $sectionId; leaving UNSYNCED rather than claiming it was sent")
            return false
        }

        val formDef = metadataDao.getFormDefinitionByVersionId(resp.formResponse.formVersionId)
        val officerId = preferenceDao.getLoggedInUser()?.userId?.toLong() ?: DEFAULT_OFFICER_ID
        val payload = PayloadBuilder.buildBulkPayload(resp, formDef, officerId, sectionIdFilter = sectionId)

        // A section targeted by sectionIdFilter is kept by PayloadBuilder even with no answers
        // (deliberately, so an optional blank final section still submits). That means the
        // emptiness check below never fires for the targeted path, and a REFUSED record whose
        // GENERAL_INFO section has no answers would be POSTed as an empty answer list and then
        // marked SYNCED on the 200. Catch that case explicitly.
        if (resp.formResponse.status == "REFUSED" && sectionResponse.questionResponses.isEmpty()) {
            Timber.e(
                "submitSectionBulk: REFUSED responseId=$responseId section=$sectionId has no " +
                        "answers - refusing to submit an empty payload and claim it synced"
            )
            return false
        }

        if (payload.sections.isEmpty()) {
            // No API call is made, so this record has NOT reached the server. Reporting success
            // here is what let an empty GENERAL_INFO section on a REFUSED record be marked
            // SYNCED and silently dropped.
            //
            // Known limitation: callers treat false as "retry in the background", and a section
            // that structurally produces an empty payload can never produce a non-empty one, so
            // this record retries on every sweep and keeps an unsynced badge. That is deliberate
            // for now - a visibly stuck record is recoverable, a silently discarded refusal is
            // not - but the right fix is upstream: stop creating REFUSED records with no
            // answers, or give the caller a distinct terminal "nothing to send" outcome instead
            // of reusing the failure value.
            Timber.e("submitSectionBulk: sectionId=$sectionId built an empty payload, nothing sent; leaving UNSYNCED (will retry - see comment)")
            return false
        }

        val jwt = preferenceDao.getJWTAmritToken()
        val authHeader = jwt ?: ""

        val success = try {
            val apiResponse = amritApiService.submitBulkCounselling(authHeader, listOf(payload))
            val statusCode = apiResponse.code()
            Timber.d("submitSectionBulk: sectionId=$sectionId, httpStatus=$statusCode")

            if (statusCode == 200) {
                val responseString = apiResponse.body()?.string()
                if (responseString != null) {
                    val jsonObj = org.json.JSONObject(responseString)
                    val isSuccess = jsonObj.optBoolean("success", false)
                    if (isSuccess) {
                        Timber.d("submitSectionBulk: sectionId=$sectionId success")
                        true
                    } else {
                        Timber.e("submitSectionBulk: sectionId=$sectionId failed: success=false")
                        false
                    }
                } else {
                    Timber.e("submitSectionBulk: sectionId=$sectionId failed: body is null")
                    false
                }
            } else {
                Timber.e("submitSectionBulk: sectionId=$sectionId failed: status=$statusCode")
                false
            }
        } catch (e: Exception) {
            Timber.e(e, "submitSectionBulk: sectionId=$sectionId error")
            false
        }

        if (success) {
            responseDao.updateSectionResponse(
                sectionResponse.sectionResponse.copy(
                    completedAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        return success
    }

    private data class SectionClassification(
        val finalSectionId: Int?,
        // Non-GENERAL_INFO sections other than finalSectionId, ordered by sectionOrder. These
        // must already be synced via submitBulk before finalSectionId's complete call can fire.
        val nonFinalSectionIdsInOrder: List<Int>
    )

    // GENERAL_INFO (refusal) is a separate, out-of-scope flow left on its own path in
    // syncUnsyncedRecords — this only classifies the main stepper sections.
    private fun classifySections(sections: List<FormSectionWithQuestions>): SectionClassification {
        val stepperSections = sections
            .filter { it.section.sectionPhase != "GENERAL_INFO" }
            .sortedBy { it.section.sectionOrder }
        val finalSectionId = stepperSections.lastOrNull()?.section?.sectionId
        val nonFinalSectionIdsInOrder = stepperSections
            .filter { it.section.sectionId != finalSectionId }
            .map { it.section.sectionId }
        return SectionClassification(finalSectionId, nonFinalSectionIdsInOrder)
    }

    // Serializes syncUnsyncedRecords(): it runs from CounsellingSyncWorker (on save)
    // and from the push chain, and overlapping runs would POST the same responses twice.
    private val syncMutex = Mutex()

    override suspend fun syncUnsyncedRecords(): Boolean = syncMutex.withLock {
        syncUnsyncedRecordsLocked()
    }

    private suspend fun syncUnsyncedRecordsLocked(): Boolean {
        // PR 6: a debug dump of every response (with all section/question rows, and beneficiary
        // ids in the log) ran here on every sync; removed.
        Timber.d("syncUnsyncedRecords: querying unsynced records...")
        val unsynced = responseDao.getUnsyncedFormResponsesForTypes(
            listOf(FormType.TB_COUNSELLING_V2.name, FormType.TB_COUNSELLING.name)
        )
        Timber.d("syncUnsyncedRecords: found ${unsynced.size} unsynced records")
        if (unsynced.isNotEmpty()) {
            val unsyncedDetails = unsynced.map {
                "UnsyncedResponse[id=${it.formResponse.responseId}, benId=${it.formResponse.beneficiaryId}, status=${it.formResponse.status}]"
            }
            Timber.d("syncUnsyncedRecords: unsynced records details: $unsyncedDetails")
        }
        if (unsynced.isEmpty()) {
            org.piramalswasthya.stoptb.helpers.logSyncModule("COUNSELLING", "PUSH",
                "NO_PENDING_DATA", "selectedUnsynced" to 0)
            return true
        }

        val officerId = preferenceDao.getLoggedInUser()?.userId?.toLong() ?: DEFAULT_OFFICER_ID
        val jwt = preferenceDao.getJWTAmritToken()
        val authHeader = jwt ?: ""
        var allSuccess = true
        var syncedRecords = 0

        for (resp in unsynced) {
            val responseId = resp.formResponse.responseId
            if (resp.formResponse.beneficiaryId <= 0L) {
                // Saved before the beneficiary was registered; it goes out once the
                // registration re-points it to the real ID.
                Timber.d("syncUnsyncedRecords: responseId=$responseId waiting for beneficiary registration")
                continue
            }
            val formDef = metadataDao.getFormDefinitionByVersionId(resp.formResponse.formVersionId)

            // General Info refusal now pushes via submitBulk (not complete), reusing the same
            // single-section submitSectionBulk() used by the main stepper's non-final sections.
            if (resp.formResponse.status == "REFUSED") {
                val activeVersion = formDef?.versions?.find { it.version.versionId == resp.formResponse.formVersionId }
                val generalInfoSectionId = activeVersion?.sections
                    ?.find { it.section.sectionPhase == "GENERAL_INFO" }?.section?.sectionId

                val recordSuccess = if (generalInfoSectionId != null) {
                    submitSectionBulk(responseId, generalInfoSectionId)
                } else {
                    Timber.e("syncUnsyncedRecords: no GENERAL_INFO section found for responseId=$responseId")
                    false
                }

                if (recordSuccess) {
                    if (responseDao.markSyncedIfUnchanged(resp.formResponse.responseId, resp.formResponse.updatedAt) > 0) {
                        syncedRecords++
                        SyncDailyStore.record("COUNSELLING", listOf(responseId), "PUSH", "SUCCESS")
                    }
                } else {
                    allSuccess = false
                    SyncDailyStore.record("COUNSELLING", listOf(responseId), "PUSH", "FAILURE", "COUNSELLING_REFUSAL_NOT_ACKNOWLEDGED")
                }
                continue
            }

            val activeVersion = formDef?.versions?.find { it.version.versionId == resp.formResponse.formVersionId }
            val classification = classifySections(activeVersion?.sections ?: emptyList())
            val finalSectionId = classification.finalSectionId

            var nonFinalSuccess = true
            for (sectionId in classification.nonFinalSectionIdsInOrder) {
                val sectionResponse = resp.sectionResponses.find { it.sectionResponse.sectionId == sectionId }
                val hasAnswers = sectionResponse?.questionResponses?.isNotEmpty() == true
                val alreadySynced = sectionResponse?.sectionResponse?.completedAt != null
                if (!hasAnswers || alreadySynced) continue

                Timber.d("syncUnsyncedRecords: catching up sectionId=$sectionId for responseId=$responseId")
                if (!submitSectionBulk(responseId, sectionId)) {
                    nonFinalSuccess = false
                    break
                }
            }

            if (!nonFinalSuccess) {
                allSuccess = false
                SyncDailyStore.record("COUNSELLING", listOf(responseId), "PUSH", "FAILURE", "SECTION_UPLOAD_NOT_ACKNOWLEDGED")
                continue
            }

            val finalSectionReached = resp.formResponse.status != "DRAFT"
            if (!finalSectionReached || finalSectionId == null || resp.formResponse.syncStatus == "SYNCED") {
                continue
            }

            val payload = PayloadBuilder.buildBulkPayload(resp, formDef, officerId, sectionIdFilter = finalSectionId)
            val recordSuccess = executeCompleteCounselling(authHeader, payload, "responseId=$responseId, sectionId=$finalSectionId")

            if (recordSuccess) {
                if (responseDao.markSyncedIfUnchanged(resp.formResponse.responseId, resp.formResponse.updatedAt) > 0) {
                    syncedRecords++
                    SyncDailyStore.record("COUNSELLING", listOf(responseId), "PUSH", "SUCCESS")
                }

                val finalSectionResponse = resp.sectionResponses.find { it.sectionResponse.sectionId == finalSectionId }
                if (finalSectionResponse != null) {
                    responseDao.updateSectionResponse(
                        finalSectionResponse.sectionResponse.copy(completedAt = System.currentTimeMillis())
                    )
                }
            } else {
                allSuccess = false
                SyncDailyStore.record("COUNSELLING", listOf(responseId), "PUSH", "FAILURE", "COUNSELLING_COMPLETE_NOT_ACKNOWLEDGED")
            }
        }

        org.piramalswasthya.stoptb.helpers.logSyncModule("COUNSELLING", "PUSH",
            if (!allSuccess) "PARTIAL_FAILURE" else if (syncedRecords < unsynced.size) "DEFERRED" else "SUCCESS",
            "selectedUnsynced" to unsynced.size, "locallyMarkedSynced" to syncedRecords,
            "remaining" to unsynced.size - syncedRecords)
        return allSuccess
    }

    private suspend fun executeCompleteCounselling(
        authHeader: String,
        payload: CounsellingBulkSubmitRequest,
        logLabel: String
    ): Boolean {
        return try {
            try {
                val jsonPayload = com.google.gson.Gson().toJson(payload)
                Timber.d("Amrit push complete payload ($logLabel): $jsonPayload")
            } catch (e: Exception) {
                Timber.e(e, "Failed to serialize complete payload to JSON for logging ($logLabel)")
            }

            val apiResponse = amritApiService.completeCounselling(authHeader, payload)
            val statusCode = apiResponse.code()
            Timber.d("Amrit push complete response ($logLabel): httpStatus=$statusCode")

            if (statusCode == 200) {
                val responseString: String? = apiResponse.body()?.string()
                if (responseString != null) {
                    val jsonObj = org.json.JSONObject(responseString)
                    val isSuccess = jsonObj.optBoolean("success", false)
                    if (isSuccess) {
                        Timber.d("Amrit push complete success ($logLabel)")
                        true
                    } else {
                        Timber.e("Amrit push complete failed ($logLabel): success=false")
                        false
                    }
                } else {
                    Timber.e("Amrit push complete failed ($logLabel): body is null")
                    false
                }
            } else {
                Timber.e("Amrit push complete failed ($logLabel): status=$statusCode")
                false
            }
        } catch (e: Exception) {
            Timber.e(e, "Amrit push complete error ($logLabel)")
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override suspend fun fetchAndStoreCounsellingResponse(
        beneficiaryId: Long,
        formUuid: String
    ): Boolean {
        try {
            val formDef = metadataDao.getFormDefinition(FormType.TB_COUNSELLING_V2) ?: return false
            val activeVersion = formDef.versions.find { it.version.isActive }
                ?: formDef.versions.maxByOrNull { it.version.versionNumber }
                ?: return false
            val formVersionId = activeVersion.version.versionId

            val localResponse = responseDao.getFormResponseForBeneficiary(beneficiaryId, formVersionId)
            // hasLocalAnswers ~ Checks only for actual pre-submit screening answers, excluding General Info-only data.
            val hasLocalAnswers = localResponse?.sectionResponses?.any { sr ->
                sr.questionResponses.isNotEmpty() &&
                    activeVersion.sections.find { it.section.sectionId == sr.sectionResponse.sectionId }
                        ?.section?.sectionPhase == SectionPhase.PRE_SUBMIT.name
            } == true
            if (localResponse != null && localResponse.formResponse.syncStatus == "SYNCED" &&
                (localResponse.formResponse.status == "SUBMITTED" || localResponse.formResponse.status == "COMPLETE" || localResponse.formResponse.status == "COMPLETED" || localResponse.formResponse.status == "REFUSED") &&
                hasLocalAnswers
            ) {
                Timber.d("fetchAndStoreCounsellingResponse: Synced response with answers already exists locally. Skipping fetch to preserve data.")
                return true
            }

            val beneficiary = db.benDao.getBen(beneficiaryId)
            val villageId = beneficiary?.locationRecord?.village?.id
            val providerServiceMapId = preferenceDao.getLoggedInUser()?.serviceMapId

            val jwt = preferenceDao.getJWTAmritToken() ?: return false
            val response = amritApiService.getBeneficiaryFormResponses(
                jwtToken = jwt,
                beneficiaryId = beneficiaryId,
                formUuid = formUuid,
                villageId = villageId,
                providerServiceMapId = providerServiceMapId
            )
            if (!response.isSuccessful) return false
            val apiResponses = response.body()?.data
            if (apiResponses.isNullOrEmpty()) return false

            storeCounsellingResponse(beneficiaryId, activeVersion, apiResponses.first())
            return true
        } catch (e: Exception) {
            Timber.e(e, "fetchAndStoreCounsellingResponse failed for benId=$beneficiaryId")
            return false
        }
    }

    // Saves one server counselling response, with its answers and the derived status (refused,
    // sections filled, total sections), against the active version. Used by the per-beneficiary
    // fetch above and by the changes feed. A local UNSYNCED response is never replaced.
    private suspend fun storeCounsellingResponse(
        beneficiaryId: Long,
        activeVersion: FormVersionWithSections,
        apiResponse: ServerCounsellingResponseDto
    ) {
        val formVersionId = activeVersion.version.versionId
        db.withTransaction {
            // Preserve any locally edited (UNSYNCED) responses — do not overwrite them
            // with server data, as that would permanently discard unsaved user edits.
            val unsyncedLocal = responseDao.getUnsyncedResponseForBeneficiary(beneficiaryId, formVersionId)
            if (unsyncedLocal != null) return@withTransaction

            val existingCreatedAt = responseDao.getFormResponseForBeneficiary(beneficiaryId, formVersionId)
                ?.formResponse?.createdAt

            responseDao.deleteFormResponseForBeneficiary(beneficiaryId, formVersionId)

            val serverDate: Long? = try {
                apiResponse.submittedAt?.let { OffsetDateTime.parse(it).toInstant().toEpochMilli() }
            } catch (e: Exception) {
                Timber.w(e, "storeCounsellingResponse: failed to parse submittedAt=${apiResponse.submittedAt}")
                null
            }

            val questionsMap = activeVersion.sections
                .flatMap { it.questions }
                .filter { it.question.serverQuestionId != null }
                .associateBy { it.question.serverQuestionId!! }

            val optionsMap = mutableMapOf<Pair<Int, Int>, Int>()
            activeVersion.sections.forEach { sec ->
                sec.questions.forEach { qDetails ->
                    val serverQId = qDetails.question.serverQuestionId
                    if (serverQId != null) {
                        qDetails.options.forEach { optDetails ->
                            val serverOptId = optDetails.option.serverOptionId
                            if (serverOptId != null) {
                                optionsMap[Pair(serverQId, serverOptId)] = optDetails.option.optionId
                            }
                        }
                    }
                }
            }

            val formResponse = FormResponseEntity(
                beneficiaryId = beneficiaryId,
                backendResponseId = apiResponse.responseId,
                formVersionId = activeVersion.version.versionId,
                status = "SUBMITTED",
                lastVisitedSectionId = null,
                syncStatus = "SYNCED",
                syncedAt = System.currentTimeMillis(),
                createdAt = serverDate ?: existingCreatedAt ?: System.currentTimeMillis()
            )
            val responseId = responseDao.insertFormResponse(formResponse)

            val sectionResponses = activeVersion.sections.map {
                SectionResponseEntity(
                    formResponseId = responseId,
                    sectionId = it.section.sectionId
                )
            }
            responseDao.insertSectionResponses(sectionResponses)

            val insertedSections = responseDao.getFormResponseById(responseId)?.sectionResponses ?: emptyList()
            val sectionIdToResponseIdMap = insertedSections.associate {
                it.sectionResponse.sectionId to it.sectionResponse.sectionResponseId
            }

            val questionResponsesToInsert = mutableListOf<QuestionResponseEntity>()
            var hasPostSubmitAnswers = false
            val answeredSectionIds = mutableSetOf<Int>()

            apiResponse.sections.forEach { apiSec ->
                val sectionId = apiSec.sectionId
                val sectionDef = activeVersion.sections.find { it.section.sectionId == sectionId }
                if (sectionDef != null) {
                    val sectionResponseId = sectionIdToResponseIdMap[sectionId]
                    if (sectionResponseId != null) {
                        if (apiSec.answers.isNotEmpty()) {
                            answeredSectionIds.add(sectionId)
                        }
                        if (sectionDef.section.sectionPhase == "POST_SUBMIT" && apiSec.answers.isNotEmpty()) {
                            hasPostSubmitAnswers = true
                        }

                        apiSec.answers.forEach { apiAns ->
                            val serverQId = apiAns.questionId
                            val qDetails = questionsMap[serverQId]
                            if (qDetails != null) {
                                val qId = qDetails.question.questionId

                                val serverOptId = apiAns.optionId
                                val localOptId = if (serverOptId != null) {
                                    optionsMap[Pair(serverQId, serverOptId)]
                                } else {
                                    null
                                }

                                questionResponsesToInsert.add(
                                    QuestionResponseEntity(
                                        sectionResponseId = sectionResponseId,
                                        questionId = qId,
                                        optionId = localOptId,
                                        answerText = apiAns.answerText
                                    )
                                )
                            } else {
                                Timber.w("storeCounsellingResponse: No local question found for serverQuestionId=$serverQId")
                            }
                        }
                    }
                } else {
                    Timber.w("storeCounsellingResponse: No local section found for serverSectionId=$sectionId")
                }
            }

            if (questionResponsesToInsert.isNotEmpty()) {
                responseDao.insertQuestionResponses(questionResponsesToInsert)
            }

            insertedSections
                .filter { it.sectionResponse.sectionId in answeredSectionIds }
                .forEach { sr ->
                    responseDao.updateSectionResponse(
                        sr.sectionResponse.copy(completedAt = serverDate ?: System.currentTimeMillis())
                    )
                }

            val preSubmitSectionIds = activeVersion.sections
                .filter { it.section.sectionPhase == "PRE_SUBMIT" }
                .map { it.section.sectionId }
            val allPreSubmitAnswered = preSubmitSectionIds.isNotEmpty() &&
                    preSubmitSectionIds.all { it in answeredSectionIds }

            // Determines SUBMITTED status only when actual PRE_SUBMIT screening answers are complete.
            val finalStatus = when {
                apiResponse.status?.uppercase() == "REFUSED" -> "REFUSED"
                hasPostSubmitAnswers || apiResponse.status?.uppercase() == "COMPLETE" || apiResponse.status?.uppercase() == "COMPLETED" -> "COMPLETE"
                allPreSubmitAnswered -> "SUBMITTED"
                else -> "DRAFT"
            }

            responseDao.updateFormResponse(
                formResponse.copy(
                    responseId = responseId,
                    status = finalStatus,
                    sectionsFilled = preSubmitSectionIds.count { it in answeredSectionIds },
                    totalSections = preSubmitSectionIds.size
                )
            )
        }
    }

    override suspend fun getCompletedBeneficiaries(): List<CompletedBeneficiaryStatus>? {
        if (!preferenceDao.isChangesFeedActive()) return fetchAndStoreCompletedBeneficiaries()
        val versionId = metadataDao.getFormDefinition(FormType.TB_COUNSELLING_V2)?.let { def ->
            (def.versions.find { it.version.isActive } ?: def.versions.maxByOrNull { it.version.versionNumber })
                ?.version?.versionId
        } ?: return emptyList()
        // PR 6: only the response rows are needed; this used to load every response with all its
        // section and question rows (the Confirmed list calls it on each visit).
        return responseDao.getLiveResponsesForVersion(versionId)
            .map {
                CompletedBeneficiaryStatus(
                    beneficiaryId = it.beneficiaryId,
                    sectionsFilled = it.sectionsFilled ?: 0,
                    totalSections = it.totalSections ?: 0,
                    refused = it.status == "REFUSED"
                )
            }
    }

    override suspend fun applyFeedCounsellingResponses(responses: List<ServerCounsellingResponseDto>) {
        if (responses.isEmpty()) return
        val formDef = metadataDao.getFormDefinition(FormType.TB_COUNSELLING_V2) ?: return
        val activeVersion = formDef.versions.find { it.version.isActive }
            ?: formDef.versions.maxByOrNull { it.version.versionNumber }
            ?: return
        responses.groupBy { it.beneficiaryId }.forEach { (beneficiaryId, forBen) ->
            storeCounsellingResponse(beneficiaryId, activeVersion, forBen.maxBy { it.responseId })
        }
    }

    override suspend fun fetchAndStoreCompletedBeneficiaries(): List<CompletedBeneficiaryStatus>? {
        try {
            val jwt = preferenceDao.getJWTAmritToken()
            val authHeader = jwt ?: run {
                Timber.w("fetchAndStoreCompletedBeneficiaries: JWT token is null")
                return null
            }
            val user = preferenceDao.getLoggedInUser() ?: run {
                Timber.w("fetchAndStoreCompletedBeneficiaries: Logged-in user is null")
                return null
            }
            val villageId = preferenceDao.getLocationRecord()?.village?.id ?: run {
                Timber.w("fetchAndStoreCompletedBeneficiaries: LocationRecord/Village is null")
                return null
            }
            val providerServiceMapId = user.serviceMapId
            val response = amritApiService.getCompletedBeneficiaries(
                authHeader = authHeader,
                formType = FormType.TB_COUNSELLING_V2.name,
                villageId = villageId,
                providerServiceMapId = providerServiceMapId
            )
            if (response.isSuccessful) {
                val statuses = response.body()?.data ?: return null

                var formDef = metadataDao.getFormDefinition(FormType.TB_COUNSELLING_V2)
                if (formDef == null) {
                    downloadAndStoreAllForms()
                    formDef = metadataDao.getFormDefinition(FormType.TB_COUNSELLING_V2)
                }
                val activeVersion = formDef?.versions?.find { it.version.isActive }
                    ?: formDef?.versions?.maxByOrNull { it.version.versionNumber }
                val versionId = activeVersion?.version?.versionId

                val excludedBenIds = mutableSetOf<Long>()
                if (versionId != null) {
                    val statusesByBenId = statuses.groupBy { it.beneficiaryId }
                    db.withTransaction {
                        for ((benId, items) in statusesByBenId) {
                            val item = items.find { it.refused } ?: items.first()
                            Timber.d("fetchAndStoreCompletedBeneficiaries: benId=$benId, entries=${items.size}, chosen refused=${item.refused}, sectionsFilled=${item.sectionsFilled}, totalSections=${item.totalSections}")
                            // Excludes untouched beneficiaries from counselling status and Room records unless already present.
                            if (!item.refused && item.sectionsFilled == 0) {
                                excludedBenIds.add(benId)
                                continue
                            }
                            val newStatus = when {
                                item.refused -> "REFUSED"
                                item.totalSections > 0 && item.sectionsFilled == item.totalSections -> "COMPLETE"
                                else -> null // in-progress: keep whatever local status already exists
                            }
                            val existing = responseDao.getFormResponseForBeneficiary(benId, versionId)
                            if (existing == null) {
                                responseDao.insertFormResponse(
                                    FormResponseEntity(
                                        beneficiaryId = benId,
                                        formVersionId = versionId,
                                        status = newStatus ?: "DRAFT",
                                        syncStatus = "SYNCED",
                                        syncedAt = System.currentTimeMillis(),
                                        lastVisitedSectionId = null,
                                        sectionsFilled = item.sectionsFilled,
                                        totalSections = item.totalSections
                                    )
                                )
                            } else if (existing.formResponse.syncStatus != "SYNCED") {
                                // Local edits not yet pushed: leave the row alone (its status
                                // must not be overwritten and the row must not be marked SYNCED).
                                Timber.d("fetchAndStoreCompletedBeneficiaries: benId=$benId has unsynced local changes, not overwritten")
                            } else {
                                val currentFr = existing.formResponse
                                if (newStatus == null ||
                                    currentFr.status == newStatus ||
                                    (newStatus == "COMPLETE" && currentFr.status == "COMPLETED")
//                                    // Never let this list-level reconciliation downgrade an
//                                    // already-known REFUSED status — it's a terminal state
//                                    // established via the more reliable per-section detail fetch
//                                    // (fetchAndStoreCounsellingResponse), and this endpoint's
//                                    // own refused flag can be wrong for the same beneficiary.
//                                    (currentFr.status == "REFUSED" && newStatus != "REFUSED")
                                ) {
                                    responseDao.updateFormResponse(
                                        currentFr.copy(
                                            sectionsFilled = item.sectionsFilled,
                                            totalSections = item.totalSections
                                        )
                                    )
                                } else {
                                    responseDao.updateFormResponse(
                                        currentFr.copy(
                                            status = newStatus,
                                            syncStatus = "SYNCED",
                                            syncedAt = System.currentTimeMillis(),
                                            sectionsFilled = item.sectionsFilled,
                                            totalSections = item.totalSections
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                return statuses.filterNot { it.beneficiaryId in excludedBenIds }
            } else {
                Timber.w("fetchAndStoreCompletedBeneficiaries failed: status code ${response.code()}")
                return null
            }
        } catch (e: Exception) {
            Timber.e(e, "fetchAndStoreCompletedBeneficiaries exception")
            return null
        }
    }

    override suspend fun revertFormStatus(responseId: Long, status: String) {
        db.withTransaction {
            val formResponseWithDetails = responseDao.getFormResponseById(responseId)
            if (formResponseWithDetails != null) {
                responseDao.updateFormResponse(
                    formResponseWithDetails.formResponse.copy(
                        status = status,
                        syncStatus = "UNSYNCED",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    override suspend fun getLocalPreSubmitFilledCounts(): Map<Long, Int> {
        val raw = responseDao.getLocalPreSubmitFilledCounts()
        Timber.d("getLocalPreSubmitFilledCounts: ${raw.map { "benId=${it.beneficiaryId} filledCount=${it.filledCount}" }}")
        return raw.associate { it.beneficiaryId to it.filledCount }
    }

    companion object {
        private const val DEFAULT_OFFICER_ID = 501L
    }
}
