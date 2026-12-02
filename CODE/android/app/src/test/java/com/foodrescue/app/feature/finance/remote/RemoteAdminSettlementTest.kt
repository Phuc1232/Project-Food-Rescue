package com.foodrescue.app.feature.finance.remote

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.RemoteAdminSettlementRepository
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.finance.presentation.AdminFinanceViewModel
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

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteAdminSettlementTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<RecordedRequest, String>>()
    private val store = "5a1c3f00-2222-4c1b-9a51-000000000002"
    private val id = "6b000000-0000-4000-8000-000000000001"
    private var status = "DRAFT"
    private var payouts = "[]"
    private var overlap = false
    private var extraStorePage = false
    private var legacy = false
    private val orders = """[{"orderId":"o-1","orderCode":"FR-1","quantity":2,"includesSale":true,
        "commissionBps":1000,"grossAmount":30000.00,"commissionAmount":3000,"refundedAmount":0,
        "noShowAmount":0,"storeAdjustmentAmount":0,"storeAmount":27000}]"""

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private fun detail() = """{"id":"$id","storeId":"$store","settlementCode":"STL-1","periodStartsAt":"2026-11-22T17:00:00Z","periodEndsAt":"2026-11-29T17:00:00Z",
        "status":"$status","totalAmount":27000.00,"payableAmount":27000.00,"recoveryAmount":0,"carriedOverRecoveryAmount":0,"verifiedPaidAmount":0,
        "pendingPayoutAmount":0,"remainingPayableAmount":27000,"confirmedAt":${if (status == "DRAFT") "null" else "\"2026-11-29T10:00:00Z\""},
        "snapshotTakenAt":"2026-11-29T09:00:00Z","lines":[{"id":"l1","ledgerEntryId":"e1","orderId":"o-1","orderCode":"FR-1","entryType":"STORE_PAYABLE","amount":27000}],
        "heldItems":[{"orderId":"o-2","ledgerEntryId":null,"reason":"OPEN_COMPLAINT","amount":45000,"detail":"Khiếu nại đang mở"}],
        "orders":${if (legacy) "null" else orders},"unresolvedExceptions":[],"payouts":$payouts}"""

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to (request.body?.utf8() ?: "")
                val path = request.url.encodedPath
                return when {
                    path == "/api/v1/admin/stores" && request.url.queryParameter("page") == "1" -> json(200,
                        """{"content":[{"id":"new","name":"Quán Ngon","status":"ACTIVE","owner":{"id":"v","displayName":"B"},
                        "createdAt":"2026-11-01T00:00:00Z"}],"page":1,"size":2,"totalElements":3,"totalPages":2}""")
                    path == "/api/v1/admin/stores" -> json(200, """{"content":[{"id":"$store","name":"Tiệm An","status":"ACTIVE","owner":{"id":"u","displayName":"An"},
                        "createdAt":"2026-11-01T00:00:00Z"},{"id":"x","name":"Tiệm chờ duyệt","status":"PENDING_APPROVAL","owner":{"id":"v","displayName":"B"},
                        "createdAt":"2026-11-01T00:00:00Z"}],"page":0,"size":2,"totalElements":${if (extraStorePage) 3 else 2},"totalPages":${if (extraStorePage) 2 else 1}}""")
                    path == "/api/v1/admin/stores/$store" -> json(200, """{"profile":{"id":"$store","name":"Tiệm An","address":"1 Lê Lợi","latitude":10.7,"longitude":106.7,
                        "status":"ACTIVE","timezone":"Asia/Ho_Chi_Minh","version":1,"openingHours":[]},"owner":{"id":"u","displayName":"An"}}""")
                    path == "/api/v1/admin/finance/statistics" && !legacy -> json(200, """{"ledger":{
                        "verifiedCollectedAmount":213000,"verifiedRefundedAmount":30000,"pendingRefundAmount":15000,
                        "netCommissionAmount":6300,"eligibleCommissionAmount":300}}""")
                    path == "/api/v1/admin/finance/settlements" -> json(200, """{"content":[${detail()}],"page":0,"size":50,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/admin/finance/settlements/$id" -> json(200, detail())
                    path == "/api/v1/admin/finance/settlements/draft" -> if (overlap)
                        json(409, """{"code":"CONFLICT","message":"Settlement period overlaps or precedes a confirmed period","requestId":"r","timestamp":"x","fieldErrors":[]}""")
                        else json(200, detail())
                    path == "/api/v1/admin/finance/settlements/$id/confirm" -> { status = "CONFIRMED"; json(200, detail()) }
                    path == "/api/v1/admin/finance/settlements/$id/payouts" -> {
                        payouts = """[{"id":"p1","settlementId":"$id","amount":27000,"transferReference":"VCB-0001","status":"PENDING","transferredAt":null,"confirmedAt":null}]"""
                        json(201, """{"id":"p1","status":"PENDING"}""")
                    }
                    path == "/api/v1/admin/finance/payouts/p1/verify" -> {
                        status = "PAID"
                        payouts = """[{"id":"p1","amount":27000,"transferReference":"VCB-0002","status":"VERIFIED","transferredAt":"2026-11-29T11:30:00Z","confirmedAt":"2026-11-29T12:00:00Z"}]"""
                        json(200, """{"id":"p1","status":"VERIFIED"}""")
                    }
                    path == "/api/v1/admin/finance/payouts/p1/fail" -> {
                        payouts = """[{"id":"p1","amount":27000,"transferReference":"VCB-0001","status":"FAILED","failureReason":"Sai số tài khoản","confirmedAt":"2026-11-29T11:00:00Z"}]"""
                        json(200, """{"id":"p1","status":"FAILED"}""")
                    }
                    path == "/api/v1/admin/finance/stores/$store/payout-accounts" -> json(200, """{"activeAccount":{"id":"acc","storeId":"$store","bankCode":"VCB",
                        "accountNumberMasked":"******6789","accountHolderName":"NGUYEN AN","accountVersion":2,"verifiedAt":"2026-11-20T00:00:00Z","effectiveFrom":"x"},"versions":[]}""")
                    path == "/api/v1/admin/finance/stores/$store/payout-accounts/active-for-payout" -> json(200, """{"id":"acc","storeId":"$store","bankCode":"VCB",
                        "accountNumber":"0123456789","accountHolderName":"NGUYEN AN","accountVersion":2,"verifiedAt":"2026-11-20T00:00:00Z"}""")
                    else -> json(404, """{"code":"NOT_FOUND","message":"x","requestId":"r","timestamp":"x","fieldErrors":[]}""")
                }
            }
        }
        server.start()
    }
    @After fun stop() { server.close(); Dispatchers.resetMain() }

    private var uploads = 0
    private val files = object : FileUploading {
        override suspend fun upload(uri: String, fallbackName: String): StoredFileDto { uploads++; return StoredFileDto("ev-$uploads") }
    }
    private fun repository() = RemoteAdminSettlementRepository(
        HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(TokenPair("t", 0, "r", 0)), SessionEvents()).create(), files)
    private fun posted(suffix: String) = requests.last { it.first.method == "POST" && it.first.url.encodedPath.endsWith(suffix) }
        .let { Json.parseToJsonElement(it.second).jsonObject }
    private fun reveals() = requests.count { it.first.url.encodedPath.endsWith("/active-for-payout") }

    @Test fun `draft request, lines and held orders`() = runBlocking {
        val repo = repository()
        assertEquals(listOf("Tiệm An"), repo.draftStores().map { it.name })
        val period = RevenueWindow(Instant.parse("2026-11-22T17:00:00Z").toEpochMilli(), Instant.parse("2026-11-29T17:00:00Z").toEpochMilli())
        val draft = repo.createDraft(store, period)
        val body = posted("/settlements/draft")
        assertEquals(store, body["storeId"]!!.jsonPrimitive.content)
        assertEquals("2026-11-22T17:00:00Z", body["periodStartsAt"]!!.jsonPrimitive.content)
        assertEquals("2026-11-29T17:00:00Z", body["periodEndsAt"]!!.jsonPrimitive.content)
        assertEquals(SettlementStatus.PENDING, draft.record.status); assertEquals(listOf(SettlementAction.CONFIRM), draft.actions)
        assertTrue(draft.canRebuild); assertEquals("Tiệm An", draft.storeName)
        assertEquals("FR-1", draft.record.lines.single().reference); assertEquals(27_000L, draft.record.net)
        assertEquals(30_000L, draft.record.gross)
        assertEquals(3_000L, draft.record.commission)
        assertEquals(2, draft.record.lines.single().quantity)
        assertEquals(1000, draft.record.lines.single().commissionBps)
        assertEquals(SettlementSystemTotals(213000, 30000, 15000, 300), repo.load().systemTotals)
        assertEquals("Đang có khiếu nại", draft.held.single().reason); assertEquals(45_000L, draft.held.single().amount)
        assertEquals("listing does not reveal the account number", 0, reveals())
        overlap = true
        assertTrue(runCatching { repo.createDraft(store, period) }.exceptionOrNull() is SettlementPeriodConflict)
    }

    @Test fun `old API preserves payable and marks order breakdown and totals unavailable`() = runBlocking {
        legacy = true
        val snapshot = repository().load()
        assertNull(snapshot.systemTotals)
        val record = snapshot.settlements.single().record
        assertEquals(false, record.balances?.hasOrderBreakdown)
        assertEquals(27_000L, record.net)
        assertEquals(27_000L, record.lines.single().net)
    }

    @Test fun `confirm, pending payout with reference, then fail`() = runBlocking {
        val repo = repository()
        val draft = repo.load().settlements.single()
        val ready = repo.decide(draft, SettlementDecision(SettlementAction.CONFIRM, "Đã kiểm tra số liệu"))
        assertEquals(SettlementStatus.READY, ready.record.status)
        assertEquals(listOf(SettlementAction.START), ready.actions); assertEquals(SettlementAction.START, ready.referenceAction)
        val processing = repo.decide(ready, SettlementDecision(SettlementAction.START, "Chuyển khoản kỳ tuần 48", " VCB-0001 "))
        val payout = posted("/payouts")
        assertEquals("PENDING", payout["status"]!!.jsonPrimitive.content)
        assertEquals("VCB-0001", payout["transferReference"]!!.jsonPrimitive.content)
        assertEquals(27000, payout["amount"]!!.jsonPrimitive.int); assertEquals(2, payout["expectedAccountVersion"]!!.jsonPrimitive.int)
        assertEquals(1, reveals())
        assertEquals(SettlementStatus.PROCESSING, processing.record.status)
        assertEquals(listOf(SettlementAction.COMPLETE, SettlementAction.FAIL), processing.actions)
        val failed = repo.decide(processing, SettlementDecision(SettlementAction.FAIL, "Sai số tài khoản"))
        assertEquals("Sai số tài khoản", posted("/fail")["reason"]!!.jsonPrimitive.content)
        assertEquals(SettlementStatus.FAILED, failed.record.status); assertEquals("Sai số tài khoản", failed.record.failureReason)
        assertEquals("a failed payout can be retried, never voided", listOf(SettlementAction.START), failed.actions)
        assertTrue("stale status is rejected", runCatching { repo.decide(ready, SettlementDecision(SettlementAction.START, "x", "VCB-0002")) }.exceptionOrNull() is StaleFinanceData)
        val again = repo.decide(failed, SettlementDecision(SettlementAction.START, "Chuyển lại sau khi sửa", "VCB-0002"))
        assertTrue(again.needsEvidence(SettlementAction.COMPLETE))
        val paid = repo.decide(again, SettlementDecision(SettlementAction.COMPLETE, "Đã đối chiếu sao kê",
            transferredAtMillis = Instant.parse("2026-11-29T11:30:00Z").toEpochMilli(), evidenceUri = "content://statement/1"))
        val verify = posted("/p1/verify")
        assertEquals("2026-11-29T11:30:00Z", verify["transferredAt"]!!.jsonPrimitive.content)
        assertEquals("ev-1", verify["evidenceFileId"]!!.jsonPrimitive.content); assertEquals(1, uploads)
        assertEquals(SettlementStatus.PAID, paid.record.status); assertEquals("VCB-0002", paid.record.transferReference)
    }

    @Test fun `unsettled stores on later pages are searchable and preselected without writing a period`() {
        extraStorePage = true
        val vm = AdminFinanceViewModel(SavedStateHandle(), repository())
        vm.refresh()
        waitFor { vm.state.snapshot != null && !vm.state.busy }
        assertEquals(listOf("new"), vm.state.storesWithoutPeriod.map { it.storeId })
        assertEquals(listOf(store), vm.state.visible.map { it.serverStoreId })
        vm.search("quan ngon")
        assertTrue(vm.state.visible.isEmpty())
        assertEquals("Quán Ngon", vm.state.storesWithoutPeriod.single().name)
        vm.filter(SettlementStatus.READY)
        assertTrue(vm.state.storesWithoutPeriod.isEmpty())
        vm.filter(null)
        vm.startDraft(vm.state.storesWithoutPeriod.single().storeId)
        waitFor { vm.state.draft != null && !vm.state.busy }
        assertEquals("new", vm.state.draft!!.storeId)
        assertFalse(requests.any { it.first.method == "POST" })
    }

    @Test fun `view model drafts a period from typed dates`() {
        val now = Instant.parse("2026-11-29T09:00:00Z").toEpochMilli()
        val vm = AdminFinanceViewModel(SavedStateHandle(), repository(), clock = { now })
        vm.clear() // Leaving the admin route clears transient state before the same admin returns.
        assertTrue(vm.state.canCreate)
        vm.startDraft(store); waitFor { vm.state.draft != null && !vm.state.busy }
        assertEquals("23/11/2026", vm.state.draft!!.start); assertEquals("29/11/2026", vm.state.draft!!.end)
        vm.draftStart("31/02/2026"); vm.submitDraft()
        assertNotNull(vm.state.draft!!.periodError)
        vm.draftStart("23/11/2026"); vm.submitDraft(); waitFor { vm.state.draft == null && !vm.state.busy }
        assertEquals("Đã lập bảng đối soát", vm.state.notice)
        assertEquals(SettlementStatus.PENDING, vm.state.selected!!.record.status)
        assertEquals("end day included: 30/11 00:00 Vietnam time", "2026-11-29T17:00:00Z", posted("/settlements/draft")["periodEndsAt"]!!.jsonPrimitive.content)
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) { check(System.currentTimeMillis() < deadline) { "timeout" }; Thread.sleep(10) }
    }
}
