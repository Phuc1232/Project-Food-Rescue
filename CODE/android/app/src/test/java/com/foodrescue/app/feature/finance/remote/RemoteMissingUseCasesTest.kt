package com.foodrescue.app.feature.finance.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.*
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.auth.domain.*
import com.foodrescue.app.feature.auth.presentation.ChangePasswordViewModel
import com.foodrescue.app.feature.auth.presentation.PasswordField
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.finance.presentation.periodStart
import com.foodrescue.app.feature.store.domain.AuditFilter
import com.foodrescue.app.feature.store.domain.AuditObject
import com.foodrescue.app.feature.store.domain.AuditPeriod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.*
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/** Payout verification, statistics, unmatched payments, audit log, box block and change password against a fake server. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteMissingUseCasesTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<RecordedRequest, String>>()
    private val store = "5f000000-0000-4000-8000-000000000001"
    private var verified = false
    private var passwordCode = 204

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private fun error(code: Int, name: String) = json(code, """{"code":"$name","message":"x","requestId":"r","timestamp":"x","fieldErrors":[]}""")
    private fun account() = """{"id":"acc-1","bankCode":"VCB","accountNumberMasked":"******6789","accountHolderName":"NGUYEN VAN AN",
        "accountVersion":2,"verifiedAt":${if (verified) "\"2026-11-29T09:00:00Z\"" else "null"},"effectiveUntil":null}"""
    private val settlement = """{"id":"st-1","storeId":"$store","settlementCode":"ST1","periodStartsAt":"2026-11-01T00:00:00Z",
        "periodEndsAt":"2026-11-29T00:00:00Z","status":"CONFIRMED","totalAmount":27000,"payableAmount":27000,"remainingPayableAmount":27000,
        "confirmedAt":"2026-11-29T08:00:00Z","lines":[],"payouts":[],"heldItems":[],"unresolvedExceptions":[]}"""

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to (request.body?.utf8() ?: "")
                val path = request.url.encodedPath
                return when {
                    path == "/api/v1/admin/stores" -> json(200, """{"content":[{"id":"$store","name":"Tiệm A","status":"ACTIVE","owner":{"id":"o","displayName":"Chủ"},
                        "createdAt":"2026-11-01T00:00:00Z"}],"page":0,"size":100,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/admin/finance/settlements" -> json(200, """{"content":[$settlement],"page":0,"size":100,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/admin/finance/settlements/st-1" -> json(200, settlement)
                    path == "/api/v1/admin/finance/stores/$store/payout-accounts" -> json(200, """{"activeAccount":${account()},"versions":[]}""")
                    path == "/api/v1/admin/finance/stores/$store/payout-accounts/acc-1/verify" -> { verified = true; json(200, account()) }
                    path == "/api/v1/admin/finance/statistics" -> json(200, """{"totalOrderCount":3,"orderCountsByStatus":{"COMPLETED":2,"CANCELLED":1},
                        "ledger":{"verifiedCollectedAmount":90000.00,"verifiedRefundedAmount":30000,"netCommissionAmount":6000},
                        "settlementAndHold":{"heldAmount":5000,"totalEstimatedPayableAmount":49000},
                        "byStore":[{"storeId":"$store","storeName":"Tiệm A","totalOrderCount":3,"ledger":{"completedOrderGrossRevenue":60000}}]}""")
                    path == "/api/v1/admin/payments" -> when (request.url.queryParameter("bucket")) {
                        "UNASSIGNED" -> json(200, """{"content":[{"id":"p-1","providerTransactionId":"FT1","amount":15000,"status":"REQUIRES_REVIEW",
                            "bucket":"UNASSIGNED","receivedAt":"2026-11-29T09:00:00Z"}],"page":0,"size":100,"totalElements":1,"totalPages":1}""")
                        "RECEIVED" -> json(200, """{"content":[{"id":"p-2","providerTransactionId":"FT2","orderCode":"FR-2","amount":10000,
                            "status":"REQUIRES_REVIEW","bucket":"RECEIVED","receivedAt":"2026-11-29T10:00:00Z"}],"page":0,"size":100,"totalElements":1,"totalPages":1}""")
                        else -> json(200, """{"content":[],"page":0,"size":100,"totalElements":0,"totalPages":0}""")
                    }
                    path == "/api/v1/admin/payments/p-1/assign" -> if (requests.count { it.first.url.encodedPath == path } > 1) error(409, "CONFLICT")
                        else json(200, """{"id":"p-1","providerTransactionId":"FT1","orderCode":"FR-1","amount":15000,"status":"REQUIRES_REVIEW",
                            "bucket":"REFUND_PENDING","receivedAt":"2026-11-29T09:00:00Z"}""")
                    path == "/api/v1/admin/payment-reconciliation/run" -> json(200, """{"checked":4,"expiredRequests":1,"ordersReleased":1,"missingWebhook":0,"providerErrors":0}""")
                    path == "/api/v1/admin/audit-logs" -> json(200, """{"content":[{"id":"a1","entityType":"PHYSICAL_BOX","action":"BOX_PACKED",
                        "actorDisplayName":"Nhân viên A","actorRole":"STAFF","occurredAt":"2026-11-29T08:00:00Z"},{"id":"a2","entityType":"PHYSICAL_BOX",
                        "action":"ADMIN_BOX_BLOCK","actorDisplayName":"Admin B","actorRole":"ADMIN","occurredAt":"2026-11-29T09:00:00Z"}],
                        "page":0,"size":100,"totalElements":2,"totalPages":1}""")
                    path == "/api/v1/admin/boxes/b-1/block" -> json(200, """{"boxId":"b-1"}""")
                    path == "/api/v1/auth/change-password" -> if (passwordCode == 204) MockResponse.Builder().code(204).build() else error(passwordCode, "AUTHENTICATION_FAILED")
                    path == "/api/v1/auth/refresh" -> json(200, """{"accessToken":"t2","tokenType":"Bearer","expiresAt":"2026-12-01T00:00:00Z",
                        "refreshToken":"r2","refreshExpiresAt":"2026-12-08T00:00:00Z"}""")
                    path == "/api/v1/auth/login" -> json(200, """{"accessToken":"t-new","tokenType":"Bearer","expiresAt":"2026-12-01T00:00:00Z",
                        "refreshToken":"r-new","refreshExpiresAt":"2026-12-08T00:00:00Z"}""")
                    path == "/api/v1/accounts/me" -> json(200, """{"id":"u-1","email":"a@example.test","displayName":"An","roles":["CUSTOMER"],"version":1,"stores":[]}""")
                    else -> error(404, "NOT_FOUND")
                }
            }
        }
        server.start()
    }
    @After fun stop() { server.close(); Dispatchers.resetMain() }

    private val tokens = InMemoryTokenStore(TokenPair("t", 0, "r", 0))
    private val http by lazy { HttpClientFactory(ApiConfig(server.url("/").toString()), tokens, SessionEvents()) }
    private fun posted(suffix: String) = requests.last { it.first.method == "POST" && it.first.url.encodedPath.endsWith(suffix) }

    @Test fun `unverified payout account blocks payout until the admin verifies the shown version`() = runBlocking {
        val repo = RemoteAdminSettlementRepository(http.create(), object : FileUploading {
            override suspend fun upload(uri: String, fallbackName: String) = StoredFileDto("f", "x.pdf") })
        val item = repo.load().settlements.single()
        assertNull(item.payout); assertTrue(SettlementIssue.BANK in item.issues); assertTrue(item.actions.isEmpty())
        assertEquals(2L, item.unverifiedAccount!!.version); assertEquals("******6789", item.unverifiedAccount!!.maskedNumber)
        val ready = repo.verifyPayoutAccount(item, "Đã gọi chủ tài khoản")
        val body = Json.parseToJsonElement(posted("/verify").second).jsonObject
        assertEquals(2L, body["expectedVersion"]!!.jsonPrimitive.long); assertEquals("Đã gọi chủ tài khoản", body["note"]!!.jsonPrimitive.content)
        assertNull(ready.unverifiedAccount); assertNotNull(ready.payout); assertEquals(listOf(SettlementAction.START), ready.actions)
    }

    @Test fun `statistics, unmatched payments, reconciliation and audit log map the server views`() = runBlocking {
        val stats = RemoteFinanceStatisticsRepository(http.create()).statistics(store, 1_000)
        assertEquals("1970-01-01T00:00:01Z", requests.last { it.first.url.encodedPath.endsWith("/statistics") }.first.url.queryParameter("from"))
        assertEquals(3L, stats.totalOrders); assertEquals(2L, stats.ordersByStatus["COMPLETED"])
        assertEquals(90_000L, stats.totals.collected); assertEquals(49_000L, stats.totals.estimatedPayable)
        assertEquals(60_000L, stats.byStore.single().totals.completedRevenue)

        val payments = RemoteAdminPaymentRepository(http.create())
        val needs = payments.list(PaymentBucket.NEEDS_ACTION)
        assertEquals(listOf("p-2", "p-1"), needs.map { it.id })
        assertTrue(needs.single { it.id == "p-1" }.assignable); assertFalse("already linked to an order", needs.single { it.id == "p-2" }.assignable)
        val assigned = payments.assign("p-1", " FR-1 ", "Khách gửi ảnh chuyển khoản")
        assertEquals("FR-1", Json.parseToJsonElement(posted("/assign").second).jsonObject["orderCode"]!!.jsonPrimitive.content)
        assertEquals("FR-1", assigned.orderCode); assertFalse(assigned.assignable)
        assertTrue(runCatching { payments.assign("p-1", "FR-1", "Lần hai bị từ chối") }.exceptionOrNull() is PaymentAlreadyAssigned)
        assertEquals(4, payments.reconcile().checked)

        val supervision = RemoteStoreSupervisionRepository(http.create(), http.create())
        val now = Instant.parse("2026-11-30T00:00:00Z").toEpochMilli()
        val entries = supervision.history(store, AuditFilter(AuditObject.BOX, AuditPeriod.DAYS_7, actor = "admin"), now)
        val query = requests.last { it.first.url.encodedPath == "/api/v1/admin/audit-logs" }.first.url
        assertEquals("PHYSICAL_BOX", query.queryParameter("entityType")); assertEquals("2026-11-23T00:00:00Z", query.queryParameter("from"))
        assertEquals(listOf("a2"), entries.map { it.id })
        assertEquals(2, supervision.history(store, AuditFilter(AuditObject.ALL, AuditPeriod.ALL), now).size)
        assertNull(requests.last { it.first.url.encodedPath == "/api/v1/admin/audit-logs" }.first.url.queryParameter("from"))
    }

    @Test fun `box block sends the idempotency key and reason`() = runBlocking {
        val supervision = RemoteStoreSupervisionRepository(http.create(), http.create())
        runCatching { supervision.blockBox(store, "b-1", "  Hộp hở bao bì khi kiểm tra  ", "key-7") }
        val sent = posted("/block")
        assertEquals("key-7", sent.first.headers[IDEMPOTENCY_HEADER])
        assertEquals("Hộp hở bao bì khi kiểm tra", Json.parseToJsonElement(sent.second).jsonObject["reason"]!!.jsonPrimitive.content)
    }

    @Test fun `change password signs in again with the new password and reports a wrong current password`() = runBlocking {
        val auth = RemoteAuthRepository(http.create(), http.create(), tokens)
        passwordCode = 401
        assertTrue(runCatching { auth.changePassword("a@example.test", "sai", "Mat-khau-moi-2026!") }.exceptionOrNull() is WrongCurrentPassword)
        passwordCode = 204
        val session = auth.changePassword("a@example.test", "Mat-khau-cu-2026!", "Mat-khau-moi-2026!")
        assertEquals("u-1", session.accountId); assertEquals("t-new", tokens.read()!!.accessToken)
        val login = Json.parseToJsonElement(posted("/auth/login").second).jsonObject
        assertEquals("Mat-khau-moi-2026!", login["password"]!!.jsonPrimitive.content)
    }

    @Test fun `change password form validates before calling the server`() = runBlocking {
        val calls = mutableListOf<String>()
        val vm = ChangePasswordViewModel(object : AuthRepository {
            override suspend fun register(name: String, email: String, password: String) = Unit
            override suspend fun verifyEmail(email: String, code: String) = Unit
            override suspend fun resendVerification(email: String) = Unit
            override suspend fun login(email: String, password: String) = error("unused")
            override suspend fun forgotPassword(email: String) = Unit
            override suspend fun resetPassword(email: String, code: String, newPassword: String) = Unit
            override suspend fun currentSession(): AccountSession? = null
            override suspend fun updateDisplayName(name: String, version: Long) = error("unused")
            override suspend fun logout() = Unit
            override suspend fun logoutAll() = Unit
            override suspend fun changePassword(email: String, currentPassword: String, newPassword: String): AccountSession {
                calls += newPassword
                return AccountSession("u", com.foodrescue.app.feature.account.domain.CustomerProfile("An", email), 1, false, emptyList())
            }
        })
        vm.change(PasswordField.CURRENT, "Mat-khau-cu-2026!"); vm.change(PasswordField.NEW, "ngan"); vm.change(PasswordField.CONFIRM, "ngan")
        vm.submit("a@example.test") {}
        assertTrue(PasswordField.NEW in vm.state.fieldErrors); assertTrue(calls.isEmpty())
        vm.change(PasswordField.NEW, "Mat-khau-moi-2026!"); vm.change(PasswordField.CONFIRM, "Mat-khau-khac-2026!")
        vm.submit("a@example.test") {}
        assertTrue(PasswordField.CONFIRM in vm.state.fieldErrors); assertTrue(calls.isEmpty())
        vm.change(PasswordField.CONFIRM, "Mat-khau-moi-2026!")
        var changed: AccountSession? = null
        vm.submit("a@example.test") { changed = it }
        assertEquals(listOf("Mat-khau-moi-2026!"), calls); assertNotNull(changed); assertEquals("", vm.state.current)
    }

    @Test fun `this month starts at local midnight of the first day`() {
        val now = Instant.parse("2026-11-29T20:00:00Z").toEpochMilli() // 30/11 03:00 in Vietnam
        assertEquals(Instant.parse("2026-10-31T17:00:00Z").toEpochMilli(), periodStart(null, true, now))
        assertEquals(now - 7 * 86_400_000L, periodStart(7, false, now)); assertNull(periodStart(null, false, now))
    }
}
