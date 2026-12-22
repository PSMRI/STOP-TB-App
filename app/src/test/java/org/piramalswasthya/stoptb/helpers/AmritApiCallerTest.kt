package org.piramalswasthya.stoptb.helpers

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when` as whenever
import org.piramalswasthya.stoptb.model.User
import retrofit2.Response
import java.io.IOException

class AmritApiCallerTest {

    private val user: User = mock(User::class.java).also {
        whenever(it.userName).thenReturn("user")
        whenever(it.password).thenReturn("pass")
    }
    private var loggedInUser: User? = user
    private var refreshResult = true
    private val refreshCalls = mutableListOf<Pair<String, String>>()
    private var jwt: String? = "jwt-1"
    private val sentJwts = mutableListOf<String?>()

    private val caller = AmritApiCaller(
        loggedInUser = { loggedInUser },
        refreshToken = { userName, password, sentJwt ->
            refreshCalls += userName to password
            sentJwts += sentJwt
            refreshResult
        },
        currentJwt = { jwt },
    )

    private fun ok(body: String): Response<ResponseBody> = Response.success(body.toResponseBody())
    private fun http(code: Int): Response<ResponseBody> = Response.error(code, "".toResponseBody())

    /** Fake request that returns the given responses in order and counts calls. */
    private class Calls(vararg responses: () -> Response<ResponseBody>) {
        private val queue = ArrayDeque(responses.toList())
        var count = 0
        val request: suspend () -> Response<ResponseBody> = { count++; queue.removeFirst()() }
    }

    @Test
    fun `200 response returns success without refresh`(): Unit = runBlocking {
        val body = """{"statusCode":200,"data":[]}"""
        val calls = Calls({ ok(body) })

        val result = caller.call(calls.request)

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 200, body))
        assertThat(calls.count).isEqualTo(1)
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `http 401 refreshes once and retries once`(): Unit = runBlocking {
        val calls = Calls({ http(401) }, { ok("""{"statusCode":200}""") })

        val result = caller.call(calls.request)

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 200, """{"statusCode":200}"""))
        assertThat(calls.count).isEqualTo(2)
        assertThat(refreshCalls).containsExactly("user" to "pass")
    }

    @Test
    fun `body statusCode 5002 refreshes once and retries once`(): Unit = runBlocking {
        val calls = Calls({ ok("""{"statusCode":5002}""") }, { ok("""{"statusCode":200}""") })

        val result = caller.call(calls.request)

        assertThat(result).isInstanceOf(AmritCallResult.Success::class.java)
        assertThat(calls.count).isEqualTo(2)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `body statusCode 401 is treated as expired login`(): Unit = runBlocking {
        val calls = Calls({ ok("""{"statusCode":401}""") }, { ok("""{"statusCode":200}""") })

        caller.call(calls.request)

        assertThat(calls.count).isEqualTo(2)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `failed refresh returns AuthFailed without retry`(): Unit = runBlocking {
        refreshResult = false
        val calls = Calls({ http(401) })

        val result = caller.call(calls.request)

        assertThat(result).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESH_FAILED))
        assertThat(calls.count).isEqualTo(1)
    }

    @Test
    fun `no logged in user returns AuthFailed without refresh`(): Unit = runBlocking {
        loggedInUser = null
        val calls = Calls({ http(401) })

        val result = caller.call(calls.request)

        assertThat(result).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.NO_LOGGED_IN_USER))
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `retry rejected again returns AuthFailed and does not loop`(): Unit = runBlocking {
        val calls = Calls({ http(401) }, { ok("""{"statusCode":5002}""") })

        val result = caller.call(calls.request)

        assertThat(result).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.STILL_EXPIRED_AFTER_REFRESH))
        assertThat(calls.count).isEqualTo(2)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test(expected = IOException::class)
    fun `network error is thrown unchanged`(): Unit = runBlocking {
        caller.call({ throw IOException("hub unreachable") })
    }

    @Test
    fun `other statusCode is returned to the caller without refresh`(): Unit = runBlocking {
        val body = """{"statusCode":5000,"errorMessage":"No record found"}"""

        val result = caller.call(Calls({ ok(body) }).request)

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 5000, body))
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `http error other than 401 returns HttpError without refresh`(): Unit = runBlocking {
        val result = caller.call(Calls({ http(500) }).request)

        assertThat(result).isEqualTo(AmritCallResult.HttpError(500))
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `missing body returns EmptyBody`(): Unit = runBlocking {
        val result = caller.call(Calls({ ok("") }).request, readBody = { null })

        assertThat(result).isEqualTo(AmritCallResult.EmptyBody(200))
    }

    @Test
    fun `custom body reader is used for every attempt`(): Unit = runBlocking {
        var reads = 0
        val calls = Calls({ ok("""{"statusCode":5002}""") }, { ok("""{"statusCode":200}""") })

        caller.call(calls.request, readBody = { reads++; it.body()?.string() })

        assertThat(reads).isEqualTo(2)
    }

    @Test
    fun `shared budget allows one refresh across calls`(): Unit = runBlocking {
        val budget = RefreshBudget.shared()
        val firstPage = Calls({ http(401) }, { ok("""{"statusCode":200}""") })
        val secondPage = Calls({ ok("""{"statusCode":5002}""") })

        val first = caller.call(firstPage.request, refreshBudget = budget)
        val second = caller.call(secondPage.request, refreshBudget = budget)

        assertThat(first).isInstanceOf(AmritCallResult.Success::class.java)
        assertThat(second).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESH_ALREADY_USED))
        assertThat(secondPage.count).isEqualTo(1)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `default budget lets each call refresh once`(): Unit = runBlocking {
        caller.call(Calls({ http(401) }, { ok("""{"statusCode":200}""") }).request)
        caller.call(Calls({ http(401) }, { ok("""{"statusCode":200}""") }).request)

        assertThat(refreshCalls).hasSize(2)
    }

    @Test
    fun `refreshOnHttp401 false returns HttpError 401 without refresh`(): Unit = runBlocking {
        val calls = Calls({ http(401) })

        val result = caller.call(calls.request, refreshOnHttp401 = false)

        assertThat(result).isEqualTo(AmritCallResult.HttpError(401))
        assertThat(calls.count).isEqualTo(1)
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `refreshOnHttp401 false still refreshes on body statusCode 5002`(): Unit = runBlocking {
        val calls = Calls({ ok("""{"statusCode":5002}""") }, { ok("""{"statusCode":200}""") })

        val result = caller.call(calls.request, refreshOnHttp401 = false)

        assertThat(result).isInstanceOf(AmritCallResult.Success::class.java)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `body marked expired by isExpiredBody refreshes once and retries once`(): Unit = runBlocking {
        val calls = Calls({ ok("Invalid login key or session is expired") }, { ok("""{"statusCode":200}""") })

        val result = caller.call(calls.request, isExpiredBody = { !it.startsWith("{") && it.contains("Invalid login key") })

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 200, """{"statusCode":200}"""))
        assertThat(calls.count).isEqualTo(2)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `non-object expiry body without isExpiredBody is returned without refresh`(): Unit = runBlocking {
        val body = "Invalid login key or session is expired"

        val result = caller.call(Calls({ ok(body) }).request)

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 0, body))
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `body still marked expired after refresh returns AuthFailed`(): Unit = runBlocking {
        val calls = Calls({ ok("5002") }, { ok("5002") })

        val result = caller.call(calls.request, isExpiredBody = { it == "5002" })

        assertThat(result).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.STILL_EXPIRED_AFTER_REFRESH))
        assertThat(calls.count).isEqualTo(2)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `retryAfterRefresh false refreshes but does not resend`(): Unit = runBlocking {
        val calls = Calls({ ok("""{"statusCode":5002}""") })

        val result = caller.call(calls.request, retryAfterRefresh = false)

        assertThat(result).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESHED_NOT_RETRIED))
        assertThat(calls.count).isEqualTo(1)
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `retryAfterRefresh false still reports a failed refresh`(): Unit = runBlocking {
        refreshResult = false

        val result = caller.call(Calls({ ok("""{"statusCode":401}""") }).request, retryAfterRefresh = false)

        assertThat(result).isEqualTo(AmritCallResult.AuthFailed(AmritCallResult.AuthFailed.Reason.REFRESH_FAILED))
    }

    @Test
    fun `retryAfterRefresh false returns other responses unchanged`(): Unit = runBlocking {
        val body = """{"statusCode":200}"""

        val result = caller.call(Calls({ ok(body) }).request, retryAfterRefresh = false)

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 200, body))
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `expiredStatusCodes limits which body statusCodes refresh`(): Unit = runBlocking {
        val body = """{"statusCode":401}"""

        val result = caller.call(Calls({ ok(body) }).request, expiredStatusCodes = setOf(5002))

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 401, body))
        assertThat(refreshCalls).isEmpty()
    }

    @Test
    fun `refresh gets the JWT the rejected call was sent with`(): Unit = runBlocking {
        val calls = Calls(
            { jwt = "jwt-2"; ok("""{"statusCode":5002}""") }, // another caller refreshed meanwhile
            { ok("""{"statusCode":200}""") },
        )

        caller.call(calls.request)

        assertThat(sentJwts).containsExactly("jwt-1")
    }

    @Test
    fun `refresh gets the JWT in the rejected request's header when it differs from the stored one read before`(): Unit = runBlocking {
        // Another caller refreshed between the read before the call and the send: the request
        // went out with jwt-2, so jwt-2 is the token that was rejected.
        val sentWithNewToken = Response.success(
            """{"statusCode":5002}""".toResponseBody(),
            okhttp3.Response.Builder()
                .request(okhttp3.Request.Builder().url("http://localhost/").header("Jwttoken", "jwt-2").build())
                .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK").build()
        )
        val calls = Calls({ sentWithNewToken }, { ok("""{"statusCode":200}""") })

        caller.call(calls.request)

        assertThat(sentJwts).containsExactly("jwt-2")
    }

    @Test
    fun `statusCodeOf replaces the helper's own body parsing`(): Unit = runBlocking {
        val calls = Calls({ ok("big body") }, { ok("big body") })
        var status = 5002

        val result = caller.call(calls.request, statusCodeOf = { status.also { status = 200 } })

        assertThat(result).isEqualTo(AmritCallResult.Success(200, 200, "big body"))
        assertThat(refreshCalls).hasSize(1)
    }

    @Test
    fun `bodyStatusCode matches optInt behaviour`() {
        assertThat(AmritApiCaller.bodyStatusCode("""{"statusCode":5002}""")).isEqualTo(5002)
        assertThat(AmritApiCaller.bodyStatusCode("""{"statusCode":"5002"}""")).isEqualTo(5002)
        assertThat(AmritApiCaller.bodyStatusCode("""{"statusCode":"5002.0"}""")).isEqualTo(5002)
        assertThat(AmritApiCaller.bodyStatusCode("""{"statusCode":5002.0}""")).isEqualTo(5002)
        assertThat(AmritApiCaller.bodyStatusCode("""{"statusCode":true}""")).isEqualTo(0)
        assertThat(AmritApiCaller.bodyStatusCode("""{"data":[]}""")).isEqualTo(0)
        assertThat(AmritApiCaller.bodyStatusCode("""{"statusCode":null}""")).isEqualTo(0)
        assertThat(AmritApiCaller.bodyStatusCode("not json")).isEqualTo(0)
    }
}
