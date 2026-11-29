package com.foodrescue.app.core.network

/** Access/refresh pair returned by login and refresh. Times are epoch millis (UTC). */
data class TokenPair(
    val accessToken: String,
    val accessExpiresAtMillis: Long,
    val refreshToken: String,
    val refreshExpiresAtMillis: Long,
)

/** Persists the current session tokens. Implementations must write the pair atomically. */
interface TokenStore {
    fun read(): TokenPair?
    fun write(tokens: TokenPair)
    fun clear()
}

/** Process-only store for tests and previews. */
class InMemoryTokenStore(initial: TokenPair? = null) : TokenStore {
    @Volatile private var current: TokenPair? = initial
    override fun read() = current
    override fun write(tokens: TokenPair) { current = tokens }
    override fun clear() { current = null }
}
