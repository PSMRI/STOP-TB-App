package org.piramalswasthya.stoptb.helpers

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Lets only one Amrit token refresh run at a time.
 *
 * Several sync workers can get a 401/5002 together. Without this they would all call the
 * refresh API, and the first one rotates the refresh token, so the rest can fail and log
 * the user out. UserRepo is not a singleton, so the lock lives in this object.
 */
object TokenRefreshGate {

    private val mutex = Mutex()

    /**
     * Runs [refresh] under the lock. If the JWT changed while this caller was waiting,
     * another caller already refreshed it, so the new token is reused and [refresh] is skipped.
     */
    suspend fun refreshOnce(currentJwt: () -> String?, refresh: suspend () -> Boolean): Boolean =
        refreshOnce(sentJwt = currentJwt(), currentJwt = currentJwt, refresh = refresh)

    /**
     * Same, for a caller that knows the JWT its rejected request was sent with: if the current
     * JWT is no longer [sentJwt], another caller already refreshed it (even before this caller
     * got here), so the new token is reused and [refresh] is skipped.
     */
    suspend fun refreshOnce(
        sentJwt: String?,
        currentJwt: () -> String?,
        refresh: suspend () -> Boolean,
    ): Boolean = mutex.withLock {
        val jwtNow = currentJwt()
        if (!jwtNow.isNullOrBlank() && jwtNow != sentJwt) true else refresh()
    }
}
