package com.foodrescue.app.core.network

import kotlinx.serialization.Serializable

/** Zero-based server page: content, page, size, totalElements, totalPages (size <= 100). */
@Serializable
data class PageDto<T>(
    val content: List<T> = emptyList(),
    val page: Int = 0,
    val size: Int = 0,
    val totalElements: Long = 0,
    val totalPages: Int = 0,
) {
    val isLast: Boolean get() = page + 1 >= totalPages
}

const val MAX_PAGE_SIZE = 100

/** Upper bound on pages read for one list (MAX_PAGE_SIZE × 20 = 2 000 rows) so a runaway list cannot loop forever. */
const val MAX_PAGES = 20

/**
 * Reads every page of a list endpoint (page 0, 1, … until the server says it was the last one) through [apiCall].
 * [load] receives the zero-based page number. Rows that appear on two pages because data moved between requests are
 * kept once ([key] decides identity).
 */
suspend fun <T> allPages(maxPages: Int = MAX_PAGES, key: (T) -> Any? = { it }, load: suspend (page: Int) -> PageDto<T>): List<T> {
    val items = LinkedHashMap<Any?, T>()
    var page = 0
    do {
        val next = apiCall { load(page) }
        next.content.forEach { items.putIfAbsent(key(it), it) }
        page++
    } while (!next.isLast && next.content.isNotEmpty() && page < maxPages)
    return items.values.toList()
}
