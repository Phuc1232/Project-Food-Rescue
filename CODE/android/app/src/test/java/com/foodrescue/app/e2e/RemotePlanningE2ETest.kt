package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.*
import com.foodrescue.app.feature.account.domain.*
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.staff.data.remote.*
import com.foodrescue.app.feature.store.data.remote.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** Phase 1/2 regression using only disposable setup_staff fixtures. */
class RemotePlanningE2ETest {
    @Test fun `owner operates boxes and admin locks outstanding customer with plan and no-show refunds remain visible`() = runBlocking {
        assumeTrue("requires setup_staff.py", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val owner = E2e.login(E2e.s("owner")); val admin = E2e.login(E2e.s("admin"))
        var customer = E2e.login(E2e.s("customer"))
        val store = E2e.s("store"); val batch = E2e.s("batch")
        val policies = RemoteFinancialPolicyRepository(admin.http.create())
        val book = policies.load(); val terms = book.versions.last().terms
        policies.publish(book.revision, terms.copy(noShowRefundBps = 5000), System.currentTimeMillis() + 1500, "Nghiệm thu chính sách hoàn No-show")
        Thread.sleep(2000)

        val ops = owner.http.create<StoreOpsApi>()
        val ownerContext = RemoteStoreContext(ops, ownerOperations = true) { owner.session }
        val packing = RemoteStaffPackingRepository(ops, ownerContext)
        val workspace = packing.load()
        assertTrue(workspace.access!!.allowed)
        val item = workspace.menu.first()
        val batchView = workspace.batches.single { it.id == batch }
        val packed = packing.complete(PackingDraft(UUID.randomUUID().toString(), batch,
            listOf(PackingSelection(item.id, "3", item.price, item.unit, item.updatedAtMillis)), batchView.pickupEnd + 86400000,
            BoxStorage.CHILLED, true, true, true))
        assertEquals(3, packing.prefill(packed.id)[item.id])
        val context = OwnerContext(owner.http.create()) { owner.session }
        RemoteOwnerBoxRepository(owner.http.create(), ops, context).operate(batch, BatchAction.PUBLISH)
        val catalog = RemoteCatalogRepository(customer.http.create()); catalog.refresh(force = true)
        val orderId = E2e.placeAndPay(customer, batch, catalog.at(0).version)
        val accounts = RemoteAccountManagementRepository(admin.http.create())
        val target = accounts.accounts().single { it.email == E2e.s("customer") }
        assertTrue(target.pendingOrders > 0)
        val rejected = runCatching { accounts.decide(target.key, AccountDecision(UUID.randomUUID().toString(), target.record.revision,
            AccountStatus.SUSPENDED, "Khóa để kiểm tra tài khoản")) }.exceptionOrNull()
        assertEquals("OUTSTANDING_WORK", (rejected as? ApiException)?.error?.code)
        val locked = accounts.decide(target.key, AccountDecision(UUID.randomUUID().toString(), target.record.revision,
            AccountStatus.SUSPENDED, "Khóa để kiểm tra tài khoản", "Nhân viên vẫn phục vụ đơn, quản trị viên theo dõi hoàn tiền nếu khách không đến."))
        assertEquals(AccountStatus.SUSPENDED, locked.record.status)
        assertEquals(401, E2e.raw("GET", "api/v1/accounts/me", customer.token).first)
        accounts.decide(locked.key, AccountDecision(UUID.randomUUID().toString(), locked.record.revision, AccountStatus.ACTIVE, "Đã kiểm tra và mở lại tài khoản"))
        customer = E2e.login(E2e.s("customer"))
        assertEquals("CONFIRMED", E2e.raw("GET", "api/v1/orders/$orderId", customer.token).second!!.jsonObject["status"]!!.jsonPrimitive.content)

        val finance = RemoteOwnerFinanceDetailsRepository(owner.http.create(), context)
        assertTrue(finance.index().orders.any { it.id == orderId })
        val payments = RemoteAdminPaymentRepository(admin.http.create())
        val payment = payments.list(com.foodrescue.app.feature.finance.domain.PaymentBucket.APPLIED).first { it.orderId == orderId }
        val inspected = payments.inspect(payment.id)
        assertNotNull(inspected.money); assertEquals(orderId, inspected.ledger!!.orderId)
        payments.reconcileLedger()
        assertEquals(orderId, finance.ledger(orderId).orderId)
        assertTrue(finance.history().isNotEmpty())

        E2e.shiftPickup(orderId, -90, -60)
        val noShows = RemoteStaffNoShowRepository(ops, ownerContext)
        val overdue = noShows.load(); val late = overdue.orders.single { it.id == orderId }
        val boxIds = overdue.boxes.filter { it.canHandOverFor(late, System.currentTimeMillis()) }.map { it.id }
        noShows.confirm(NoShowDraft(UUID.randomUUID().toString(), orderId, boxIds, "Khách không đến nhận sau giờ kết thúc", true, true))
        val gateway = RemoteCustomerOrderGateway(customer.http.create(), catalog)
        val noShow = gateway.refresh(orderId)
        assertEquals("NO_SHOW", noShow.serverStatus)
        assertEquals(15000L, noShow.refund!!.amount)
        assertTrue(noShow.refundHistory.isNotEmpty())
        assertNull(noShow.cancelledAtMillis)
    }
}
