package com.foodrescue.app.core.datastore

import android.content.Context
import android.util.Base64
import com.foodrescue.app.core.network.TokenPair
import com.foodrescue.app.core.network.TokenStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Session tokens encrypted with AES-256-GCM (Tink); the keyset is wrapped by a key in Android Keystore, so a copied
 * preferences file is useless on another device. Excluded from backup (res/xml/backup_rules.xml).
 */
class EncryptedTokenStore(context: Context) : TokenStore {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val aead: Aead by lazy {
        AeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(app, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build().keysetHandle
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }
    @Volatile private var cached: TokenPair? = null
    @Volatile private var loaded = false

    @Synchronized override fun read(): TokenPair? {
        if (loaded) return cached
        cached = prefs.getString(KEY, null)?.let { stored ->
            runCatching {
                val plain = aead.decrypt(Base64.decode(stored, Base64.NO_WRAP), AAD)
                Json.decodeFromString(Stored.serializer(), plain.decodeToString()).toPair()
            }.getOrNull()
        }
        loaded = true
        return cached
    }

    @Synchronized override fun write(tokens: TokenPair) {
        val plain = Json.encodeToString(Stored.serializer(), Stored.of(tokens)).encodeToByteArray()
        val sealed = Base64.encodeToString(aead.encrypt(plain, AAD), Base64.NO_WRAP)
        check(prefs.edit().putString(KEY, sealed).commit()) { "Token write failed" }
        cached = tokens; loaded = true
    }

    @Synchronized override fun clear() {
        prefs.edit().remove(KEY).commit()
        cached = null; loaded = true
    }

    @Serializable
    private data class Stored(val a: String, val ae: Long, val r: String, val re: Long) {
        fun toPair() = TokenPair(a, ae, r, re)
        companion object { fun of(p: TokenPair) = Stored(p.accessToken, p.accessExpiresAtMillis, p.refreshToken, p.refreshExpiresAtMillis) }
    }

    companion object {
        const val PREFS = "foodrescue_session"
        private const val KEY = "tokens"
        private const val KEYSET_NAME = "foodrescue_session_keyset"
        private const val KEYSET_PREFS = "foodrescue_session_keyset_prefs"
        private const val MASTER_KEY_URI = "android-keystore://foodrescue_session_master_key"
        private val AAD = "foodrescue-session-tokens".encodeToByteArray()
    }
}
