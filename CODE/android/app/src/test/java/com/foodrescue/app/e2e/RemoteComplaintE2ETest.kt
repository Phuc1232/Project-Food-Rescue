package com.foodrescue.app.e2e

import com.foodrescue.app.feature.account.data.remote.*
import com.foodrescue.app.feature.complaint.data.remote.RemoteComplaintRepository
import com.foodrescue.app.feature.complaint.domain.*
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.refund.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** Opt-in: customer evidence → request-info → supplement → partial decision → manual refund → customer result. */
class RemoteComplaintE2ETest {
    private class Drafts : ComplaintRepository {
        override fun load() = emptyList<CustomerComplaint>()
        override fun loadDraft(): ComplaintDraft? = null
        override fun saveDraft(draft: ComplaintDraft?) = Unit
        override fun submit(complaint: CustomerComplaint) = false
    }
    @Test fun `customer supplements an image complaint and receives a partial refund`() = runBlocking {
        assumeTrue("requires setup_staff.py", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val customer = E2e.login(E2e.s("customer")); val admin = E2e.login(E2e.s("admin"))
        val order = E2e.completedOrder(E2e.login(E2e.s("staff")), E2e.login(E2e.s("owner")), customer, E2e.s("store"), E2e.s("batch"))
        val images = E2e.ImageUploader(customer.http.create())
        val repo = RemoteComplaintRepository(customer.http.create(), customer.http.create(), images, Drafts())
        fun image(id: String) = ComplaintEvidence(id, "$id.png", "image/png", 68, "content://evidence/$id")
        val now = System.currentTimeMillis()
        val draft = CustomerComplaint(UUID.randomUUID().toString(), ComplaintOrder(order, "FR", "Tiệm", "Hộp bánh", 1, 30000, now),
            ComplaintReason.FOOD_QUALITY, "Bánh có dấu hiệu hư hỏng, cần kiểm tra và hoàn lại một phần.", listOf(image("first")), ComplaintStatus.PENDING, now, now)
        val sent = repo.submitConfirmed(draft)
        assertEquals(ComplaintStatus.PENDING, sent.status); assertEquals(1, sent.server!!.attachmentFileIds.size)
        assertEquals(sent.id, repo.submitConfirmed(draft).id); assertEquals(1, images.count)
        val reviews = RemoteComplaintReviewRepository(admin.http.create(), RemoteCustomerOrderGateway(admin.http.create(), RemoteCatalogRepository(admin.http.create())))
        val received = reviews.review(reviews.load().single { it.complaint.id == sent.id }, ComplaintReviewAction.RECEIVED, "", 0)
        assertEquals("INVESTIGATING", received.complaint.server!!.status)
        val awaiting = reviews.review(received, ComplaintReviewAction.INFO_REQUESTED,
            "Vui lòng bổ sung ảnh nhãn hộp và ảnh thực phẩm bên trong.", 0)
        assertEquals("AWAITING_EVIDENCE", awaiting.complaint.server!!.status)
        assertEquals("AWAITING_EVIDENCE", repo.refresh().single { it.id == sent.id }.server!!.status)
        val supplemented = repo.supplement(sent.id, "Tôi bổ sung ảnh nhãn hộp và tình trạng thực phẩm theo yêu cầu.", listOf(image("second")))
        assertEquals("INVESTIGATING", supplemented.server!!.status); assertEquals(2, supplemented.server!!.attachmentFileIds.size)
        assertEquals(2, images.count)
        val decided = reviews.review(reviews.load().single { it.complaint.id == sent.id }, ComplaintReviewAction.REFUND_REQUESTED,
            "Đã kiểm tra bằng chứng, hoàn một phần do lỗi của nền tảng.", 12000, ComplaintLiability.PLATFORM)
        assertEquals("PARTIAL", decided.complaint.server!!.outcome); assertEquals(12000L, decided.complaint.server!!.approvedRefundAmount)
        // UC-65 step 7: the case cannot be closed while its refund is not fulfilled.
        assertTrue(runCatching { reviews.close(reviews.load().single { it.complaint.id == sent.id }) }.exceptionOrNull() is ComplaintRefundPending)
        val refunds = RemoteAdminRefundRepository(admin.http.create(), E2e.PdfUploader(admin.http.create()))
        val approved = refunds.decide(refunds.load().single { it.orderId == order }, true, "Duyệt hoàn tiền theo kết quả khiếu nại")
        refunds.confirmTransfer(approved, RefundTransfer("E2E-COMPLAINT-${UUID.randomUUID()}", System.currentTimeMillis() - 1000,
            "content://statement/1", "Đã đối chiếu chuyển khoản"))
        val result = repo.refresh().single { it.id == sent.id }
        assertEquals(ComplaintStatus.RESOLVED, result.status)
        assertEquals(12000L, result.server!!.approvedRefundAmount); assertEquals(12000L, result.server!!.refundedAmount)
        assertTrue(result.response!!.contains("hoàn một phần"))
        // The server closes the case itself once the last refund is fulfilled; a manual close is then stale.
        val closed = reviews.load().single { it.complaint.id == sent.id }
        assertEquals("CLOSED", closed.complaint.server!!.status); assertFalse(closed.canClose)
        val ledger = admin.http.create<AdminApi>().orderLedger(order)
        assertTrue(ledger.balanced)
        assertEquals(0L, ledger.storeAdjustment)
        assertEquals(-12000L, ledger.commissionAdjustment)
        assertTrue(runCatching { reviews.close(closed) }.exceptionOrNull() is StaleComplaintReview)
    }
}
