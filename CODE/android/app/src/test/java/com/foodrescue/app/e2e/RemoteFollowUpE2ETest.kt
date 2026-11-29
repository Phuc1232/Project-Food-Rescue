package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.stableIntId
import com.foodrescue.app.feature.account.data.remote.RemoteAdminCancellationRepository
import com.foodrescue.app.feature.account.data.remote.RemoteStoreChangeReviewRepository
import com.foodrescue.app.feature.account.data.remote.RemoteStoreSupervisionRepository
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.staff.data.remote.RemoteStaffInvitationRepository
import com.foodrescue.app.feature.staff.data.remote.RemoteStaffPackingRepository
import com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext
import com.foodrescue.app.feature.staff.data.remote.StoreOpsApi
import com.foodrescue.app.feature.store.domain.StoreChangeStatus
import com.foodrescue.app.feature.surprisebox.domain.BoxStorage
import com.foodrescue.app.feature.surprisebox.domain.PackingDraft
import com.foodrescue.app.feature.surprisebox.domain.PackingSelection
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/**
 * Opt-in (setup_staff.py): staff invitation accept/decline, admin store-change review, admin batch/box supervision,
 * box/store details and the reviewed cancellation flow (request → request-info → supplement → approve with refund).
 */
class RemoteFollowUpE2ETest {
    @Test fun `follow-up flows run against the live backend`() = runBlocking {
        assumeTrue("requires setup_staff.py", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val store = E2e.s("store"); val batchId = E2e.s("batch")
        val owner = E2e.login(E2e.s("owner")); val admin = E2e.login(E2e.s("admin"))
        val customer = E2e.login(E2e.s("customer")); val staff = E2e.login(E2e.s("staff"))

        // Invitation: the customer is invited, sees it, accepts and /accounts/me then lists the store; the admin declines one.
        listOf(E2e.s("customer"), E2e.s("admin")).forEach { email ->
            val (code, body) = E2e.raw("POST", "api/v1/stores/$store/staff", owner.token, buildJsonObject {
                put("email", email); putJsonArray("permissions") { add("ORDER_VIEW") } })
            assertEquals(body.toString(), 201, code)
        }
        val invitations = RemoteStaffInvitationRepository(customer.http.create())
        val invitation = invitations.pending().single()
        assertTrue(invitation.storeName.isNotBlank())
        assertTrue(RemoteAuthRepository(customer.http.create(), customer.http.create(), customer.tokens).currentSession()!!.staffStores.none { it.storeId == store })
        invitations.respond(invitation.id, accept = true)
        assertTrue(invitations.pending().isEmpty())
        assertTrue(RemoteAuthRepository(customer.http.create(), customer.http.create(), customer.tokens).currentSession()!!.staffStores.any { it.storeId == store })
        val adminInvites = RemoteStaffInvitationRepository(admin.http.create())
        adminInvites.respond(adminInvites.pending().single().id, accept = false)
        assertTrue(adminInvites.pending().isEmpty())
        val again = runCatching { adminInvites.respond(invitation.id, accept = true) }.exceptionOrNull()
        assertNotNull("someone else's invitation cannot be answered", again)

        // Store change review: reject with a reason, then approve a second request and see the new name applied.
        val changes = RemoteStoreChangeReviewRepository(admin.http.create())
        fun requestName(name: String) = assertEquals(201, E2e.raw("POST", "api/v1/stores/$store/change-requests", owner.token,
            buildJsonObject { put("name", name) }).first)
        requestName("Tiệm đổi tên bị từ chối")
        val pending = changes.list().first { it.storeId == store && it.change.status == StoreChangeStatus.PENDING }
        assertEquals("Tiệm đổi tên bị từ chối", pending.change.proposed.name)
        assertEquals(StoreChangeStatus.REJECTED, changes.decide(pending.change.id, approve = false, reason = "Tên chưa khớp giấy phép kinh doanh").change.status)
        requestName("Tiệm E2E đã đổi tên")
        val second = changes.list().first { it.storeId == store && it.change.status == StoreChangeStatus.PENDING }
        assertEquals(StoreChangeStatus.APPROVED, changes.decide(second.change.id, approve = true, reason = "").change.status)
        assertEquals("Tiệm E2E đã đổi tên", E2e.raw("GET", "api/v1/stores/$store/profile", owner.token).second!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertTrue("a resolved request is stale", runCatching { changes.decide(second.change.id, approve = false, reason = "x") }.isFailure)

        // Pack + publish, then the customer sees box details and store hours before paying.
        val ops = staff.http.create<StoreOpsApi>()
        val packing = RemoteStaffPackingRepository(ops, RemoteStoreContext(ops) { staff.session })
        val workspace = packing.load(); val item = workspace.menu.first(); val batch = workspace.batches.single { it.id == batchId }
        packing.complete(PackingDraft(UUID.randomUUID().toString(), batchId, listOf(PackingSelection(item.id, "3", item.price,
            com.foodrescue.app.feature.menu.domain.MenuUnit.PORTION, item.updatedAtMillis)), batch.pickupEnd + 86_400_000, BoxStorage.CHILLED, true, true, true))
        assertEquals(200, E2e.raw("POST", "api/v1/stores/$store/sale-batches/$batchId/status", owner.token, buildJsonObject { put("action", "PUBLISH") }).first)
        val catalog = RemoteCatalogRepository(customer.http.create())
        catalog.refresh(force = true)
        val detail = checkNotNull(catalog.detail(stableIntId(batchId)))
        assertTrue(detail.description.isNotBlank()); assertTrue(detail.allergens.contains("gluten", ignoreCase = true))
        val publicStore = checkNotNull(catalog.store(detail.storeId))
        assertEquals("00:00", publicStore.opensAt); assertEquals("23:59", publicStore.closesAt)

        // Admin supervision sees the batch and its packed box.
        val supervision = RemoteStoreSupervisionRepository(admin.http.create(), admin.http.create()).detail(store)
        assertTrue(supervision.catalog.batches.any { it.id == batchId })
        assertEquals(1, supervision.boxes.count { it.batchId == batchId })

        // Reviewed cancellation after pickup started.
        val policy = E2e.raw("GET", "api/v1/financial-policies/current", customer.token).second!!.jsonObject["version"]!!.jsonPrimitive.long
        val orderId = E2e.placeAndPay(customer, batchId, policy)
        val gateway = RemoteCustomerOrderGateway(customer.http.create(), catalog)
        assertTrue("paged order history includes the order", gateway.orders().any { it.id == orderId })
        assertTrue(gateway.cancellationOutlook(orderId).cancellableNow)
        E2e.shiftPickup(orderId, -5, 60)
        val outlook = gateway.cancellationOutlook(orderId)
        assertFalse(outlook.cancellableNow); assertTrue(outlook.requiresReview); assertTrue(outlook.canRequest)
        val key = UUID.randomUUID().toString()
        val requested = gateway.requestCancellation(orderId, "Không thể đến nhận đúng giờ: xe hỏng giữa đường", key)
        assertEquals(CancellationRequestStatus.SUBMITTED, requested.open!!.status)
        assertEquals("same key replays", requested.open!!.id, gateway.requestCancellation(orderId, "Không thể đến nhận đúng giờ: xe hỏng giữa đường", key).open!!.id)

        val reviews = RemoteAdminCancellationRepository(admin.http.create())
        val requestId = requested.open!!.id
        assertTrue(reviews.list().any { it.id == requestId && it.status.open })
        val info = reviews.decide(requestId, CancellationDecision.REQUEST_INFO, "Vui lòng mô tả thời điểm xe hỏng", null, false, UUID.randomUUID().toString())
        assertEquals(CancellationRequestStatus.NEEDS_INFO, info.request.status)
        assertEquals(CancellationRequestStatus.NEEDS_INFO, gateway.cancellationOutlook(orderId).open!!.status)
        assertEquals(CancellationRequestStatus.SUBMITTED, gateway.supplementCancellation(orderId, requestId, "Xe hỏng lúc 9 giờ tại cầu Sài Gòn").open!!.status)

        val case = reviews.detail(requestId)
        assertEquals(30_000L, case.verifiedPaid)
        val decisionKey = UUID.randomUUID().toString()
        val approved = reviews.decide(requestId, CancellationDecision.APPROVE, "Chấp thuận do sự cố khách đã chứng minh",
            approvedCancellationRefund(case, "30000", false), false, decisionKey)
        assertEquals(CancellationRequestStatus.APPROVED, approved.request.status); assertEquals(30_000L, approved.request.approvedRefundAmount)
        val after = gateway.cancellationOutlook(orderId)
        assertEquals("CANCELLED", after.orderStatus); assertEquals(CancellationRequestStatus.APPROVED, after.latest!!.status)
        assertEquals("CANCELLED", gateway.refresh(orderId).serverStatus)
    }
}
