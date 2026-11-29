package com.foodrescue.app.e2e

import com.foodrescue.app.feature.account.data.remote.RemoteAdminPaymentRepository
import com.foodrescue.app.feature.account.data.remote.RemoteFinanceStatisticsRepository
import com.foodrescue.app.feature.account.data.remote.RemoteStoreSupervisionRepository
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.auth.domain.WrongCurrentPassword
import com.foodrescue.app.feature.finance.domain.EntitlementStatus
import com.foodrescue.app.feature.finance.domain.PaymentBucket
import com.foodrescue.app.feature.staff.data.remote.RemoteStaffPackingRepository
import com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext
import com.foodrescue.app.feature.staff.data.remote.StoreOpsApi
import com.foodrescue.app.feature.store.data.remote.OwnerContext
import com.foodrescue.app.feature.store.data.remote.RemoteStoreEntitlementRepository
import com.foodrescue.app.feature.store.domain.AuditFilter
import com.foodrescue.app.feature.store.domain.AuditObject
import com.foodrescue.app.feature.store.domain.AuditPeriod
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/**
 * Opt-in (setup_staff.py): UC-78 block one box, UC-75 price audit, UC-76 audit log, UC-79 statistics, UC-48 entitlements,
 * BR-30 unmatched payment → assign, reconciliation run, and change password (current wrong → refused; right → signed in again).
 */
class RemoteMissingUseCasesE2ETest {
    @Test fun `missing use cases run against the live backend`() = runBlocking {
        assumeTrue("requires setup_staff.py", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val store = E2e.s("store"); val batchId = E2e.s("batch")
        val owner = E2e.login(E2e.s("owner")); val admin = E2e.login(E2e.s("admin"))
        val customer = E2e.login(E2e.s("customer")); val staff = E2e.login(E2e.s("staff"))
        val supervision = RemoteStoreSupervisionRepository(admin.http.create(), admin.http.create())

        // UC-78: staff packs a spare box, the admin stops selling exactly that box.
        val ops = staff.http.create<StoreOpsApi>()
        val packing = RemoteStaffPackingRepository(ops, RemoteStoreContext(ops) { staff.session })
        val workspace = packing.load(); val item = workspace.menu.first(); val batch = workspace.batches.single { it.id == batchId }
        val spare = packing.complete(PackingDraft(UUID.randomUUID().toString(), batchId, listOf(PackingSelection(item.id, "3", item.price,
            com.foodrescue.app.feature.menu.domain.MenuUnit.PORTION, item.updatedAtMillis)), batch.pickupEnd + 86_400_000, BoxStorage.CHILLED, true, true, true))
        val key = UUID.randomUUID().toString()
        val blocked = supervision.blockBox(store, spare.id, "Hộp có dấu hiệu hở bao bì khi kiểm tra", key)
        assertEquals(BoxCondition.REJECTED, blocked.boxes.single { it.id == spare.id }.conditionAt(blocked.loadedAt))
        supervision.blockBox(store, spare.id, "Hộp có dấu hiệu hở bao bì khi kiểm tra", key) // same key replays, no error

        // A completed sale for the reports below.
        val orderId = E2e.completedOrder(staff, owner, customer, store, batchId)
        val orderCode = E2e.raw("GET", "api/v1/orders/$orderId", customer.token).second!!.jsonObject["orderCode"]!!.jsonPrimitive.content

        // UC-75: the packed item has a price history entry list and packed-price snapshots.
        val detail = supervision.detail(store)
        val audit = detail.priceAudits.getValue(item.id)
        assertTrue(audit.packed.isNotEmpty()); assertTrue(audit.packed.all { it.unitPrice == item.price })

        // UC-76: audit log filtered by object on the server.
        val all = supervision.history(store, AuditFilter(AuditObject.ALL, AuditPeriod.DAYS_7), System.currentTimeMillis())
        assertTrue(all.isNotEmpty())
        val boxes = supervision.history(store, AuditFilter(AuditObject.BOX, AuditPeriod.ALL), System.currentTimeMillis())
        assertTrue(boxes.isNotEmpty()); assertTrue(boxes.all { it.entityType == "PHYSICAL_BOX" })

        // UC-79: statistics count the completed order for this store.
        val stats = RemoteFinanceStatisticsRepository(admin.http.create())
        val scoped = stats.statistics(store, System.currentTimeMillis() - 86_400_000)
        assertTrue((scoped.ordersByStatus["COMPLETED"] ?: 0) >= 1); assertTrue(scoped.totals.collected >= 30_000)
        assertTrue(stats.stores().any { it.storeId == store })

        // UC-48: the owner sees the store payable of the order once the ledger posted it.
        val entitlements = RemoteStoreEntitlementRepository(owner.http.create(), OwnerContext(owner.http.create()) { owner.session })
        var mine = entitlements.load(EntitlementStatus.ALL, null)
        repeat(60) { if (mine.items.none { it.orderCode == orderCode }) { Thread.sleep(1_000); mine = entitlements.load(EntitlementStatus.ALL, null) } }
        val entry = mine.items.single { it.orderCode == orderCode && it.type == "STORE_PAYABLE" }
        assertTrue(entry.net in 1 until 30_000); assertTrue(mine.summary.totalEligible + mine.summary.totalHeld >= entry.net)

        // BR-30: money arriving for an unknown order code waits for review; the admin assigns it to the order → refund obligation.
        val unknownCode = 900_000_000L + (System.nanoTime() % 90_000_000L)
        assertEquals(200, E2e.raw("POST", "api/v1/payments/webhooks/payos", null, Json.parseToJsonElement(E2e.signedWebhook(unknownCode, 15_000))).first)
        val payments = RemoteAdminPaymentRepository(admin.http.create())
        val stray = payments.list(PaymentBucket.NEEDS_ACTION).single { it.providerOrderCode == null && it.amount == 15_000L && it.assignable }
        val assigned = payments.assign(stray.id, orderCode, "Khách gửi ảnh chuyển khoản trùng mã đơn $orderCode")
        assertEquals(orderCode, assigned.orderCode); assertFalse(assigned.assignable)
        assertTrue(runCatching { payments.assign(stray.id, orderCode, "Gán lần hai phải bị từ chối") }.isFailure)
        assertTrue(payments.list(PaymentBucket.APPLIED).any { it.orderCode == orderCode })
        payments.reconcile()

        // Change password: wrong current password is refused; the right one signs this device in again with the new password.
        val auth = RemoteAuthRepository(customer.http.create(), customer.http.create(), customer.tokens)
        val email = E2e.s("customer"); val newPassword = "Mat-khau-moi-2026!"
        assertTrue(runCatching { auth.changePassword(email, "sai-mat-khau-hien-tai", newPassword) }.exceptionOrNull() is WrongCurrentPassword)
        val session = auth.changePassword(email, E2e.s("password"), newPassword)
        assertEquals(email, session.profile.email)
        assertEquals("new tokens work", 200, E2e.raw("GET", "api/v1/accounts/me", customer.token).first)
        assertEquals("old password no longer works", 401, E2e.raw("POST", "api/v1/auth/login", null, buildJsonObject {
            put("email", email); put("password", E2e.s("password")) }).first)
    }
}
