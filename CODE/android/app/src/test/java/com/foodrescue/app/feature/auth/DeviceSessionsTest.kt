package com.foodrescue.app.feature.auth

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.auth.domain.DeviceSession
import com.foodrescue.app.feature.auth.presentation.SessionGroups
import java.time.Instant
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class DeviceSessionsTest {
    @Test fun summaryCountsOnlyActiveSessionsAndPinsCurrentEvenWhenOlder() {
        val now = Instant.parse("2026-12-01T00:00:00Z")
        fun session(id: String, secondsAgo: Long, current: Boolean = false) = DeviceSession(id,
            now.minusSeconds(secondsAgo).toString(), now.plusSeconds(300).toString(), null, current)
        val current = session("current", 30, true)
        val active = (1..12).map { session("other-$it", it.toLong()) }
        val expired = session("expired", 80).copy(expiresAt = now.toString())
        val revoked = session("revoked", 60).copy(revokedAt = now.minusSeconds(1).toString())
        val groups = SessionGroups(active.reversed() + listOf(expired, current, revoked), now)
        assertEquals(current, groups.current)
        assertEquals(active, groups.others)
        assertEquals(listOf(revoked, expired), groups.history)
        assertEquals("Thiết bị này · 12 phiên khác đang hoạt động", groups.summary)
        assertEquals("Chỉ thiết bị này đang đăng nhập", SessionGroups(listOf(current, expired), now).summary)
    }

    @Test fun listsAllPagesAndOnlyClearsTokensWhenCurrentSessionIsRevoked() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            fun response(body: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
            server.enqueue(response("""{"content":[{"id":"other","createdAt":"2026-11-29T00:00:00Z","expiresAt":"2026-12-01T00:00:00Z","current":false}],"page":0,"totalPages":2}"""))
            server.enqueue(response("""{"content":[{"id":"current","createdAt":"2026-11-29T00:00:00Z","expiresAt":"2026-12-01T00:00:00Z","current":true}],"page":1,"totalPages":2}"""))
            server.enqueue(MockResponse.Builder().code(204).build())
            server.enqueue(MockResponse.Builder().code(204).build())
            val tokens = InMemoryTokenStore(TokenPair("access", 0, "refresh", 0))
            val http = HttpClientFactory(ApiConfig(server.url("/").toString()), tokens, SessionEvents())
            val repo = RemoteAuthRepository(http.create(), http.create(), tokens)
            assertEquals(2, repo.sessions().size)
            repo.revokeSession("other")
            assertNotNull(tokens.read())
            repo.revokeSession("current")
            assertNull(tokens.read())
            assertEquals("0", server.takeRequest().url.queryParameter("page"))
            assertEquals("1", server.takeRequest().url.queryParameter("page"))
            assertEquals("DELETE", server.takeRequest().method)
            assertEquals("/api/v1/auth/sessions/current", server.takeRequest().url.encodedPath)
        } finally { server.close() }
    }
}
