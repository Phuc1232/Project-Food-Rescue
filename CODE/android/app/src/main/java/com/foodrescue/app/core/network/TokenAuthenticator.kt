package com.foodrescue.app.core.network

import kotlinx.serialization.Serializable
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.io.IOException

/**
 * Handles 401 by rotating the refresh token once for the whole app (single-flight):
 * - requests that fail together wait on one lock; whoever comes second sees that the stored access token already
 *   changed and simply retries with it;
 * - each request is retried at most once;
 * - when refresh is refused (or its outcome is unknown after a network error, since reusing a rotated refresh token
 *   revokes the session) the tokens are cleared and [SessionEvents.expire] is emitted.
 */
class TokenAuthenticator(
    private val tokens: TokenStore,
    private val refresher: TokenRefresher,
    private val events: SessionEvents,
) : Authenticator {
    private val lock = Any()

    override fun authenticate(route: Route?, response: Response): Request? {
        val sent = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null
        if (response.priorResponse != null) return null
        synchronized(lock) {
            val current = tokens.read() ?: return null
            if (current.accessToken != sent) return retry(response, current)
            return when (val result = refresher.refresh(current.refreshToken)) {
                is RefreshResult.Success -> { tokens.write(result.tokens); retry(response, result.tokens) }
                RefreshResult.Rejected, RefreshResult.Unknown -> { tokens.clear(); events.expire(); null }
            }
        }
    }

    private fun retry(response: Response, pair: TokenPair) =
        response.request.newBuilder().header("Authorization", "Bearer ${pair.accessToken}").build()
}

sealed interface RefreshResult {
    data class Success(val tokens: TokenPair) : RefreshResult
    data object Rejected : RefreshResult
    data object Unknown : RefreshResult
}

fun interface TokenRefresher { fun refresh(refreshToken: String): RefreshResult }

@Serializable
data class TokenPairDto(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresAt: String,
    val refreshToken: String,
    val refreshExpiresAt: String,
) {
    fun toTokenPair() = TokenPair(accessToken, parseInstantMillis(expiresAt), refreshToken, parseInstantMillis(refreshExpiresAt))
}

@Serializable
private data class RefreshRequestDto(val refreshToken: String)

/** Calls POST api/v1/auth/refresh on a client without the authenticator (no recursion). */
class HttpTokenRefresher(private val client: OkHttpClient, private val baseUrl: String) : TokenRefresher {
    override fun refresh(refreshToken: String): RefreshResult {
        val body = ApiJson.encodeToString(RefreshRequestDto.serializer(), RefreshRequestDto(refreshToken))
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(baseUrl + "api/v1/auth/refresh").post(body).build()
        return try {
            client.newCall(request).execute().use { response ->
                when {
                    response.isSuccessful -> RefreshResult.Success(
                        ApiJson.decodeFromString(TokenPairDto.serializer(), response.body.string()).toTokenPair())
                    response.code in 400..499 -> RefreshResult.Rejected
                    else -> RefreshResult.Unknown
                }
            }
        } catch (_: IOException) { RefreshResult.Unknown }
        catch (_: kotlinx.serialization.SerializationException) { RefreshResult.Unknown }
    }
}
