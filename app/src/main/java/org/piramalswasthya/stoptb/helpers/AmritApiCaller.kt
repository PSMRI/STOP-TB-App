package org.piramalswasthya.stoptb.helpers

import com.google.gson.JsonParser
import okhttp3.ResponseBody
import org.piramalswasthya.stoptb.database.shared_preferences.PreferenceDao
import org.piramalswasthya.stoptb.model.User
import org.piramalswasthya.stoptb.repositories.UserRepo
import retrofit2.Response
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of an Amrit call made through [AmritApiCaller]. */
sealed interface AmritCallResult {
    /** HTTP 2xx with a body. [statusCode] is the body's "statusCode" (0 when missing). */
    data class Success(val httpCode: Int, val statusCode: Int, val body: String) : AmritCallResult

    /** HTTP error (other than a 401 handled as an expired login). */
    data class HttpError(val httpCode: Int) : AmritCallResult

    /** HTTP 2xx without a body. */
    data class EmptyBody(val httpCode: Int) : AmritCallResult

    /** Login expired and could not be renewed; [reason] says at which step. */
    data class AuthFailed(val reason: Reason) : AmritCallResult {
        enum class Reason {
            /** No logged-in user to refresh the token for. */
            NO_LOGGED_IN_USER,
            /** The token refresh itself failed. */
            REFRESH_FAILED,
            /** The refresh worked but the one retry was rejected as expired again. */
            STILL_EXPIRED_AFTER_REFRESH,
            /** The [RefreshBudget] passed in was already used. */
            REFRESH_ALREADY_USED,
            /**
             * The token was refreshed but, as asked with retryAfterRefresh = false, the call was
             * not sent again: the caller sends it on its next sync.
             */
            REFRESHED_NOT_RETRIED,
        }
    }
}

/** How many token refreshes [AmritApiCaller.call] may still do. */
class RefreshBudget private constructor() {
    private val used = java.util.concurrent.atomic.AtomicBoolean(false)

    /** True the first time only: that caller may refresh. */
    internal fun tryUse(): Boolean = used.compareAndSet(false, true)

    companion object {
        /** One refresh for a single call (the default). */
        fun perCall() = RefreshBudget()

        /** One refresh shared by every call it is passed to. */
        fun shared() = RefreshBudget()
    }
}

/**
 * Makes an Amrit call and handles an expired login in one place: on HTTP 401 or a body
 * statusCode of 401/5002 it refreshes the token once and retries the call once.
 * Network errors and cancellation are thrown unchanged.
 */
@Singleton
class AmritApiCaller internal constructor(
    private val loggedInUser: () -> User?,
    /** [sentJwt] is the token the rejected call was sent with. */
    private val refreshToken: suspend (userName: String, password: String, sentJwt: String?) -> Boolean,
    private val currentJwt: () -> String? = { null },
) {

    @Inject
    constructor(userRepo: UserRepo, preferenceDao: PreferenceDao) : this(
        loggedInUser = { preferenceDao.getLoggedInUser() },
        refreshToken = { userName, password, sentJwt -> userRepo.refreshTokenTmc(userName, password, sentJwt) },
        currentJwt = { preferenceDao.getJWTAmritToken() },
    )

    /**
     * [refreshBudget] limits how many token refreshes are allowed. By default each call may
     * refresh once; pass one [RefreshBudget.shared] to several calls (e.g. the pages of one
     * sync) to allow a single refresh across all of them.
     *
     * With [refreshOnHttp401] false, an HTTP 401 is returned as [AmritCallResult.HttpError]
     * instead of being treated as an expired login; only the body statusCode 401/5002 is.
     *
     * [isExpiredBody] marks other bodies of a successful response as an expired login, for
     * callers that also refreshed on those before.
     *
     * [expiredStatusCodes] are the body statusCodes treated as an expired login (401 and 5002
     * by default).
     *
     * With [retryAfterRefresh] false the token is still refreshed, but the call is not sent
     * again: [AmritCallResult.AuthFailed.Reason.REFRESHED_NOT_RETRIED] is returned instead.
     */
    suspend fun call(
        request: suspend () -> Response<ResponseBody>,
        readBody: suspend (Response<ResponseBody>) -> String? = { it.body()?.string() },
        refreshBudget: RefreshBudget = RefreshBudget.perCall(),
        refreshOnHttp401: Boolean = true,
        isExpiredBody: (String) -> Boolean = { false },
        expiredStatusCodes: Set<Int> = AUTH_EXPIRED_STATUS_CODES,
        retryAfterRefresh: Boolean = true,
    ): AmritCallResult {
        // Read before the call: the refresh is skipped if another caller already replaced it.
        val sentJwt = currentJwt()
        val first = execute(request, readBody, refreshOnHttp401, isExpiredBody, expiredStatusCodes)
        if (first != null) return first

        if (!refreshBudget.tryUse()) {
            Timber.w("Amrit call: login expired and the token was already refreshed once")
            return AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESH_ALREADY_USED)
        }
        val user = loggedInUser()
        if (user == null) {
            Timber.w("Amrit call: login expired and no user is logged in")
            return AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.NO_LOGGED_IN_USER)
        }
        if (!refreshToken(user.userName, user.password, sentJwt)) {
            Timber.w("Amrit call: login expired and token refresh failed")
            return AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESH_FAILED)
        }
        if (!retryAfterRefresh) {
            return AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESHED_NOT_RETRIED)
        }

        val retry = execute(request, readBody, refreshOnHttp401, isExpiredBody, expiredStatusCodes)
        if (retry != null) return retry
        Timber.w("Amrit call: still unauthorised after token refresh")
        return AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.STILL_EXPIRED_AFTER_REFRESH)
    }

    /** Runs the call once; returns null when the login has expired. */
    private suspend fun execute(
        request: suspend () -> Response<ResponseBody>,
        readBody: suspend (Response<ResponseBody>) -> String?,
        refreshOnHttp401: Boolean,
        isExpiredBody: (String) -> Boolean,
        expiredStatusCodes: Set<Int>,
    ): AmritCallResult? {
        val response = request()
        val httpCode = response.code()
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            return if (httpCode == 401 && refreshOnHttp401) null else AmritCallResult.HttpError(httpCode)
        }
        val body = readBody(response) ?: return AmritCallResult.EmptyBody(httpCode)
        val statusCode = bodyStatusCode(body)
        if (statusCode in expiredStatusCodes || isExpiredBody(body)) return null
        return AmritCallResult.Success(httpCode, statusCode, body)
    }

    companion object {
        val AUTH_EXPIRED_STATUS_CODES = setOf(401, 5002)

        /** Same as JSONObject(body).optInt("statusCode"): 0 when missing or not a number. */
        internal fun bodyStatusCode(body: String): Int = try {
            JsonParser.parseString(body).asJsonObject.get("statusCode")
                ?.takeIf { it.isJsonPrimitive }?.asString?.toDoubleOrNull()?.toInt() ?: 0
        } catch (e: Exception) {
            0
        }
    }
}
