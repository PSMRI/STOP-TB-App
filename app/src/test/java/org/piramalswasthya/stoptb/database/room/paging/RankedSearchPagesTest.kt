package org.piramalswasthya.stoptb.database.room.paging

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class RankedSearchPagesTest {

    /** A list in its own order; rank = the row's value. Records every range the list was asked for. */
    private class FakeList(val rows: List<Int>) {
        val calls = mutableListOf<Pair<Int, Int>>()
        suspend fun page(limit: Int, offset: Int): List<Int> {
            calls += limit to offset
            return rows.drop(offset).take(limit)
        }
    }

    @Test
    fun narrowSearchIsRankedAndServedFromOneRead() = runBlocking {
        val list = FakeList(listOf(5, 3, 0, 5, 1))
        val pages = RankedSearchPages(cap = 10, rankOf = { row: Int -> row }, loadRange = list::page)
        assertEquals(listOf(0, 1, 3), pages.load(limit = 3, offset = 0))
        assertEquals(listOf(5, 5), pages.load(limit = 3, offset = 3))
        assertEquals(emptyList<Int>(), pages.load(limit = 3, offset = 6))
        assertEquals(listOf(11 to 0), list.calls)
    }

    @Test
    fun equalRanksKeepTheListOrder() = runBlocking {
        val rows = listOf("b2", "a1", "c2", "d1")
        val pages = RankedSearchPages(cap = 10, rankOf = { row: String -> row.last().digitToInt() }, loadRange = { limit, offset -> rows.drop(offset).take(limit) })
        assertEquals(listOf("a1", "d1", "b2", "c2"), pages.load(limit = 10, offset = 0))
    }

    @Test
    fun broadSearchKeepsTheListOrderAndReadsOnlyPastTheFirstRows() = runBlocking {
        val list = FakeList((1..50).toList().reversed())
        val pages = RankedSearchPages(cap = 10, rankOf = { row: Int -> row }, loadRange = list::page)
        assertEquals(listOf(50, 49, 48, 47, 46), pages.load(limit = 5, offset = 0))
        assertEquals(listOf(45, 44, 43, 42, 41), pages.load(limit = 5, offset = 5))
        assertEquals(listOf(40, 39, 38, 37, 36), pages.load(limit = 5, offset = 10))
        // The first read (11 rows) covered offsets 0-10; only the third page went back to the list.
        assertEquals(listOf(11 to 0, 5 to 10), list.calls)
    }

    /** Pending X-ray / NAAT search: constant rank, no exact-first, so rows keep the chosen date order. */
    @Test
    fun dateOrderedSearchKeepsTheQueryOrderOnBothPaths() = runBlocking {
        // Narrow: every match from the search index, already newest first; Ravindra stays ahead of Ravi.
        val narrow = RankedSearchPages(
            cap = 10, rankOf = { _: String -> 0 }, smallMatchSet = { listOf("Ravindra", "Ravi", "Ravikant") },
            loadRange = { _, _ -> error("narrow search must not page the list") },
        )
        assertEquals(listOf("Ravindra", "Ravi", "Ravikant"), narrow.load(limit = 30, offset = 0))

        // Broad (too many matches for the index read): pages come straight from the list in its order.
        val list = FakeList((1..50).toList().reversed())
        val broad = RankedSearchPages(cap = 10, rankOf = { _: Int -> 0 }, smallMatchSet = { null }, loadRange = list::page)
        assertEquals(listOf(50, 49, 48), broad.load(limit = 3, offset = 0))
        assertEquals(listOf(47, 46, 45), broad.load(limit = 3, offset = 3))
    }

    @Test
    fun smallMatchSetReplacesTheListQuery() = runBlocking {
        val list = FakeList((1..50).toList())
        val pages = RankedSearchPages(
            cap = 10, rankOf = { row: Int -> -row }, smallMatchSet = { listOf(1, 3, 2) }, loadRange = list::page,
        )
        assertEquals(listOf(3, 2, 1), pages.load(limit = 30, offset = 0))
        assertEquals(emptyList<Pair<Int, Int>>(), list.calls)
    }

    @Test
    fun smallMatchSetIsRankedWhateverItsSize() = runBlocking {
        val matches = (1..25).toList()
        val pages = RankedSearchPages(cap = 10, rankOf = { row: Int -> -row }, smallMatchSet = { matches }, loadRange = { _, _ -> error("not read") })
        assertEquals(listOf(25, 24, 23), pages.load(limit = 3, offset = 0))
        assertEquals(listOf(1), pages.load(limit = 3, offset = 24))
    }

    @Test
    fun broadSmallMatchSetPagesTheListInItsOrderWithoutReadingAhead() = runBlocking {
        val list = FakeList(listOf(2, 1, 4, 3))
        val pages = RankedSearchPages(cap = 10, rankOf = { row: Int -> row }, smallMatchSet = { null }, loadRange = list::page)
        assertEquals(listOf(2, 1), pages.load(limit = 2, offset = 0))
        assertEquals(listOf(4, 3), pages.load(limit = 2, offset = 2))
        assertEquals(listOf(2 to 0, 2 to 2), list.calls)
    }

    @Test
    fun narrowRowsComeFirstThenTheRestWithoutThem() = runBlocking {
        // The list's own search finds 1..8 in this order; the search index found 7 and 3 of them.
        val all = listOf(8, 7, 6, 5, 4, 3, 2, 1)
        val restCalls = mutableListOf<Triple<List<Long>, Int, Int>>()
        val pages = RankedSearchPages(
            cap = 10, rankOf = { row: Int -> row }, smallMatchSet = { listOf(7, 3) },
            rest = { shown, limit, offset ->
                restCalls += Triple(shown, limit, offset)
                all.filter { it.toLong() !in shown }.drop(offset).take(limit)
            },
            idOf = { row -> row.toLong() },
            loadRange = { _, _ -> error("not read") },
        )
        // The narrow rows alone first (a short page that is not the end), then the rest after them.
        val first = pages.load(limit = 3, offset = 0)
        assertEquals(listOf(3, 7), first)
        assertEquals(false, pages.isLastPage(first, 3, 0))
        assertEquals(listOf(8, 6, 5), pages.load(limit = 3, offset = 2))
        val last = pages.load(limit = 3, offset = 5)
        assertEquals(listOf(4, 2, 1), last)
        assertEquals(emptyList<Int>(), pages.load(limit = 3, offset = 8))
        assertEquals(true, pages.isLastPage(emptyList(), 3, 8))
        assertEquals(listOf(Triple(listOf(7L, 3L), 3, 0), Triple(listOf(7L, 3L), 3, 3), Triple(listOf(7L, 3L), 3, 6)), restCalls)
    }

    /** Index matches 7 and 3 first, then the list's own search order without them. [hold] pauses reads of the rest. */
    private fun twoPart(hold: CompletableDeferred<Unit>? = null): RankedSearchPages<Int> {
        val all = listOf(8, 7, 6, 5, 4, 3, 2, 1)
        return RankedSearchPages(
            cap = 10, rankOf = { row: Int -> row }, smallMatchSet = { listOf(7, 3) },
            rest = { shown, limit, offset ->
                hold?.await()
                all.filter { it.toLong() !in shown }.drop(offset).take(limit)
            },
            idOf = { row -> row.toLong() },
            loadRange = { _, _ -> error("not read") },
        )
    }

    @Test
    fun scrollingUpFromTheRestGetsTheWholeWindowAcrossBothParts() = runBlocking {
        // A reload started at offset 4 (rest rows); scrolling up asks for offsets 0-3.
        val pages = twoPart()
        assertEquals(listOf(5, 4), pages.load(limit = 2, offset = 4))
        assertEquals(listOf(3, 7, 8, 6), pages.loadBefore(limit = 4, offset = 0))
        // Going forward, the priority rows still come alone.
        assertEquals(listOf(3, 7), pages.load(limit = 4, offset = 0))
    }

    @Test
    fun aPriorityPageLoadedMeanwhileDoesNotKeepTheLastPageOpen() = runBlocking {
        val hold = CompletableDeferred<Unit>()
        val pages = twoPart(hold)
        assertEquals(listOf(3, 7), pages.load(limit = 3, offset = 0))
        // The final (empty) page of the rest is mid-read while a page of priority rows loads.
        val append = async { pages.load(limit = 3, offset = 8) }
        yield()
        assertEquals(false, append.isCompleted)
        assertEquals(listOf(3, 7), pages.load(limit = 2, offset = 0))
        hold.complete(Unit)
        val last = append.await()
        assertEquals(emptyList<Int>(), last)
        assertEquals(true, pages.isLastPage(last, 3, 8))
        assertEquals(false, pages.isLastPage(listOf(3, 7), 3, 0))
    }

    /** A broad list 1..50 in its own order; exact matches 30 and 7, shown first, ranked by value. */
    private fun broadWithExact(exact: List<Int>?, listCalls: MutableList<Pair<Int, Int>>, restCalls: MutableList<Triple<List<Long>, Int, Int>>) =
        RankedSearchPages(
            cap = 10, rankOf = { row: Int -> row },
            idOf = { row -> row.toLong() },
            exactFirst = RankedSearchPages.ExactFirst(
                matches = { exact },
                rest = { shown, limit, offset ->
                    restCalls += Triple(shown, limit, offset)
                    (1..50).filter { it.toLong() !in shown }.drop(offset).take(limit)
                },
            ),
            loadRange = { limit, offset ->
                listCalls += limit to offset
                (1..50).drop(offset).take(limit)
            },
        )

    @Test
    fun broadSearchShowsExactMatchesFirstThenTheListWithoutThem() = runBlocking {
        val listCalls = mutableListOf<Pair<Int, Int>>()
        val restCalls = mutableListOf<Triple<List<Long>, Int, Int>>()
        val pages = broadWithExact(listOf(30, 7), listCalls, restCalls)
        val first = pages.load(limit = 5, offset = 0)
        assertEquals(listOf(7, 30), first)
        assertEquals(false, pages.isLastPage(first, 5, 0))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 8), pages.load(limit = 7, offset = 2))
        assertEquals(listOf(9, 10, 11), pages.load(limit = 3, offset = 9))
        // One read of cap + 1 rows found the search broad; every later page came from the rest.
        assertEquals(listOf(11 to 0), listCalls)
        assertEquals(listOf(Triple(listOf(30L, 7L), 7, 0), Triple(listOf(30L, 7L), 3, 7)), restCalls)
    }

    @Test
    fun broadSearchWithoutExactMatchesKeepsTheListOrder() = runBlocking {
        for (exact in listOf(null, emptyList<Int>())) {
            val listCalls = mutableListOf<Pair<Int, Int>>()
            val restCalls = mutableListOf<Triple<List<Long>, Int, Int>>()
            val pages = broadWithExact(exact, listCalls, restCalls)
            assertEquals(listOf(1, 2, 3), pages.load(limit = 3, offset = 0))
            assertEquals(listOf(12, 13), pages.load(limit = 2, offset = 11))
            assertEquals(emptyList<Triple<List<Long>, Int, Int>>(), restCalls)
        }
    }

    @Test
    fun narrowSearchIgnoresExactFirst() = runBlocking {
        val pages = RankedSearchPages(
            cap = 10, rankOf = { row: Int -> -row },
            idOf = { row -> row.toLong() },
            exactFirst = RankedSearchPages.ExactFirst(matches = { error("not read") }, rest = { _, _, _ -> error("not read") }),
            loadRange = { limit, offset -> listOf(1, 2, 3).drop(offset).take(limit) },
        )
        assertEquals(listOf(3, 2, 1), pages.load(limit = 10, offset = 0))
    }

    @Test
    fun broadSmallMatchSetFallsBackToExactMatches() = runBlocking {
        val pages = RankedSearchPages(
            cap = 10, rankOf = { row: Int -> row }, smallMatchSet = { null },
            idOf = { row -> row.toLong() },
            exactFirst = RankedSearchPages.ExactFirst(
                matches = { listOf(9) },
                rest = { shown, limit, offset -> (1..20).filter { it.toLong() !in shown }.drop(offset).take(limit) },
            ),
            loadRange = { _, _ -> error("not read") },
        )
        assertEquals(listOf(9), pages.load(limit = 3, offset = 0))
        assertEquals(listOf(1, 2, 3), pages.load(limit = 3, offset = 1))
    }
}
