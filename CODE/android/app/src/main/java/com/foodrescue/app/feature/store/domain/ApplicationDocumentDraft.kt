package com.foodrescue.app.feature.store.domain

import kotlinx.serialization.Serializable

internal class ApplicationUploadFailure(val type: String, cause: Throwable) : Exception(cause)

@Serializable
internal data class SelectedDocument(val uri: String, val fileId: String? = null)

internal class ApplicationDocumentDraft(
    initial: Map<String, SelectedDocument> = emptyMap(),
    private val persist: (Map<String, SelectedDocument>) -> Unit = {},
) {
    var entries = initial
        private set

    fun select(type: String, uri: String) = replace(entries + (type to SelectedDocument(uri)))

    fun uploaded(type: String, uri: String, id: String) =
        replace(entries + (type to SelectedDocument(uri, id)))

    fun clear() = replace(emptyMap())

    private fun replace(next: Map<String, SelectedDocument>) {
        entries = next
        persist(next)
    }
}
