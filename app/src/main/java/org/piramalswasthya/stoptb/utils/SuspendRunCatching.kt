package org.piramalswasthya.stoptb.utils

import kotlinx.coroutines.CancellationException

/**
 * [runCatching] for suspend code: a failure becomes [Result.failure], but cancellation is
 * rethrown so the coroutine still stops. Catches [Exception] only, like the catch blocks it replaces.
 */
suspend inline fun <T> suspendRunCatching(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (failure: Exception) {
        Result.failure(failure)
    }
