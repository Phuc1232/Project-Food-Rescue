package com.foodrescue.app.core.network

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.util.concurrent.TimeUnit

/** Builds the shared OkHttp/Retrofit stack. One instance per process. */
class HttpClientFactory(private val config: ApiConfig, private val tokens: TokenStore, private val events: SessionEvents) {
    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(config.connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(config.readTimeoutSeconds, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** Authenticated client: bearer header, single-flight refresh, optional debug logging with redacted secrets. */
    val client: OkHttpClient by lazy {
        val builder = base.newBuilder()
            .addInterceptor(AuthInterceptor(tokens))
            .addInterceptor { chain ->
                val request = chain.request()
                try {
                    chain.proceed(request)
                } catch (failure: IOException) {
                    val closedSocket = generateSequence<Throwable>(failure) { it.cause }
                        .any { it is EOFException || (it is SocketException && it !is ConnectException) }
                    if (request.method != "GET" || !closedSocket || chain.call().isCanceled()) throw failure
                    chain.proceed(request)
                }
            }
            .authenticator(TokenAuthenticator(tokens, HttpTokenRefresher(base, config.baseUrl), events))
        if (config.logRequests) builder.addInterceptor(HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
            redactHeader("Authorization"); redactHeader("Cookie")
        })
        builder.build()
    }

    val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(config.baseUrl)
            .client(client)
            .addConverterFactory(ApiJson.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    inline fun <reified T> create(): T = retrofit.create(T::class.java)
}
