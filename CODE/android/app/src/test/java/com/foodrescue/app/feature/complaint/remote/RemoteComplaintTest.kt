package com.foodrescue.app.feature.complaint.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.complaint.data.remote.*
import com.foodrescue.app.feature.complaint.domain.*
import kotlinx.coroutines.runBlocking
import mockwebserver3.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Regression: a failed receipt must not produce a different attachment list under the same idempotency key. */
class RemoteComplaintTest {
    private val server = MockWebServer()
    private var uploads = 0
    private val files = object : FileUploading {
        override suspend fun upload(uri: String, fallbackName: String) = StoredFileDto("file-${++uploads}")
    }
    private val drafts = object : ComplaintRepository {
        override fun load() = emptyList<CustomerComplaint>()
        override fun loadDraft(): ComplaintDraft? = null
        override fun saveDraft(draft: ComplaintDraft?) = Unit
        override fun submit(complaint: CustomerComplaint) = false
    }
    @Before fun start() { server.start() }
    @After fun stop() { server.close() }
    private fun repo() = RemoteComplaintRepository(HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(), SessionEvents()).create(), files, drafts)
    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()
    private fun detail(status: String = "OPEN") = """{"id":"remote-id","orderId":"o1","type":"FOOD_SAFETY","status":"$status",
        "createdAt":"2026-11-29T10:00:00Z","description":"${"Mô tả bằng chứng bổ sung. ".repeat(100)}","attachmentFileIds":["file-1"],
        "decision":"Hoàn một phần theo bằng chứng","outcome":"PARTIAL","approvedRefundAmount":12000.00}"""
    @Test fun `retries confirmed submit with the same body key and uploaded ids`() = runBlocking {
        val repo = repo()
        val item = CustomerComplaint("intent-id", ComplaintOrder("o1", "FR", "Tiệm", "Hộp", 1, 30000, 1), ComplaintReason.FOOD_QUALITY,
            "Thực phẩm có dấu hiệu hư hỏng sau khi nhận hàng.", listOf(ComplaintEvidence("ev", "ev.png", "image/png", 100, "content://ev")), ComplaintStatus.PENDING, 1, 1)
        server.enqueue(json("""{"code":"SERVICE_UNAVAILABLE","message":"receipt lost"}""", 503))
        assertTrue(runCatching { repo.submitConfirmed(item) }.isFailure)
        val first = server.takeRequest(); val body = first.body!!.utf8()
        server.enqueue(json(detail()))
        val sent = repo.submitConfirmed(item)
        val retry = server.takeRequest()
        assertEquals(first.headers[IDEMPOTENCY_HEADER], retry.headers[IDEMPOTENCY_HEADER]); assertEquals(body, retry.body!!.utf8())
        assertEquals(1, uploads); assertEquals("remote-id", sent.id)
        assertTrue("server supplements may exceed the draft length limit", sent.description.length > MAX_COMPLAINT_LENGTH)
        assertEquals(12000L, sent.server!!.approvedRefundAmount)
    }
    @Test fun `supplement checks server status before retrying an unknown result`() = runBlocking {
        val repo = repo()
        server.enqueue(json(detail("INVESTIGATING")))
        val result = repo.supplement("remote-id", "Bổ sung ảnh thực phẩm theo yêu cầu.", emptyList())
        assertEquals("INVESTIGATING", result.server!!.status)
        assertEquals("GET", server.takeRequest().method); assertEquals(1, server.requestCount)
    }
}
