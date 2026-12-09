package org.piramalswasthya.stoptb.helpers

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class TokenRefreshGateTest {

    @Test
    fun `concurrent callers share one refresh`(): Unit = runBlocking {
        val jwt = AtomicReference("old-jwt")
        val refreshCalls = AtomicInteger(0)
        // The first caller reads the JWT twice (before and inside the lock), the two waiting
        // callers once each before the lock: hold the refresh until all of them read the old JWT.
        val reads = AtomicInteger(0)
        val allReadOldJwt = CompletableDeferred<Unit>()
        val readJwt = {
            jwt.get().also { if (reads.incrementAndGet() >= 4) allReadOldJwt.complete(Unit) }
        }

        val results = (1..3).map {
            async(Dispatchers.Default) {
                TokenRefreshGate.refreshOnce(currentJwt = readJwt) {
                    refreshCalls.incrementAndGet()
                    allReadOldJwt.await()
                    jwt.set("new-jwt")
                    true
                }
            }
        }.awaitAll()

        assertThat(refreshCalls.get()).isEqualTo(1)
        assertThat(results).containsExactly(true, true, true)
    }

    @Test
    fun `refresh runs again when the previous one failed`(): Unit = runBlocking {
        val jwt = AtomicReference<String?>("old-jwt")
        val refreshCalls = AtomicInteger(0)
        val failingRefresh: suspend () -> Boolean = {
            refreshCalls.incrementAndGet()
            jwt.set(null) // a failed refresh clears the token for re-login
            false
        }

        val first = TokenRefreshGate.refreshOnce({ jwt.get() }, failingRefresh)
        val second = TokenRefreshGate.refreshOnce({ jwt.get() }, failingRefresh)

        assertThat(first).isFalse()
        assertThat(second).isFalse()
        assertThat(refreshCalls.get()).isEqualTo(2)
    }

    @Test
    fun `caller with the rejected JWT skips the refresh when the token already changed`(): Unit = runBlocking {
        // The request was sent with old-jwt, but another caller refreshed before this one
        // reached the gate: the new token is reused.
        val refreshCalls = AtomicInteger(0)

        val result = TokenRefreshGate.refreshOnce(sentJwt = "old-jwt", currentJwt = { "new-jwt" }) {
            refreshCalls.incrementAndGet(); true
        }

        assertThat(result).isTrue()
        assertThat(refreshCalls.get()).isEqualTo(0)
    }

    @Test
    fun `caller with the rejected JWT refreshes when the token is still the one sent`(): Unit = runBlocking {
        val refreshCalls = AtomicInteger(0)

        val result = TokenRefreshGate.refreshOnce(sentJwt = "old-jwt", currentJwt = { "old-jwt" }) {
            refreshCalls.incrementAndGet(); true
        }

        assertThat(result).isTrue()
        assertThat(refreshCalls.get()).isEqualTo(1)
    }

    @Test
    fun `caller with the rejected JWT refreshes when there is no token`(): Unit = runBlocking {
        val refreshCalls = AtomicInteger(0)

        TokenRefreshGate.refreshOnce(sentJwt = "old-jwt", currentJwt = { null }) { refreshCalls.incrementAndGet(); false }

        assertThat(refreshCalls.get()).isEqualTo(1)
    }

    @Test
    fun `sequential callers each refresh when the token did not change meanwhile`(): Unit = runBlocking {
        val refreshCalls = AtomicInteger(0)

        repeat(2) {
            TokenRefreshGate.refreshOnce({ "same-jwt" }) { refreshCalls.incrementAndGet(); true }
        }

        assertThat(refreshCalls.get()).isEqualTo(2)
    }
}
