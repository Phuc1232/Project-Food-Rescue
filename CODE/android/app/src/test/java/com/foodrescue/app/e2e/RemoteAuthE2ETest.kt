package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Tầng 3 (JVM): the real Android repositories against a running backend + Mailpit.
 * Opt-in: FOODRESCUE_E2E_BASE_URL=http://localhost:8081/ (and FOODRESCUE_E2E_MAILPIT=http://localhost:8025).
 */
class RemoteAuthE2ETest {
    private val baseUrl = System.getenv("FOODRESCUE_E2E_BASE_URL")
    private val mailpit = System.getenv("FOODRESCUE_E2E_MAILPIT") ?: "http://localhost:8025"
    private val plain = OkHttpClient()

    private suspend fun latestCode(email: String, subjectPart: String): String {
        repeat(40) {
            val search = plain.newCall(Request.Builder().url("$mailpit/api/v1/search?query=to:$email").build()).execute().use { it.body.string() }
            val message = Json.parseToJsonElement(search).jsonObject["messages"]?.jsonArray
                ?.firstOrNull { it.jsonObject["Subject"]?.jsonPrimitive?.content?.contains(subjectPart) == true }
            if (message != null) {
                val id = message.jsonObject["ID"]!!.jsonPrimitive.content
                val text = plain.newCall(Request.Builder().url("$mailpit/api/v1/message/$id").build()).execute().use { it.body.string() }
                return Regex("\\b(\\d{6})\\b").find(Json.parseToJsonElement(text).jsonObject["Text"]!!.jsonPrimitive.content)!!.groupValues[1]
            }
            delay(250)
        }
        error("No mail for $email")
    }

    @Test fun `register, verify with e-mailed code, login, rename, reset password and logout`() = runBlocking {
        assumeTrue("set FOODRESCUE_E2E_BASE_URL to run", !baseUrl.isNullOrBlank())
        val tokens = InMemoryTokenStore()
        val http = HttpClientFactory(ApiConfig(baseUrl!!), tokens, SessionEvents())
        val repo = RemoteAuthRepository(http.create(), http.create(), tokens)
        val email = "fe-e2e-${System.currentTimeMillis()}@example.test"
        val password = "Long-password-123!"

        repo.register("FE E2E", email, password)
        val code = latestCode(email, "xác minh")
        val wrong = ((code.toInt() + 1) % 1_000_000).toString().padStart(6, '0')
        val error = runCatching { repo.verifyEmail(email, wrong) }.exceptionOrNull()?.apiErrorOrNull()
        assertEquals("INVALID_ACTION_TOKEN", error?.code)
        repo.verifyEmail(email, code)

        val session = repo.login(email, password)
        assertEquals(email, session.profile.email); assertFalse(session.isAdmin); assertTrue(session.stores.isEmpty())
        val renamed = repo.updateDisplayName("FE E2E Đổi tên", session.version)
        assertEquals("FE E2E Đổi tên", renamed.profile.name)
        assertEquals(renamed, repo.currentSession())
        repo.logout(); assertNull(tokens.read()); assertNull(repo.currentSession())

        repo.forgotPassword(email)
        val resetCode = latestCode(email, "đặt lại")
        repo.resetPassword(email, resetCode, "Replacement-password-456!")
        assertTrue(runCatching { repo.login(email, password) }.exceptionOrNull()?.apiErrorOrNull() is ApiError.Unauthorized)
        assertEquals(email, repo.login(email, "Replacement-password-456!").profile.email)
        repo.logoutAll()
    }
}
