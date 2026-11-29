package com.foodrescue.app.feature.refund.remote

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.RemoteAdminRefundRepository
import com.foodrescue.app.feature.refund.domain.*
import com.foodrescue.app.feature.refund.presentation.AdminRefundsViewModel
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
class RemoteAdminRefundTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<RecordedRequest, String>>()
    private val id = "7f000000-0000-4000-8000-000000000001"
    private var status = "APPROVED"
    private var attempts = "[]"
    private var confirmCode = 200
    private var uploads = 0

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private fun view() = """{"id":"$id","orderId":"o-1","orderCode":"FR-778","status":"$status","reasonCode":"CUSTOMER_CANCELLATION",
        "reason":"Khách hủy trước giờ nhận","requestedAmount":30000.00,"approvedAmount":${if (status == "PENDING") "null" else "30000.00"},
        "refundedAmount":${if (status == "FULFILLED") "30000" else "0"},"paymentId":"p-1","paymentReference":"FT123","paymentAmount":30000,
        "refundableFromPayment":${if (status == "FULFILLED") "0" else "30000"},"customerName":"Khách A","customerEmail":"a@example.test",
        "createdAt":"2026-11-29T08:00:00Z","approvedAt":${if (status == "PENDING") "null" else "\"2026-11-29T08:05:00Z\""},"attempts":$attempts}"""
    private val conflict = """{"code":"CONFLICT","message":"This bank transaction id is already recorded","requestId":"r-9","timestamp":"x","fieldErrors":[]}"""

    private val files = object : FileUploading {
        override suspend fun upload(uri: String, fallbackName: String): StoredFileDto { uploads++; return StoredFileDto("f-$uploads", "ck.pdf") }
    }

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to (request.body?.utf8() ?: "")
                val path = request.url.encodedPath
                return when {
                    path == "/api/v1/admin/refund-requests" -> json(200, """{"content":[${view()}],"page":0,"size":50,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/admin/refund-requests/$id" -> json(200, view())
                    path == "/api/v1/admin/refund-requests/$id/confirm" -> if (confirmCode != 200) json(confirmCode, conflict) else {
                        status = "FULFILLED"
                        attempts = """[{"id":"a1","status":"SUCCEEDED","amount":30000,"bankTransactionId":"VCB.2026-001","transferredAt":"2026-11-29T09:00:00Z",
                            "recordedAt":"2026-11-29T09:01:00Z","note":null,"evidenceFileIds":["f-1"]}]"""
                        json(200, view())
                    }
                    path == "/api/v1/admin/refund-requests/$id/fail" -> {
                        attempts = """[{"id":"a0","status":"FAILED","amount":30000,"recordedAt":"2026-11-29T08:30:00Z","note":"Sai số tài khoản khách","evidenceFileIds":[]}]"""
                        json(200, view())
                    }
                    else -> json(404, """{"code":"NOT_FOUND","message":"x","requestId":"r","timestamp":"x","fieldErrors":[]}""")
                }
            }
        }
        server.start()
    }
    @After fun stop() { server.close(); Dispatchers.resetMain() }

    private fun repository(): RemoteAdminRefundRepository {
        val http = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(TokenPair("t", 0, "r", 0)), SessionEvents())
        return RemoteAdminRefundRepository(http.create(), files)
    }
    private fun posted(suffix: String) = requests.last { it.first.method == "POST" && it.first.url.encodedPath.endsWith(suffix) }
        .let { Json.parseToJsonElement(it.second).jsonObject }

    @Test fun `server states map to approve, record-transfer, failed and completed cases`() = runBlocking {
        val repo = repository()
        status = "PENDING"
        val pending = repo.load().single()
        assertEquals(AdminRefundStatus.PENDING, pending.status); assertTrue(pending.canProcess); assertFalse(pending.canRecordTransfer)
        assertEquals("FR-778", pending.reference); assertEquals(30_000L, pending.availableAmount); assertEquals("Khách A", pending.server!!.customerName)

        status = "APPROVED"
        val approved = repo.load().single()
        assertEquals(AdminRefundStatus.PROCESSING, approved.status); assertFalse(approved.canProcess); assertTrue(approved.canRecordTransfer)

        attempts = """[{"id":"a0","status":"FAILED","amount":30000,"recordedAt":"2026-11-29T08:30:00Z","note":"Sai số tài khoản khách"}]"""
        val failed = repo.load().single()
        assertEquals(AdminRefundStatus.FAILED, failed.status); assertTrue(failed.canRecordTransfer)
        assertEquals(listOf(AdminRefundStatus.PROCESSING, AdminRefundStatus.FAILED), failed.transaction!!.history.map { it.status })

        status = "FULFILLED"
        attempts = """[{"id":"a0","status":"FAILED","amount":30000,"recordedAt":"2026-11-29T08:30:00Z","note":"Sai số tài khoản khách"},
            {"id":"a1","status":"SUCCEEDED","amount":30000,"bankTransactionId":"VCB-1","recordedAt":"2026-11-29T09:01:00Z"}]"""
        val done = repo.load().single()
        assertEquals(AdminRefundStatus.COMPLETED, done.status); assertFalse(done.canRecordTransfer); assertEquals(30_000L, done.server!!.refunded)
        assertTrue(done.transaction!!.history.last().note.contains("VCB-1"))
    }

    @Test fun `confirm uploads the evidence once and sends the bank transaction`() = runBlocking {
        val repo = repository()
        val case = repo.load().single()
        val at = Instant.parse("2026-11-29T09:00:00Z").toEpochMilli()
        confirmCode = 409
        val duplicate = runCatching { repo.confirmTransfer(case, RefundTransfer(" VCB.2026-001 ", at, "content://evidence/1")) }.exceptionOrNull()
        assertTrue("$duplicate", duplicate is DuplicateBankTransaction)
        confirmCode = 200
        val done = repo.confirmTransfer(case, RefundTransfer("VCB.2026-001", at, "content://evidence/1"))
        assertEquals("the retry reuses the uploaded file", 1, uploads)
        val body = posted("/confirm")
        assertEquals("VCB.2026-001", body["bankTransactionId"]!!.jsonPrimitive.content)
        assertEquals("2026-11-29T09:00:00Z", body["transferredAt"]!!.jsonPrimitive.content)
        assertEquals("f-1", body["evidenceFileId"]!!.jsonPrimitive.content)
        assertFalse("blank note is omitted (strict DTO)", body.containsKey("note"))
        assertEquals(AdminRefundStatus.COMPLETED, done.status)
        assertTrue("already fulfilled → stale", runCatching { repo.confirmTransfer(case, RefundTransfer("VCB-2", at, "content://e/2")) }.exceptionOrNull() is StaleRefund)
    }

    @Test fun `fail keeps the obligation approved and records the reason`() = runBlocking {
        val repo = repository()
        val failed = repo.failTransfer(repo.load().single(), "  Sai số tài khoản khách ")
        assertEquals("Sai số tài khoản khách", posted("/fail")["note"]!!.jsonPrimitive.content)
        assertEquals(AdminRefundStatus.FAILED, failed.status); assertTrue(failed.canRecordTransfer)
    }

    @Test fun `view model validates the transfer form before confirming`() {
        val vm = AdminRefundsViewModel(SavedStateHandle(), repository(), clock = { Instant.parse("2026-11-29T09:30:00Z").toEpochMilli() })
        vm.refresh(); waitFor { vm.state.cases.isNotEmpty() && !vm.state.busy }
        vm.open(vm.state.cases.single().key); waitFor { !vm.state.busy }
        vm.prepareTransfer(RefundTransferAction.CONFIRM)
        assertEquals("16:30 · 29/11/2026", vm.state.transferredAt)
        vm.reviewTransfer()
        assertFalse(vm.state.confirming)
        assertNotNull(vm.state.bankTransactionError); assertNotNull(vm.state.evidenceError); assertNull(vm.state.transferTimeError)
        vm.bankTransactionId("VCB.2026-001"); vm.evidence("content://evidence/1", "ck.pdf"); vm.transferredAt("16:00 29/11/2026")
        vm.reviewTransfer(); assertTrue(vm.state.confirming)
        vm.submitTransfer(); waitFor { !vm.state.busy && vm.state.transferAction == null }
        assertEquals("Đã ghi nhận chuyển khoản hoàn tiền", vm.state.notice)
        assertEquals(AdminRefundStatus.COMPLETED, vm.state.selected!!.status)
        assertEquals("2026-11-29T09:00:00Z", posted("/confirm")["transferredAt"]!!.jsonPrimitive.content)
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) { check(System.currentTimeMillis() < deadline) { "timeout" }; Thread.sleep(10) }
    }
}
