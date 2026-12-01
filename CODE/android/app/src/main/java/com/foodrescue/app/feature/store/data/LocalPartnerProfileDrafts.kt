package com.foodrescue.app.feature.store.data

import android.annotation.SuppressLint
import android.content.Context
import com.foodrescue.app.core.datastore.LocalCommerceLock
import com.foodrescue.app.feature.store.domain.OwnerStore
import com.foodrescue.app.feature.store.domain.OwnerStoreDrafts
import com.foodrescue.app.feature.store.domain.OwnerStoreProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Local form fields for API-backed stores. Only the server owns their review status. */
internal class LocalPartnerProfileDrafts(context: Context, email: String) : OwnerStoreDrafts {
    private val key = LocalStoreRecords.accountKey(email)
    private val legacy = LocalStoreRecords(context)
    private val prefs = context.applicationContext.getSharedPreferences("partner_profile_drafts", Context.MODE_PRIVATE)

    override suspend fun load(): OwnerStore = withContext(Dispatchers.IO) {
        synchronized(LocalCommerceLock) {
            prefs.getString(key, null)?.let(OwnerStoreJson::decode)
                ?: OwnerStore(profile = legacy.read(key)?.profile ?: OwnerStoreProfile())
        }
    }

    @SuppressLint("ApplySharedPref")
    override suspend fun saveDraft(profile: OwnerStoreProfile): OwnerStore = withContext(Dispatchers.IO) {
        synchronized(LocalCommerceLock) {
            val draft = OwnerStore(profile = profile)
            val before = prefs.getString(key, null)
            if (!prefs.edit().putString(key, OwnerStoreJson.encode(draft)).commit()) {
                prefs.edit().putString(key, before).commit()
                error("Could not persist partner profile draft")
            }
            draft
        }
    }
}
