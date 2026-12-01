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
 * loadRange: This is the normal database paging function.
 */
class RankedSearchPages<T>(
    private val cap: Int,
    private val rankOf: (T) -> Int,
    private val smallMatchSet: (suspend () -> List<T>?)? = null,
    private val rest: (suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>)? = null,
    private val idOf: (T) -> Long = { error("idOf is needed with rest") },
    private val loadRange: suspend (limit: Int, offset: Int) -> List<T>,
) {
    private var head: List<T>? = null //	The first batch of beneficiaries already fetched
    private var allMatches = false //	Did we fetch all search results, or just the first chunk?
    private var broad = false //	Is the search too broad to rank efficiently?
    private var shownIds: List<Long> = emptyList() //	IDs of beneficiaries already shown in the priority batch

    /**
     * For the pager, about the page loaded at [offset]: a short page of priority rows is not the end.
     * Decided from the offset, not from state another load could change at the same time.
     */
    fun isLastPage(rows: List<T>, limit: Int, offset: Int): Boolean {
        val fromHead = isTwoPart() && offset < (head?.size ?: 0)
        return !fromHead && rows.size < limit
    }

    /** A page going forward. A page of priority rows comes alone, so a slow [rest] never holds it back. */
    suspend fun load(limit: Int, offset: Int): List<T> = read(limit, offset, wholeWindow = false)

    /** A page before already-loaded rows (scrolling up): every row in the window, across both parts. */
    suspend fun loadBefore(limit: Int, offset: Int): List<T> = read(limit, offset, wholeWindow = true)

    private fun isTwoPart() = rest != null && smallMatchSet != null && !broad

    private suspend fun read(limit: Int, offset: Int, wholeWindow: Boolean): List<T> {
        if (broad) return loadRange(limit, offset)
        if (head == null && smallMatchSet != null) {
            val small = smallMatchSet.invoke()
            if (small == null) {
                broad = true
                return loadRange(limit, offset)
            }
            allMatches = true
            head = ranked(small)
            shownIds = if (rest != null) small.map(idOf) else emptyList()
        }
        val rows = head ?: firstRows().also { head = it }
        val remaining = rest
        if (remaining != null && isTwoPart()) {
            if (offset >= rows.size) return remaining.invoke(shownIds, limit, offset - rows.size)
            val fromHead = rows.drop(offset).take(limit)
            val missing = limit - fromHead.size
            return if (wholeWindow && missing > 0) fromHead + remaining.invoke(shownIds, missing, 0) else fromHead
        }
        return when {
            allMatches -> rows.drop(offset).take(limit)
            offset + limit <= rows.size -> rows.subList(offset, offset + limit)
            else -> loadRange(limit, offset)
        }
    }

    private suspend fun firstRows(): List<T> {
        val first = loadRange(cap + 1, 0)
        allMatches = first.size <= cap
        return if (allMatches) ranked(first) else first
    }

    private fun ranked(rows: List<T>): List<T> =
        rows.map { row -> row to rankOf(row) }.sortedBy { (_, rank) -> rank }.map { (row, _) -> row }
}
