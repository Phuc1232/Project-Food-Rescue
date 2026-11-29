package com.foodrescue.app.core.network

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Adds `Authorization: Bearer` from [TokenStore]. Public calls (login, register, refresh, OTP) are marked with
 * the [NO_AUTH_HEADER] header in their Retrofit declaration; the marker is removed and no token is sent, so a stale
 * token can never make a public call fail with 401.
 */
class AuthInterceptor(private val tokens: TokenStore) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(NO_AUTH_HEADER) != null) return chain.proceed(request.newBuilder().removeHeader(NO_AUTH_HEADER).build())
        if (request.header("Authorization") != null) return chain.proceed(request)
        val access = tokens.read()?.accessToken ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", "Bearer $access").build())
    }

    companion object {
        const val NO_AUTH_HEADER = "X-FoodRescue-No-Auth"
        /** Use as `@Headers(AuthInterceptor.PUBLIC)` on public endpoints. */
        const val PUBLIC = "$NO_AUTH_HEADER: true"
    }
}
