package org.piramalswasthya.stoptb.helpers

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class TokenRefreshGateTest {

    @Test
    fun `concurrent callers share one refresh`(): Unit = runBlocking {
        val jwt = AtomicReference("old-jwt")
        val refreshCalls = AtomicInteger(0)

        val results = (1..3).map {
            async(Dispatchers.Default) {
                TokenRefreshGate.refreshOnce(currentJwt = { jwt.get() }) {
                    refreshCalls.incrementAndGet()
                    delay(100)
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
    fun `sequential callers each refresh when the token did not change meanwhile`(): Unit = runBlocking {
        val refreshCalls = AtomicInteger(0)

        repeat(2) {
            TokenRefreshGate.refreshOnce({ "same-jwt" }) { refreshCalls.incrementAndGet(); true }
        }

        assertThat(refreshCalls.get()).isEqualTo(2)
    }
}
