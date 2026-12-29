package org.piramalswasthya.stoptb.repositories.tb

import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.model.MtbResult
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.model.TBDiagnosticsCache
import org.piramalswasthya.stoptb.model.TBSuspectedCache
import org.piramalswasthya.stoptb.repositories.asValidOrderId
import timber.log.Timber

// Pure mapping TB_DIAGNOSTICS -> TB_SUSPECTED; DiagnosticOrderRepo.syncTBSuspectedFromDiagnostics does the I/O.

/**
 * The TB_SUSPECTED row [diag] implies for this beneficiary, given the current row [existing],
 * with its syncState already decided; null when nothing changes. Pure: no database access.
 */
internal fun suspectedFromDiagnostics(
    existing: TBSuspectedCache?,
    benId: Long,
    diag: TBDiagnosticsCache,
    reasonForRefusalMDRRIF: String? = null
): TBSuspectedCache? {
    // TB_SUSPECTED.isSputumCollected still means "referred" (a separate, unrelated table
    // from TB_DIAGNOSTICS' own isSputumCollected, which was repurposed to mean "sample
    // physically collected") — so this reads diag.isReferredForSputum, not diag.isSputumCollected.
    val mappedIsSputumCollected = when {
        diag.isReferredForSputum == false ||
        diag.reasonForDenialSputum != null -> false

        diag.reasonNotConductedNaat != null ||
        diag.isReferredForSputum == true ||
        !diag.trueNatOrderId.isNullOrBlank() -> true

        else -> existing?.isSputumCollected
    }

    val mappedSputumSubmittedAt = when {
        mappedIsSputumCollected == false -> null
        mappedIsSputumCollected == true -> diag.sputumSubmittedAt ?: existing?.sputumSubmittedAt ?: "TB Screening Camp"
        else -> existing?.sputumSubmittedAt
    }

    val naatResLocal = diag.naatResult
    // The current MTB order has no MTB result (waiting, INVALID, CLOSED or FAILED). A new order is a
    // new test: earlier MTB / RIF results no longer apply and the beneficiary is not TB confirmed
    // until its result arrives (a positive liquid culture still confirms). No MTB order: keep stored.
    val mtbOrderHasNoResult = naatResLocal.isNullOrBlank() && diag.trueNatOrderId.asValidOrderId() != null
    val mappedSputumTestResult = when {
        !naatResLocal.isNullOrBlank() -> {
            val clean = naatResLocal.trim().lowercase()
            when {
                clean.contains("not detected") || clean.contains("negative") -> "TB Negative"
                clean.contains("detected") || clean.contains("positive") -> "TB Positive"
                else -> null
            }
        }
        mtbOrderHasNoResult -> null
        else -> existing?.sputumTestResult
    }

    val mappedIsChestXRayDone = when {
        // Unlike sputum's mappedIsSputumCollected above, both CLOSED sub-cases
        // (declined, or not-conducted via reasonNotConductedChestXray already checked
        // below in this same branch) legitimately map to the same outcome here — a
        // closed X-ray order always means the chest X-ray itself was not done.
        diag.xrayOrderStatus.equals("CLOSED", ignoreCase = true) ||
        diag.isReferredForDigitalChestXray == false ||
        diag.reasonNotConductedChestXray != null -> false

        diag.isChestXRayDone == true ||
        !diag.xrayOrderId.isNullOrBlank() -> true

        else -> existing?.isChestXRayDone
    }

    val mappedChestXRayResult = when {
        diag.xrayOrderStatus.equals("COMPLETED", ignoreCase = true) && diag.chestXRayResult != null -> {
            diag.chestXRayResult
        }
        else -> diag.chestXRayResult ?: existing?.chestXRayResult
    }

    // The server's result wins: once MTB is known and not positive, or absent
    // (mtbOrderHasNoResult), no RIF result applies, even one TB_SUSPECTED held before.
    val mtbKnownNotPositive = mtbOrderHasNoResult ||
        MtbResult.fromResultText(diag.naatResult).let { it != null && it != MtbResult.TB_POSITIVE }
    val currentOrderCarriesRif = diag.trueNatOrderId.asValidOrderId() != null &&
        diag.rifOrderId == diag.trueNatOrderId
    val mappedMdrRifResult = when {
        mtbKnownNotPositive -> null
        diag.rifOrderStatus.equals("COMPLETED", ignoreCase = true) && diag.trueNatRifResult != null -> {
            when {
                diag.trueNatRifResult.equals("Rif Resistance Detected", ignoreCase = true) ||
                diag.trueNatRifResult.equals("DR TB", ignoreCase = true) -> "DR TB"
                diag.trueNatRifResult.equals("Rif Resistance Not Detected", ignoreCase = true) ||
                diag.trueNatRifResult.equals("Non DR TB", ignoreCase = true) -> "Non DR TB"
                diag.trueNatRifResult.equals("Indeterminate", ignoreCase = true) -> "Indeterminate"
                else -> diag.trueNatRifResult
            }
        }
        // Combined order: the current MTB order carries its own RIF test, so an earlier order's RIF
        // result must not stand in for it. Legacy separate MDR_RIF orders keep the fallback.
        currentOrderCarriesRif -> diag.trueNatRifResult
        else -> diag.trueNatRifResult ?: existing?.mdrRifResult
    }

    val mappedIsDRTBConfirmed = when {
        mappedMdrRifResult == "DR TB" -> true
        mappedMdrRifResult == "Non DR TB" || mappedMdrRifResult == "Indeterminate" -> false
        mtbKnownNotPositive -> false
        currentOrderCarriesRif -> false
        else -> existing?.isDRTBConfirmed
    }

    // Built from `existing` without touching syncState, so a structural comparison
    // against `existing` tells us whether anything actually changed. Without this guard,
    // every diagnostic poll (which runs every 60s while a device order is in progress)
    // would unconditionally flip an already-synced record back to UNSYNCED.
    val provisionalCache = (existing ?: TBSuspectedCache(benId = benId, visitLabel = "Visit 1")).copy(
        hasSymptoms = true,
        isChestXRayDone = mappedIsChestXRayDone,
        chestXRayResult = mappedChestXRayResult,
        isSputumCollected = mappedIsSputumCollected,
        sputumSubmittedAt = mappedSputumSubmittedAt,
        isNaatConducted = diag.isNaatConducted ?: existing?.isNaatConducted,
        naatResult = if (mtbOrderHasNoResult) null else diag.naatResult ?: existing?.naatResult,
        // A previous X-ray order's "not conducted" reason stays only while the current X-ray
        // order is CLOSED (as for MTB and RIF).
        reasonForRefusalXray = diag.reasonNotConductedChestXray
            ?: if (diag.xrayOrderId.asValidOrderId() != null &&
                !diag.xrayOrderStatus.equals(OrderStatus.CLOSED.name, ignoreCase = true)
            ) null else existing?.reasonForRefusalXray,
        // A previous order's "sputum not collected" reason stays only while the current MTB order is
        // CLOSED without a result.
        reasonForRefusalSputum = diag.reasonForDenialSputum
            ?: if (diag.trueNatOrderId.asValidOrderId() != null &&
                (!diag.trueNatOrderStatus.equals(OrderStatus.CLOSED.name, ignoreCase = true) ||
                    !naatResLocal.isNullOrBlank())
            ) null else existing?.reasonForRefusalSputum,
        // A previous order's "MTB not conducted" reason stays only while the current MTB order is CLOSED.
        reasonForRefusalMTB = diag.reasonNotConductedNaat
            ?: if (diag.trueNatOrderId.asValidOrderId() != null &&
                !diag.trueNatOrderStatus.equals(OrderStatus.CLOSED.name, ignoreCase = true)
            ) null else existing?.reasonForRefusalMTB,
        // The stored reason stays only while the current MTB order's RIF test is closed; a new MTB
        // order or a RIF still to come must not inherit the previous order's reason.
        reasonForRefusalMDRRIF = reasonForRefusalMDRRIF
            ?: formatNotConductedReason(diag.reasonNotConductedRif, diag.reasonNotConductedRifOther)
            ?: if (!diag.trueNatOrderId.isNullOrBlank() &&
                !diag.rifOrderStatus.equals(OrderStatus.CLOSED.name, ignoreCase = true)
            ) null else existing?.reasonForRefusalMDRRIF,
        mdrRifResult = mappedMdrRifResult,
        isDRTBConfirmed = mappedIsDRTBConfirmed,
        // Confirmed by an MTB Positive or a positive liquid culture, as on TB_DIAGNOSTICS
        // (formRowOverStored / mergeTrueNatOrder).
        isTBConfirmed = mappedSputumTestResult == "TB Positive" ||
            isLiquidCulturePositive(diag.liquidCultureResult ?: existing?.liquidCultureResult),
        isConfirmed = mappedSputumTestResult == "TB Positive" ||
            isLiquidCulturePositive(diag.liquidCultureResult ?: existing?.liquidCultureResult),
        sputumTestResult = mappedSputumTestResult,
        // TB_SUSPECTED's own copy of these fields stayed null for any beneficiary referred via
        // the quick-entry screen (which only writes them onto TB_DIAGNOSTICS), even though
        // TB_SUSPECTED has its own push to the backend (saveTBSuspectedData).
        recommendedForLiquidCultureTest = diag.recommendedForLiquidCultureTest ?: existing?.recommendedForLiquidCultureTest,
        isLiquidCultureConducted = diag.isLiquidCultureConducted ?: existing?.isLiquidCultureConducted,
        liquidCultureResult = diag.liquidCultureResult ?: existing?.liquidCultureResult
    )

    // hasSymptoms is deliberately always forced true above (this function only runs off
    // the back of a diagnostic test, which implies symptomatic), but the server's getAll
    // response sometimes omits the field entirely, which toCache() then defaults back to
    // false on the next pull. Normalize it here so that server-side quirk alone can't
    // masquerade as a real change and defeat the guard below on every poll.
    val normalizedExisting = existing?.copy(hasSymptoms = true)
    if (existing != null && provisionalCache == normalizedExisting) {
        return null
    }

    // hasSymptoms, isNaatConducted and naatResult live only on the tablet: the server's
    // tb_suspected has no columns for them, so they are dropped on upload and come back
    // false/null in the next changes-feed page. Re-deriving them here then looked like a
    // change every time, so the record was marked UNSYNCED, uploaded, pulled back without
    // them and marked again. Keep them locally, but only queue an upload when a field the
    // server stores has changed.
    if (existing != null &&
        provisionalCache.withoutTabletOnlyFields() == existing.withoutTabletOnlyFields()
    ) {
        return provisionalCache.copy(syncState = existing.syncState)
    }

    // Logged only here, where the row is really queued for upload: a change to tablet-only
    // fields alone (returned above with its sync state kept) is not.
    if (existing != null) {
        val diffs = suspectedChanges(existing, provisionalCache)
        Timber.w("TB_SUSPECTED_DIRTY: benId=$benId marking UNSYNCED (was ${existing.syncState}), diag.xrayOrderStatus=${diag.xrayOrderStatus} trueNatOrderStatus=${diag.trueNatOrderStatus} rifOrderStatus=${diag.rifOrderStatus}, changes=$diffs")
    } else {
        Timber.w("TB_SUSPECTED_DIRTY: benId=$benId creating new tb_suspected record from diagnostics")
    }

    return provisionalCache.copy(syncState = SyncState.UNSYNCED)
}

