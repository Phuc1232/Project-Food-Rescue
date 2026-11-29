package com.foodrescue.app.di

import android.content.Context
import com.foodrescue.app.BuildConfig
import com.foodrescue.app.core.datastore.EncryptedTokenStore
import com.foodrescue.app.core.network.ApiConfig
import com.foodrescue.app.core.network.HttpClientFactory
import com.foodrescue.app.core.network.SessionEvents
import com.foodrescue.app.core.network.TokenStore

/**
 * Process-wide HTTP stack (FE-BE integration). [init] runs in FoodRescueApplication; instrumented tests may call
 * [overrideForTests] first to point the app at MockWebServer or to force the remote/offline mode.
 */
object NetworkModule {
    @Volatile private var baseUrlOverride: String? = null
    @Volatile private var remoteOverride: Boolean? = null
    @Volatile private var tokenStoreOverride: TokenStore? = null
    private lateinit var appContext: Context

    /** true → Remote* repositories talk to the backend; false → Local* offline demo data. */
    val useRemoteApi: Boolean get() = remoteOverride ?: BuildConfig.USE_REMOTE_API

    val sessionEvents = SessionEvents()

    val tokenStore: TokenStore by lazy { tokenStoreOverride ?: EncryptedTokenStore(appContext) }

    val http: HttpClientFactory by lazy {
        HttpClientFactory(ApiConfig(baseUrlOverride ?: BuildConfig.API_BASE_URL, logRequests = BuildConfig.DEBUG), tokenStore, sessionEvents)
    }

    fun init(context: Context) { appContext = context.applicationContext }

    /** Must be called before the first network use in the process. */
    fun overrideForTests(baseUrl: String? = null, remote: Boolean? = null, tokens: TokenStore? = null) {
        baseUrlOverride = baseUrl; remoteOverride = remote; tokenStoreOverride = tokens
    }

    inline fun <reified T> api(): T = http.create()
}
