package org.piramalswasthya.stoptb.utils

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SuspendRunCatchingTest {

    @Test
    fun successReturnsTheValue() = runBlocking {
        val result = suspendRunCatching {
            delay(1)
            42
        }
        assertEquals(42, result.getOrNull())
    }

    @Test
    fun failureIsCaught() = runBlocking {
        val error = IllegalStateException("boom")
        val result = suspendRunCatching<Int> { throw error }
        assertTrue(result.isFailure)
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun cancellationIsRethrown() = runBlocking {
        val cancellation = CancellationException("left the screen")
        val thrown = try {
            suspendRunCatching<Int> { throw cancellation }
            null
        } catch (caught: CancellationException) {
            caught
        }
        assertSame(cancellation, thrown)
    }
}
