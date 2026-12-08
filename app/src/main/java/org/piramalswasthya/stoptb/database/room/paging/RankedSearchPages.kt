package org.piramalswasthya.stoptb.database.room.paging

/**
 * Pages of a searched list with the closest matches first, without ranking the whole list in SQL
 * (at 1M that sorted every match on every page: seconds per page).
 *
 * cap: This is the maximum number of rows that the helper will consider for in-memory ranking in the normal mode.
 * rankOf: This is a function passed from outside which tells the helper: How relevant is this beneficiary to the search? Lower rank = better match.
 * smallMatchSet: It is a function that can try to get all the matches for a search, when a special fast query is available.
 * rest: This function loads the remaining beneficiaries after the first priority matches.
 * idOf: This function extracts the ID from a beneficiary. Because rest needs to know which beneficiaries were already shown so it can exclude them from subsequent results.
 * exactFirst: For a broad search (too many matches to rank): the exact matches (whole word of the name, or the
 * full ID or mobile), shown first, and the rest of the list without them. Null or empty = the list's own order.
 * loadRange: This is the normal database paging function.
 */
class RankedSearchPages<T>(
    private val cap: Int,
    private val rankOf: (T) -> Int,
    private val smallMatchSet: (suspend () -> List<T>?)? = null,
    private val rest: (suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>)? = null,
    private val idOf: (T) -> Long = { error("idOf is needed with rest or exactFirst") },
    private val exactFirst: ExactFirst<T>? = null,
    private val loadRange: suspend (limit: Int, offset: Int) -> List<T>,
) {
    /** Exact matches of a broad search, and how to read the rest of the list without them. */
    class ExactFirst<T>(
        val matches: suspend () -> List<T>?,
        val rest: suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>,
    )

    private enum class Mode {
        /** [head] is every match, ranked. */
        ALL,
        /** Broad: [head] is the first rows in the list's order, later pages from [loadRange]. */
        FIRST_ROWS,
        /** [head] (ranked) first, then [restAfterHead] without them. */
        TWO_PART,
        /** Broad, nothing read ahead: every page from [loadRange]. */
        BROAD,
    }

    private var mode: Mode? = null // Decided by the first load (Paging's refresh runs alone)
    private var head: List<T> = emptyList() //	The priority batch of beneficiaries already fetched
    private var shownIds: List<Long> = emptyList() //	IDs of beneficiaries already shown in the priority batch
    private var restAfterHead: (suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>)? = null

    /**
     * For the pager, about the page loaded at [offset]: a short page of priority rows is not the end.
     * Decided from the offset, not from state another load could change at the same time.
     */
    fun isLastPage(rows: List<T>, limit: Int, offset: Int): Boolean {
        val fromHead = mode == Mode.TWO_PART && offset < head.size
        return !fromHead && rows.size < limit
    }

    /** A page going forward. A page of priority rows comes alone, so a slow rest never holds it back. */
    suspend fun load(limit: Int, offset: Int): List<T> = read(limit, offset, wholeWindow = false)

    /** A page before already-loaded rows (scrolling up): every row in the window, across both parts. */
    suspend fun loadBefore(limit: Int, offset: Int): List<T> = read(limit, offset, wholeWindow = true)

    private suspend fun read(limit: Int, offset: Int, wholeWindow: Boolean): List<T> {
        if (mode == null) decide()
        return when (mode) {
            Mode.ALL -> head.drop(offset).take(limit)
            Mode.FIRST_ROWS ->
                if (offset + limit <= head.size) head.subList(offset, offset + limit) else loadRange(limit, offset)
            Mode.TWO_PART -> {
                val restOfList = restAfterHead ?: error("two-part mode without a rest query")
                if (offset >= head.size) return restOfList(shownIds, limit, offset - head.size)
                val fromHead = head.drop(offset).take(limit)
                val missing = limit - fromHead.size
                if (wholeWindow && missing > 0) fromHead + restOfList(shownIds, missing, 0) else fromHead
            }
            else -> loadRange(limit, offset)
        }
    }

    private suspend fun decide() {
        if (smallMatchSet != null) {
            val small = smallMatchSet.invoke()
            when {
                small == null -> if (!tryExactFirst()) mode = Mode.BROAD
                rest != null -> twoPart(small, rest)
                else -> {
                    head = ranked(small)
                    mode = Mode.ALL
                }
            }
            return
        }
        val first = loadRange(cap + 1, 0)
        if (first.size <= cap) {
            head = ranked(first)
            mode = Mode.ALL
            return
        }
        if (!tryExactFirst()) {
            head = first
            mode = Mode.FIRST_ROWS
        }
    }

    private suspend fun tryExactFirst(): Boolean {
        val exact = exactFirst ?: return false
        val matches = exact.matches().orEmpty()
        if (matches.isEmpty()) return false
        twoPart(matches, exact.rest)
        return true
    }

    private fun twoPart(rows: List<T>, restOfList: suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>) {
        head = ranked(rows)
        shownIds = rows.map(idOf)
        restAfterHead = restOfList
        mode = Mode.TWO_PART
    }

    private fun ranked(rows: List<T>): List<T> =
        rows.map { row -> row to rankOf(row) }.sortedBy { (_, rank) -> rank }.map { (row, _) -> row }
}
