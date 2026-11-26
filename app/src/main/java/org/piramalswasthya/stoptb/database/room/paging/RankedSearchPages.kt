package org.piramalswasthya.stoptb.database.room.paging

/**
 * Pages of a searched list with the closest matches first, without ranking the whole list in SQL
 * (at 1M that sorted every match on every page: seconds per page).
 *
 * The first load reads up to [cap] + 1 rows in the list's own order. When that is every match,
 * they are ranked by [rankOf] (lower first; equal ranks keep the list's order) and every page comes
 * from them. A broader search keeps the list's order: the rows already read cover the first pages,
 * later pages use [loadRange].
 *
 * [smallMatchSet], when given, decides instead: it returns every match of a narrow search (ranked
 * here, whatever its size) or null for a broad one, which then pages through [loadRange] in the
 * list's order with no read ahead. With [rest] the narrow rows are only the first part: the
 * remaining matches follow from [rest], called with the ids already shown ([idOf]) to leave out.
 * The narrow rows are returned on their own, even as a short page, so a slow [rest] never holds
 * them back; [isLastPage] tells the pager that such a page is not the end.
 *
 * One instance per PagingSource: a database write builds a new source, so the rows are never stale.
 */
class RankedSearchPages<T>(
    private val cap: Int,
    private val rankOf: (T) -> Int,
    private val smallMatchSet: (suspend () -> List<T>?)? = null,
    private val rest: (suspend (shownIds: List<Long>, limit: Int, offset: Int) -> List<T>)? = null,
    private val idOf: (T) -> Long = { error("idOf is needed with rest") },
    private val loadRange: suspend (limit: Int, offset: Int) -> List<T>,
) {
    private var head: List<T>? = null
    private var allMatches = false
    private var broad = false
    private var shownIds: List<Long> = emptyList()
    private var lastFromHead = false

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
