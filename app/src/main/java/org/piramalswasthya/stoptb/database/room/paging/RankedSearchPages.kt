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
    private var lastFromHead = false //	Was the last page returned from the priority batch?

    /** For the pager, about the page [load] just returned: a short page of narrow rows is not the end. */
    fun isLastPage(rows: List<T>, limit: Int): Boolean = !lastFromHead && rows.size < limit

    suspend fun load(limit: Int, offset: Int): List<T> {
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
        if (rest != null && smallMatchSet != null) {
            lastFromHead = offset < rows.size
            return if (lastFromHead) rows.drop(offset).take(limit) else rest.invoke(shownIds, limit, offset - rows.size)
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
