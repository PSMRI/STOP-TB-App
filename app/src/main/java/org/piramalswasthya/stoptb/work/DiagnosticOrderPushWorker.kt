package org.piramalswasthya.stoptb.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.model.OrderStatus
import org.piramalswasthya.stoptb.repositories.TBRepo
import org.piramalswasthya.stoptb.repositories.tb.Reorder
import org.piramalswasthya.stoptb.repositories.tb.orderStatusFor
import timber.log.Timber

// Creates a single diagnostic order (order/push) in the background. This used to be an awaited,
// inline call from TBScreeningFormViewModel's save flow — when the device/camp hub is
// unreachable, that call can block for up to the configured 60s OkHttp timeout, stalling form
// submission for as long as QA reported (40-60s+, one call per referred test type). createOrder()
// already writes PENDING/FAILED status and beneficiary flags internally on its own, same as it
// did when called inline, so offloading it here doesn't change any downstream logic — it only
// stops it from blocking the caller.
@HiltWorker
class DiagnosticOrderPushWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val tbRepo: TBRepo,
) : CoroutineWorker(appContext, params) {

    companion object {
        const val name = "DiagnosticOrderPushWorker"
        const val KEY_BEN_ID = "ben_id"
        const val KEY_TEST_TYPE = "test_type"
        const val KEY_REORDER = "reorder"
        const val KEY_REPLACING_ORDER_ID = "replacing_order_id"
        const val KEY_KEEP_ORDER_ON_FAILURE = "keep_order_on_failure"
    }

    override suspend fun doWork(): Result {
        val benId = inputData.getLong(KEY_BEN_ID, -1L)
        val testType = inputData.getString(KEY_TEST_TYPE)
        if (benId <= 0 || testType.isNullOrBlank()) {
            Timber.e("DiagnosticOrderPushWorker: missing benId/testType input")
            return Result.failure()
        }
        return try {
            withContext(Dispatchers.IO) {
                val reorder = if (inputData.getBoolean(KEY_REORDER, false)) {
                    Reorder(
                        replacingOrderId = inputData.getString(KEY_REPLACING_ORDER_ID),
                        keepOrderOnFailure = inputData.getBoolean(KEY_KEEP_ORDER_ON_FAILURE, false)
                    )
                } else null
                val response = tbRepo.createOrder(benId, testType, reorder = reorder)
                // Poll only when the server made a device order (PENDING); a manual one is MANUAL_ENTRY.
                val awaitsDevice = response is NetworkResponse.Success &&
                    tbRepo.getTBDiagnosticsById(benId)?.orderStatusFor(testType)
                        .equals(OrderStatus.PENDING.name, ignoreCase = true)
                if (awaitsDevice) {
                    WorkerUtils.triggerDiagnosticResultPollWorker(appContext)
                }
                // createOrder() already handles a business-level push failure on its own (writes
                // FAILED status internally, surfaced via the existing "Retry Referral" action) —
                // that's a successfully-completed unit of work from this worker's point of view,
                // not a crash, so this stays Result.success() even when response is an Error.
                // WorkManager cancels every remaining .then() item in the chain once one item
                // reports failure() — returning failure() here for a handled business error
                // would silently drop a chained sibling push (e.g. TrueNat queued after X-ray)
                // instead of letting it run.
                Result.success()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Let WorkManager's own cancellation (work stopped/replaced, constraints no longer
            // met) propagate normally instead of being reported as a failure.
            throw e
        } catch (e: Exception) {
            Timber.e(e, "DiagnosticOrderPushWorker failed for benId=$benId testType=$testType")
            Result.failure()
        }
    }
}
