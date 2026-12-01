package com.foodrescue.app.feature.store.data

import android.content.Context
import com.foodrescue.app.feature.store.domain.ApplicationDocumentDraft
import com.foodrescue.app.feature.store.domain.SelectedDocument
import kotlinx.serialization.json.Json

internal fun partnerDocumentDraft(context: Context, email: String): ApplicationDocumentDraft {
    val prefs = context.getSharedPreferences("partner_documents_" + LocalStoreRecords.accountKey(email), Context.MODE_PRIVATE)
    val saved = prefs.getString("documents", null)
    val initial = saved?.let { Json.decodeFromString<Map<String, SelectedDocument>>(it) }.orEmpty()
    return ApplicationDocumentDraft(initial) { docs ->
        prefs.edit().apply {
            if (docs.isEmpty()) remove("documents") else putString("documents", Json.encodeToString(docs))
        }.apply()
    }
}
