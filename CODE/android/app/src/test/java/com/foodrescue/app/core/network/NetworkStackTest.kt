package com.foodrescue.app.core.network

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import java.util.concurrent.atomic.AtomicInteger

class NetworkStackTest {
    @Serializable data class Thing(val name: String, @Serializable(with = MoneySerializer::class) val price: Long = 0)
    interface TestApi {
        @GET("api/v1/thing") suspend fun thing(): Thing
        @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/login") suspend fun login(): Thing
        @POST("api/v1/orders") suspend fun place(@Header(IDEMPOTENCY_HEADER) key: String): Response<Unit>
    }

    private val server = MockWebServer()
    private val refreshes = AtomicInteger()
    private val tokens = InMemoryTokenStore(TokenPair("old-access", 0, "old-refresh", 0))
    private val events = SessionEvents()
    private var refreshStatus = 200
    private lateinit var api: TestApi

    private fun pair(access: String, refresh: String) =
        """{"accessToken":"$access","tokenType":"Bearer","expiresAt":"2026-11-29T10:00:00Z","refreshToken":"$refresh","refreshExpiresAt":"2026-12-06T10:00:00Z"}"""

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val auth = request.headers["Authorization"]
                return when (request.url.encodedPath) {
                    "/api/v1/auth/refresh" -> {
                        refreshes.incrementAndGet(); Thread.sleep(150)
                        if (refreshStatus == 200) MockResponse.Builder().code(200).body(pair("new-access", "new-refresh")).build()
                        else MockResponse.Builder().code(refreshStatus).body("""{"code":"INVALID_REFRESH","message":"x"}""").build()
                    }
                    "/api/v1/auth/login" -> if (auth == null) MockResponse.Builder().code(200).body("""{"name":"login"}""").build()
                        else MockResponse.Builder().code(401).build()
                    "/api/v1/thing" -> if (auth == "Bearer new-access") MockResponse.Builder().code(200).body("""{"name":"ok","price":60000.00,"extra":1}""").build()
                        else MockResponse.Builder().code(401).body("""{"code":"UNAUTHORIZED","message":"expired","requestId":"r-1","timestamp":"2026-11-29T10:00:00Z","fieldErrors":[]}""").build()
                    "/api/v1/orders" -> MockResponse.Builder().code(409).addHeader(REQUEST_ID_HEADER, "req-9")
                        .body("""{"code":"SOLD_OUT","message":"Hết hộp","requestId":"req-9","timestamp":"2026-11-29T10:00:00Z","fieldErrors":[]}""").build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        api = HttpClientFactory(ApiConfig(server.url("/").toString()), tokens, events).create()
    }

    @After fun stop() = server.close()

    @Test fun `concurrent 401s refresh once and every request is retried with the new token`() = runBlocking {
        val results = (1..5).map { async(Dispatchers.IO) { apiCall { api.thing() } } }.awaitAll()
        assertEquals(List(5) { Thing("ok", 60000) }, results)
        assertEquals(1, refreshes.get())
        assertEquals(TokenPair("new-access", tokens.read()!!.accessExpiresAtMillis, "new-refresh", tokens.read()!!.refreshExpiresAtMillis), tokens.read())
    }

    @Test fun `refused refresh clears the session and reports expiry`() = runBlocking {
        refreshStatus = 401
        val expired = async(Dispatchers.Default) { kotlinx.coroutines.withTimeoutOrNull(5_000) { events.sessionExpired.first() } }
        kotlinx.coroutines.delay(50)
        val error = runCatching { apiCall { api.thing() } }.exceptionOrNull()?.apiErrorOrNull()
        assertTrue(error is ApiError.Unauthorized); assertEquals("r-1", error!!.requestId)
        assertNull(tokens.read())
        assertNotNull(expired.await())
    }

    @Test fun `public calls never carry a bearer token`() = runBlocking {
        assertEquals(Thing("login"), apiCall { api.login() })
        assertNull(server.takeRequest().headers["Authorization"])
        assertEquals(0, refreshes.get())
    }

    @Test fun `conflict maps to a typed error with request id and idempotency key is sent`() = runBlocking {
        val error = runCatching { apiCallNoContent { api.place("key-1") } }.exceptionOrNull()?.apiErrorOrNull()
        assertEquals(ApiError.Conflict("SOLD_OUT", "Hết hộp", "req-9"), error)
        assertEquals("key-1", server.takeRequest().headers[IDEMPOTENCY_HEADER])
        assertTrue(error!!.userMessage().contains("req-9"))
    }

    @Test fun `a closed socket retries a read once and never replays an order`() = runBlocking {
        val reads = AtomicInteger()
        val orders = AtomicInteger()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val closed = MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
                if (request.method == "POST") {
                    orders.incrementAndGet()
                    return closed
                }
                return if (reads.incrementAndGet() == 1) closed else MockResponse.Builder().body("""{"name":"ok"}""").build()
            }
        }
        assertEquals(Thing("ok"), api.thing())
        assertEquals(2, reads.get())
        assertTrue(runCatching { api.place("once") }.exceptionOrNull() is java.io.IOException)
        assertEquals(1, orders.get())
    }

    @Test fun `offline maps to network error`() = runBlocking {
        server.close()
        val error = runCatching { apiCall { api.thing() } }.exceptionOrNull()?.apiErrorOrNull()
        assertTrue(error is ApiError.Network)
    }

    @Test fun `rate limit reads retry after`() {
        val error = ApiError.from(429, ApiErrorBody("RATE_LIMITED", "slow"), " 30 ")
        assertEquals(30L, (error as ApiError.RateLimited).retryAfterSeconds)
        assertTrue(ApiError.from(400, ApiErrorBody("VALIDATION", "bad", fieldErrors = listOf(FieldViolation("email", "Email không hợp lệ"))), null)
            .userMessage().startsWith("Email không hợp lệ"))
    }
}

