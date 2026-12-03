package org.piramalswasthya.stoptb.repositories

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the result poller waits for the feed's first pull instead of polling every order. */
class ChangesFeedStartingTest {

    private val grace = 120_000L

    @Test
    fun freshProcessWaitsForTheFirstPull() {
        assertTrue(feedStarting(feedActive = true, hasPage = false, hasFailed = false, processAgeMs = 15_000, graceMs = grace))
    }

    @Test
    fun aFailedPullEndsTheWait() {
        assertFalse(feedStarting(feedActive = true, hasPage = false, hasFailed = true, processAgeMs = 15_000, graceMs = grace))
    }

    @Test
    fun noPageWithinTheGraceEndsTheWait() {
        assertFalse(feedStarting(feedActive = true, hasPage = false, hasFailed = false, processAgeMs = 130_000, graceMs = grace))
    }

    @Test
    fun aServerWithoutTheFeedNeverWaits() {
        assertFalse(feedStarting(feedActive = false, hasPage = false, hasFailed = false, processAgeMs = 15_000, graceMs = grace))
    }

    @Test
    fun onceAPageIsAppliedTheHealthCheckDecides() {
        assertFalse(feedStarting(feedActive = true, hasPage = true, hasFailed = false, processAgeMs = 15_000, graceMs = grace))
    }
}
