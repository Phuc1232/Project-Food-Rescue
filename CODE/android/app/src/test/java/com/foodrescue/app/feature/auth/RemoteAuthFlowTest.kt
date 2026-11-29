package com.foodrescue.app.feature.auth

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.auth.domain.AuthRepository
import com.foodrescue.app.feature.auth.domain.StoreAccess
import com.foodrescue.app.feature.auth.presentation.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteAuthFlowTest {
    private val session = AccountSession("acc-1", CustomerProfile("An", "an@example.test"), 3, false,
        listOf(StoreAccess("store-1", true, emptySet())))

    private class FakeAuth(val session: AccountSession) : AuthRepository {
        val calls = mutableListOf<String>()
        var failNext: ApiError? = null
        var gate: CompletableDeferred<Unit>? = null
        private suspend fun step(name: String) { calls += name; gate?.await(); failNext?.let { failNext = null; throw ApiException(it) } }
        override suspend fun register(name: String, email: String, password: String) = step("register:$email")
        override suspend fun verifyEmail(email: String, code: String) = step("verify:$email:$code")
        override suspend fun resendVerification(email: String) = step("resend:$email")
        override suspend fun login(email: String, password: String): AccountSession { step("login:$email"); return session }
        override suspend fun forgotPassword(email: String) = step("forgot:$email")
        override suspend fun resetPassword(email: String, code: String, newPassword: String) = step("reset:$email:$code:$newPassword")
        override suspend fun currentSession() = session
        override suspend fun updateDisplayName(name: String, version: Long) = session
        override suspend fun logout() = step("logout")
        override suspend fun logoutAll() = step("logoutAll")
    }

    private var now = 1_000L
    private lateinit var repo: FakeAuth
    private lateinit var vm: AuthViewModel
    private val invalidCode = ApiError.Validation("INVALID_ACTION_TOKEN", "Invalid or expired code", "req-1", emptyList())
    private val password = "Long-password-123!"

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); repo = FakeAuth(session); vm = AuthViewModel(repo) { now } }
    @After fun tearDown() = Dispatchers.resetMain()

    private fun fill(vararg values: Pair<AuthField, String>) = values.forEach { (f, v) -> vm.edit(f, v) }

    @Test fun `register sends the code by e-mail and verifies it against the server`() {
        vm.navigate(AuthPage.REGISTER)
        fill(AuthField.NAME to "An", AuthField.EMAIL to " an@example.test ", AuthField.PASSWORD to password, AuthField.CONFIRMATION to password)
        vm.submit()
        assertEquals(AuthPage.REGISTER_OTP, vm.uiState.page)
        assertNull("no sample code with the real API", vm.uiState.otp?.sampleCode)
        assertEquals("", vm.uiState.form.password)
        repo.failNext = invalidCode
        fill(AuthField.OTP to "111111"); vm.submit()
        assertEquals(AuthPage.REGISTER_OTP, vm.uiState.page)
        assertNotNull(vm.uiState.errors[AuthField.OTP]); assertNotNull(vm.uiState.message)
        fill(AuthField.OTP to "222222"); vm.submit()
        assertEquals(AuthPage.REGISTER_SUCCESS, vm.uiState.page)
        assertEquals(listOf("register:an@example.test", "verify:an@example.test:111111", "verify:an@example.test:222222"), repo.calls)
    }

    @Test fun `short passwords follow the server policy and are not sent`() {
        vm.navigate(AuthPage.REGISTER)
        fill(AuthField.NAME to "An", AuthField.EMAIL to "an@example.test", AuthField.PASSWORD to "short-pw", AuthField.CONFIRMATION to "short-pw")
        vm.submit()
        assertNotNull(vm.uiState.errors[AuthField.PASSWORD]); assertTrue(repo.calls.isEmpty())
    }

    @Test fun `login hands the server session over and wrong credentials show a message`() {
        vm.navigate(AuthPage.LOGIN)
        repo.failNext = ApiError.Unauthorized("INVALID_CREDENTIALS", "x", null)
        fill(AuthField.EMAIL to "an@example.test", AuthField.PASSWORD to password); vm.submit()
        assertNull(vm.signedIn); assertTrue(vm.uiState.message!!.contains("mật khẩu")); assertEquals("", vm.uiState.form.password)
        fill(AuthField.PASSWORD to password); vm.submit()
        assertEquals(session, vm.signedIn)
        vm.consumeSignedIn(); assertNull(vm.signedIn); assertEquals(AuthPage.WELCOME, vm.uiState.page)
    }

    @Test fun `reset sends code and new password together and returns to the code on a bad code`() {
        vm.navigate(AuthPage.FORGOT_PASSWORD)
        fill(AuthField.EMAIL to "an@example.test"); vm.submit()
        assertEquals(AuthPage.RESET_OTP, vm.uiState.page)
        fill(AuthField.OTP to "123456"); vm.submit()
        assertEquals(AuthPage.NEW_PASSWORD, vm.uiState.page)
        repo.failNext = invalidCode
        fill(AuthField.PASSWORD to password, AuthField.CONFIRMATION to password); vm.submit()
        assertEquals(AuthPage.RESET_OTP, vm.uiState.page); assertEquals("", vm.uiState.form.otp)
        fill(AuthField.OTP to "654321"); vm.submit()
        fill(AuthField.PASSWORD to password, AuthField.CONFIRMATION to password); vm.submit()
        assertEquals(AuthPage.RESET_SUCCESS, vm.uiState.page)
        assertEquals("reset:an@example.test:654321:$password", repo.calls.last())
    }

    @Test fun `busy state blocks double submission and resend waits for the countdown`() {
        vm.navigate(AuthPage.FORGOT_PASSWORD); fill(AuthField.EMAIL to "an@example.test")
        repo.gate = CompletableDeferred()
        vm.submit(); vm.submit()
        assertTrue(vm.uiState.busy); assertEquals(1, repo.calls.size)
        repo.gate!!.complete(Unit); repo.gate = null
        assertFalse(vm.uiState.busy)
        vm.resend(); assertEquals(1, repo.calls.size)
        now += 61; vm.resend()
        assertEquals("forgot:an@example.test", repo.calls.last()); assertEquals(2, repo.calls.size)
    }

    @Test fun `remote repository stores tokens on login and maps roles from accounts me`() = runBlocking {
        val server = MockWebServer(); server.start()
        try {
            server.enqueue(MockResponse.Builder().code(200).body("""{"accessToken":"a1","tokenType":"Bearer","expiresAt":"2026-11-29T10:15:00Z","refreshToken":"r1","refreshExpiresAt":"2026-12-06T10:00:00Z"}""").build())
            server.enqueue(MockResponse.Builder().code(200).body("""{"id":"acc-9","email":"owner@example.test","displayName":"Chủ tiệm","roles":["CUSTOMER","ADMIN"],"stores":[{"storeId":"s-1","owner":true,"permissions":[]},{"storeId":"s-2","owner":false,"permissions":["BOX_PACK"]}],"version":4}""").build())
            server.enqueue(MockResponse.Builder().code(204).build())
            val tokens = InMemoryTokenStore()
            val http = HttpClientFactory(ApiConfig(server.url("/").toString()), tokens, SessionEvents())
            val repository = RemoteAuthRepository(http.create(), http.create(), tokens)
            assertNull(repository.currentSession())
            val signed = repository.login("owner@example.test", password)
            assertEquals("a1", tokens.read()!!.accessToken)
            assertTrue(signed.isAdmin); assertEquals("s-1", signed.ownedStore!!.storeId); assertEquals(setOf("BOX_PACK"), signed.staffStores.single().permissions)
            val login = server.takeRequest(); assertNull(login.headers["Authorization"]); assertEquals("/api/v1/auth/login", login.url.encodedPath)
            assertEquals("Bearer a1", server.takeRequest().headers["Authorization"])
            repository.logout()
            assertEquals("/api/v1/auth/logout", server.takeRequest().url.encodedPath); assertNull(tokens.read())
        } finally { server.close() }
    }
}