/** Field-by-field changes between two TB_SUSPECTED rows, for the dirty log. */
private fun suspectedChanges(existing: TBSuspectedCache, provisionalCache: TBSuspectedCache): List<String> = buildList {
    if (existing.hasSymptoms != provisionalCache.hasSymptoms) add("hasSymptoms: ${existing.hasSymptoms} -> ${provisionalCache.hasSymptoms}")
    if (existing.isChestXRayDone != provisionalCache.isChestXRayDone) add("isChestXRayDone: ${existing.isChestXRayDone} -> ${provisionalCache.isChestXRayDone}")
    if (existing.chestXRayResult != provisionalCache.chestXRayResult) add("chestXRayResult: changed")
    if (existing.isSputumCollected != provisionalCache.isSputumCollected) add("isSputumCollected: ${existing.isSputumCollected} -> ${provisionalCache.isSputumCollected}")
    if (existing.sputumSubmittedAt != provisionalCache.sputumSubmittedAt) add("sputumSubmittedAt: ${existing.sputumSubmittedAt} -> ${provisionalCache.sputumSubmittedAt}")
    if (existing.isNaatConducted != provisionalCache.isNaatConducted) add("isNaatConducted: ${existing.isNaatConducted} -> ${provisionalCache.isNaatConducted}")
    if (existing.naatResult != provisionalCache.naatResult) add("naatResult: changed")
    if (existing.reasonForRefusalXray != provisionalCache.reasonForRefusalXray) add("reasonForRefusalXray: changed")
    if (existing.reasonForRefusalSputum != provisionalCache.reasonForRefusalSputum) add("reasonForRefusalSputum: changed")
    if (existing.reasonForRefusalMTB != provisionalCache.reasonForRefusalMTB) add("reasonForRefusalMTB: changed")
    if (existing.reasonForRefusalMDRRIF != provisionalCache.reasonForRefusalMDRRIF) add("reasonForRefusalMDRRIF: changed")
    if (existing.mdrRifResult != provisionalCache.mdrRifResult) add("mdrRifResult: changed")
    if (existing.isDRTBConfirmed != provisionalCache.isDRTBConfirmed) add("isDRTBConfirmed: ${existing.isDRTBConfirmed} -> ${provisionalCache.isDRTBConfirmed}")
    if (existing.isTBConfirmed != provisionalCache.isTBConfirmed) add("isTBConfirmed: ${existing.isTBConfirmed} -> ${provisionalCache.isTBConfirmed}")
    if (existing.isConfirmed != provisionalCache.isConfirmed) add("isConfirmed: ${existing.isConfirmed} -> ${provisionalCache.isConfirmed}")
    if (existing.sputumTestResult != provisionalCache.sputumTestResult) add("sputumTestResult: changed")
    if (existing.recommendedForLiquidCultureTest != provisionalCache.recommendedForLiquidCultureTest) add("recommendedForLiquidCultureTest: ${existing.recommendedForLiquidCultureTest} -> ${provisionalCache.recommendedForLiquidCultureTest}")
    if (existing.isLiquidCultureConducted != provisionalCache.isLiquidCultureConducted) add("isLiquidCultureConducted: ${existing.isLiquidCultureConducted} -> ${provisionalCache.isLiquidCultureConducted}")
    if (existing.liquidCultureResult != provisionalCache.liquidCultureResult) add("liquidCultureResult: changed")
}
