package org.piramalswasthya.stoptb.work

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.ExistingWorkPolicy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.piramalswasthya.stoptb.repositories.isChangesFeedHealthy
import org.piramalswasthya.stoptb.repositories.isChangesFeedStarting
import org.piramalswasthya.stoptb.repositories.TBRepo
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.database.room.SyncState
import org.piramalswasthya.stoptb.helpers.NetworkResponse
import org.piramalswasthya.stoptb.repositories.tb.isRealOrderId
import org.piramalswasthya.stoptb.model.OrderStatus
import timber.log.Timber
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@HiltWorker
class DiagnosticResultPollWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val tbRepo: TBRepo,
    private val preferenceDao: PreferenceDao,
    private val pollSchedule: ResultPollSchedule,
) : CoroutineWorker(appContext, params) {

    companion object {
        const val name = "DiagnosticResultPollWorker"

        // Caps how many order/result requests run at once against the camp hub — a lightweight
        // local LAN server, not built to take dozens of simultaneous connections. Parallelizing
        // at all (instead of the previous one-by-one sequential loop) is what actually shortens
        // a busy cycle's wall-clock time; this cap just keeps that from overwhelming the hub.
        private const val MAX_CONCURRENT_POLLS = 4
        private const val DEVICE_CONFIG_MAX_AGE_MS = 10 * 60_000L
        private const val HUB_DOWN_RECHECK_SEC = 300L
    }

    private fun scheduleNextRun(delaySec: Long) {
        val workManager = WorkManager.getInstance(appContext)
        // A trigger that arrived during this run already queued the next cycle right behind it,
        // and that cycle schedules its own successor. Adding ours too would keep an extra cycle in
        // the chain for good. Called from doWork on Dispatchers.IO, so the blocking query is fine.
        val successorQueued = try {
            workManager.getWorkInfosForUniqueWork(name).get().any { info ->
                info.id != id && (info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED)
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not read DiagnosticResultPollWorker state; scheduling the next run anyway")
            false
        }
        if (successorQueued) {
            Timber.d("Next DiagnosticResultPollWorker run already queued; not adding another")
            return
        }
        Timber.d("Scheduling next DiagnosticResultPollWorker run in ${delaySec}s")
        val pollRequest = OneTimeWorkRequestBuilder<DiagnosticResultPollWorker>()
            .setInitialDelay(delaySec, TimeUnit.SECONDS)
            .build()
        // APPEND_OR_REPLACE: queue the next cycle behind this one. REPLACE on our own unique
        // name cancelled this still-running work.
        workManager.enqueueUniqueWork(
            name,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            pollRequest
        )
    }

    override suspend fun doWork(): Result {
        return try {
            withContext(Dispatchers.IO) {
                Timber.d("DiagnosticResultPollWorker starting work")
                // Logged out (e.g. switching role): every hub call would get 401. The next login
                // starts a new cycle.
                if (!WorkerUtils.hasLoggedInUser(appContext)) {
                    Timber.d("Skipping DiagnosticResultPollWorker: no user logged in")
                    return@withContext Result.success()
                }
                if (!preferenceDao.isCampModeEnabled()) {
                    Timber.d("Skipping DiagnosticResultPollWorker: Camp Mode is disabled")
                    return@withContext Result.success()
                }
                if (!preferenceDao.isCampHubConnected()) {
                    // The hub can read as disconnected for a moment (e.g. while Connect re-checks
                    // it). Stopping here left result polling dead until something triggered it
                    // again, so look again later; this check reads prefs only, no network.
                    // Only while there is something to poll or replay: with nothing pending, a
                    // device that left the camp would otherwise wake every 5 min indefinitely;
                    // the hub-reconnect path triggers this worker again anyway.
                    val workLeft = preferenceDao.getFeedSkippedOrders().isNotEmpty() ||
                        tbRepo.hasDiagnosticsWithPendingOrder() ||
                        tbRepo.hasDiagnosticsWithPendingManualResult()
                    if (workLeft) {
                        Timber.d("DiagnosticResultPollWorker: Camp Hub is disconnected, checking again in ${HUB_DOWN_RECHECK_SEC}s")
                        scheduleNextRun(HUB_DOWN_RECHECK_SEC)
                    } else {
                        Timber.d("DiagnosticResultPollWorker: Camp Hub is disconnected and nothing is pending; not rescheduling")
                    }
                    return@withContext Result.success()
                }

                // Retry any manually-entered results saved locally while the hub was
                // disconnected (or a network failure happened) — Enter Result/Not Conducted are
                // standing actions independent of device integration, so this must run
                // regardless of the integration check below, not be skipped along with it.
                preferenceDao.pruneLegacyLastCheckedTimes()
                val hasPendingManualResultSync = tbRepo.retryPendingManualResultSyncs()

                // Refresh vendor integration config dynamically before polling
                // At most every 10 min (and on the first cycle / a hub change), not every cycle.
                tbRepo.refreshDeviceIntegrationConfig(maxAgeMs = DEVICE_CONFIG_MAX_AGE_MS)

                var hasInProgress = false
                // The changes feed already brings every order's status on each pull, so the
                // village-wide status sweeps and per-order result calls are only needed when the
                // hub has no feed.
                val feedEnabled = preferenceDao.isChangesFeedActive()
                // The preference only says the hub has a feed; it stays true when pulls start
                // failing. Count on the feed only while it has saved a page recently for this hub;
                // otherwise poll directly too (and ask for a pull), so results keep arriving.
                val feedActive = isChangesFeedHealthy(feedEnabled, preferenceDao.getStoredCampHubUrl())
                // Just after a process start the first pull may still be running: wait for it
                // rather than poll every order. A failed pull or 2 min without a page ends the wait.
                val feedStarting = !feedActive && isChangesFeedStarting(feedEnabled)
                val useFeed = feedActive || feedStarting
                if (feedEnabled && !feedActive) {
                    Timber.d(
                        if (feedStarting) "Changes feed starting; waiting for its first pull"
                        else "Changes feed not delivering; polling results directly this cycle"
                    )
                    WorkerUtils.triggerCampQuickPullIfConnected(appContext, preferenceDao)
                }

                // Skipped-feed-order entries an older build recorded are dropped; nothing records them now.
                if (feedActive) {
                    preferenceDao.removeFeedSkippedOrders(preferenceDao.getFeedSkippedOrders().toList())
                }

                if (!tbRepo.isXrayIntegrated() && !tbRepo.isTruenatIntegrated()) {
                    Timber.d("Skipping automated result polling: no diagnostic devices are integrated")
                } else if (useFeed) {
                    // Results arrive with the changes feed, which the camp loop pulls every 10 s
                    // while the app is open (and at once on resume); nothing is called here. The
                    // worker keeps waking while orders are pending so it can fall back to polling
                    // if the feed stops. Only a yes/no is needed: no pending row is loaded.
                    // While the first pull is pending, INVALID TrueNat orders keep the worker
                    // scheduled too: if that pull fails, direct polling takes them over.
                    hasInProgress = tbRepo.hasPollableOrder(
                        tbRepo.isXrayIntegrated(), tbRepo.isTruenatIntegrated(), invalidTrueNat = feedStarting
                    )
                    if (hasInProgress) {
                        Timber.d("Pending diagnostic orders found, results come from the changes feed")
                        // Keeps the "Last checked" caption current: one write per cycle, not 3 per order.
                        preferenceDao.setLastResultCheckTime(System.currentTimeMillis())
                    }
                } else {
                // Only rows with a PENDING (or, without the feed, INVALID TrueNat) order: the filter
                // below keeps nothing else, and loading the whole table every 60 s cost a full scan
                // + every row's object at scale.
                val activeList = tbRepo.getDiagnosticsWithPendingOrder()
                val now = System.currentTimeMillis()

                // Statuses: PENDING, IN_PROGRESS, COMPLETED, FAILED, CLOSED, MANUAL_ENTRY, INVALID. IN_PROGRESS is
                // collapsed into PENDING (OrderResultMerger.reducedOrderStatus); MANUAL_ENTRY has no automated result to wait
                // for. With the feed active every change arrives through it; without it (no feed, or it failed)
                // INVALID orders are polled too, as they wait for the machine's retest.
                data class PendingOrder(val benId: Long, val xray: Boolean, val trueNat: Boolean, val rif: Boolean)

                val pendingOrders = activeList.mapNotNull { diag ->
                    val xrayInProgress = tbRepo.isXrayIntegrated() &&
                            diag.xrayOrderStatus.equals(OrderStatus.PENDING.name, ignoreCase = true) &&
                            diag.xrayOrderId.isRealOrderId()
                    val trueNatInProgress = tbRepo.isTruenatIntegrated() &&
                            (diag.trueNatOrderStatus.equals(OrderStatus.PENDING.name, ignoreCase = true) ||
                                (!feedActive && diag.trueNatOrderStatus.equals(OrderStatus.INVALID.name, ignoreCase = true))) &&
                            diag.trueNatOrderId.isRealOrderId()
                    val rifInProgress = tbRepo.isTruenatIntegrated() &&
                            diag.rifOrderStatus.equals(OrderStatus.PENDING.name, ignoreCase = true) &&
                            diag.rifOrderId.isRealOrderId()
                    if (xrayInProgress || trueNatInProgress || rifInProgress) {
                        PendingOrder(diag.benId, xrayInProgress, trueNatInProgress, rifInProgress)
                    } else null
                }
                hasInProgress = pendingOrders.isNotEmpty()
                // Nothing pending: drop every backoff slot, or a later order for the same
                // beneficiary and test would inherit the old one's due time.
                if (!hasInProgress) pollSchedule.retainOnly(emptyList())


                // Fetch results with bounded parallelism instead of one-by-one sequential awaits
                // — a busy camp with many orders in flight no longer makes this cycle's
                // wall-clock time grow linearly with beneficiary count. Each fetchOrderResult
                // call already catches its own exceptions and returns NetworkResponse.Error
                // (never throws), so one beneficiary's failure can't cancel the others under
                // coroutineScope's structured concurrency.
                if (hasInProgress) {
                    // Fallback (no feed): ask order/result only for orders that are due on their
                    // own backoff schedule. Was: every pending order, every cycle.
                    val pollSemaphore = Semaphore(MAX_CONCURRENT_POLLS)
                    val fetched = AtomicInteger(); val notDue = AtomicInteger()
                    pollSchedule.retainOnly(pendingOrders.flatMap { order ->
                        listOfNotNull(
                            (order.benId to "XRAY_CHEST").takeIf { order.xray },
                            (order.benId to "SPUTUM_TRUENAT").takeIf { order.trueNat },
                            (order.benId to "MDR_RIF").takeIf { order.rif }
                        )
                    })
                    coroutineScope {
                        pendingOrders.forEach { order ->
                            for ((isPending, orderType) in listOf(
                                order.xray to "XRAY_CHEST",
                                order.trueNat to "SPUTUM_TRUENAT",
                                order.rif to "MDR_RIF"
                            )) {
                                if (!isPending) continue
                                when {
                                    !pollSchedule.isDue(order.benId, orderType, now) -> notDue.incrementAndGet()
                                    else -> launch {
                                        pollSemaphore.withPermit {
                                            fetched.incrementAndGet()
                                            // TB suspected is pushed once after the sweep, not per order.
                                            val result = tbRepo.fetchOrderResult(order.benId, orderType, pushSuspectedAfter = false)
                                            val stillPending = result !is NetworkResponse.Success ||
                                                result.data.equals(OrderStatus.PENDING.name, ignoreCase = true) ||
                                                result.data.equals("IN_PROGRESS", ignoreCase = true) ||
                                                result.data.equals(OrderStatus.INVALID.name, ignoreCase = true)
                                            if (stillPending) pollSchedule.recordUnchanged(order.benId, orderType, now)
                                            else pollSchedule.recordChanged(order.benId, orderType)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (fetched.get() > 0) {
                        try {
                            tbRepo.pushUnSyncedRecordsTBSuspected()
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.e(e, "TB suspected push after the result poll failed")
                        }
                    }
                    Timber.d("Result poll (no feed): ${pendingOrders.size} pending, fetched ${fetched.get()}, " +
                        "not yet due ${notDue.get()}")
                    preferenceDao.setLastResultCheckTime(now)
                }
                }

                // Reschedule while there's still an active automated order OR a manual-result
                // sync still pending (e.g. the hub only just reconnected and the retry above
                // hasn't caught up yet).
                if (hasInProgress || hasPendingManualResultSync) {
                    // Without a feed, sleep until the earliest order is due (1-10 min) instead of
                    // waking every minute for orders that are all backing off.
                    // A pending manual result is one cheap request: keep it at 60 s instead of
                    // the orders' backoff (up to 10 min).
                    val pollDelaySec = if (!useFeed && hasInProgress && !hasPendingManualResultSync) {
                        val wallNow = System.currentTimeMillis()
                        val dueIn = (pollSchedule.earliestDue() ?: wallNow) - wallNow
                        (dueIn / 1000).coerceIn(60L, 600L)
                    } else 60L
                    scheduleNextRun(pollDelaySec)
                } else {
                    Timber.d("No active in-progress diagnostic orders or pending manual-result syncs. DiagnosticResultPollWorker stopping.")
                }

                Result.success()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not Result.failure(): WorkManager would also fail a successor a trigger queued
            // behind this cycle, and polling would stop until something triggered it again.
            Timber.e(e, "Error inside DiagnosticResultPollWorker")
            runCatching { scheduleNextRun(60L) }
            Result.success()
        }
    }

}
