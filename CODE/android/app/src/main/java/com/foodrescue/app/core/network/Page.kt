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
