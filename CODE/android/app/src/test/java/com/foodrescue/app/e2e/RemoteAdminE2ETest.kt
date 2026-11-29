package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.*
import com.foodrescue.app.feature.account.domain.*
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.finance.domain.FinancialTerms
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.refund.domain.*
import com.foodrescue.app.feature.staff.data.remote.StoreOpsApi
import com.foodrescue.app.feature.store.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Tầng 3 (JVM): admin journey with the real admin repositories against a running backend. */
class RemoteAdminE2ETest {
    @Test fun `admin approves a store, supervises it, manages accounts, policy and refunds`() = runBlocking {
        assumeTrue("set FOODRESCUE_E2E_BASE_URL and FOODRESCUE_E2E_SETUP", E2e.baseUrl != null && E2e.setup?.containsKey("storeName") == true)
        val admin = E2e.login(E2e.s("admin")); val customer = E2e.login(E2e.s("customer"))
        assertTrue(admin.session.isAdmin)
        val api = admin.http.create<AdminApi>()
        val store = E2e.s("store")

        val applications = RemoteStoreApplicationRepository(api)
        val pending = applications.applications().single { it.store.profile.name == E2e.s("storeName") }
        assertEquals(StoreReviewStatus.PENDING, pending.store.status); assertEquals(stableIntId(store), pending.storeId)
        assertTrue(runCatching { applications.review(pending.accountKey, pending.store.revision + 5, StoreReviewAction.APPROVED, "") }.exceptionOrNull() is StaleStoreApplication)
        assertEquals(StoreReviewStatus.APPROVED, applications.review(pending.accountKey, pending.store.revision, StoreReviewAction.APPROVED, "Hồ sơ đầy đủ").store.status)

        val supervision = RemoteStoreSupervisionRepository(api, admin.http.create<StoreOpsApi>())
        val entry = supervision.stores().single { it.accountKey == store }
        assertNull(entry.store.governance.suspension)
        val suspended = supervision.decide(store, StoreRestrictionDraft(UUID.randomUUID().toString(), 0, StoreRestrictionAction.SUSPEND_STORE,
            note = "Kiểm tra an toàn thực phẩm định kỳ"))
        assertNotNull(suspended.store.governance.suspension)
        assertNotNull(supervision.detail(store).entry.store.governance.suspension)
        assertNull(supervision.decide(store, StoreRestrictionDraft(UUID.randomUUID().toString(), 0, StoreRestrictionAction.RESTORE_STORE,
            note = "Đã khắc phục sau kiểm tra")).store.governance.suspension)

        val accounts = RemoteAccountManagementRepository(api)
        val target = accounts.accounts().single { it.email == E2e.s("customer") }
        assertFalse(target.protected); assertEquals(AccountStatus.ACTIVE, target.record.status)
        assertTrue(runCatching { accounts.decide(accounts.accounts().single { it.email == E2e.s("admin") }.key,
            AccountDecision("x", 0, AccountStatus.SUSPENDED, "Thử khóa tài khoản quản trị")) }.exceptionOrNull() is ProtectedAccount)
        val locked = accounts.decide(target.key, AccountDecision(UUID.randomUUID().toString(), target.record.revision, AccountStatus.SUSPENDED, "Nghi ngờ gian lận thanh toán"))
        assertEquals(AccountStatus.SUSPENDED, locked.record.status)
        assertEquals(AccountStatus.ACTIVE, accounts.decide(locked.key, AccountDecision(UUID.randomUUID().toString(), locked.record.revision,
            AccountStatus.ACTIVE, "Đã xác minh, mở khóa tài khoản")).record.status)

        val policies = RemoteFinancialPolicyRepository(api)
        val book = policies.load()
        assertTrue(book.revision >= 1)
        val current = book.versions.last().terms
        val next = policies.publish(book.revision, FinancialTerms(commissionBps = if (current.commissionBps == 1200) 1100 else 1200,
            noShowRefundBps = current.noShowRefundBps), System.currentTimeMillis() + 86_400_000, "Điều chỉnh hoa hồng theo quý")
        assertEquals(book.revision + 1, next.revision)

        // A paid order cancelled by the customer before pickup creates a refund obligation the admin approves.
        val customerAgain = E2e.login(E2e.s("customer"))
        val owner = E2e.login(E2e.s("owner"))
        val zone = ZoneId.of("Asia/Ho_Chi_Minh"); val day = LocalDate.now(zone).plusDays(1)
        fun at(h: Int) = day.atTime(h, 0).atZone(zone).toInstant().toString()
        val (_, template) = E2e.raw("POST", "api/v1/stores/$store/box-templates", owner.token, buildJsonObject {
            put("name", "Hộp admin"); put("categoryCode", "BAKERY"); put("description", "Bánh"); put("safetyWarnings", "Gluten")
            put("defaultSellingPrice", 30000); put("defaultMinimumValue", 60000) })
        val (_, batch) = E2e.raw("POST", "api/v1/stores/$store/sale-batches", owner.token, buildJsonObject {
            put("templateId", template!!.jsonObject["id"]!!.jsonPrimitive.content); put("orderDeadline", at(9)); put("pickupStartsAt", at(10)); put("pickupEndsAt", at(12)) })
        val batchId = batch!!.jsonObject["id"]!!.jsonPrimitive.content
        E2e.sql("""insert into physical_box(id,created_at,version,updated_at,store_id,current_batch_id,box_code,packed_by_id,packed_at,total_listed_value,safe_until,storage_instructions,safety_warnings,status)
            select gen_random_uuid(),now(),0,now(),'$store','$batchId','BX-'||substr(md5(random()::text),1,8),id,now(),70000,now()+interval '3 days','Ngăn mát','Gluten','AVAILABLE'
            from account where login_identifier='${E2e.s("owner")}'""")
        assertEquals(200, E2e.raw("POST", "api/v1/stores/$store/sale-batches/$batchId/status", owner.token, buildJsonObject { put("action", "PUBLISH") }).first)
        val catalog = RemoteCatalogRepository(customerAgain.http.create()); catalog.refresh(force = true)
        val orderId = E2e.placeAndPay(customerAgain, batchId, catalog.at(0).version)
        val (cancelled, cancelBody) = E2e.raw("POST", "api/v1/orders/$orderId/cancel", customerAgain.token, buildJsonObject { put("reason", "Đổi kế hoạch") },
            mapOf(IDEMPOTENCY_HEADER to UUID.randomUUID().toString()))
        assertEquals("$cancelBody", 200, cancelled)
        val uploader = E2e.PdfUploader(admin.http.create())
        val refunds = RemoteAdminRefundRepository(api, uploader)
        val case = refunds.load().single { it.orderId == orderId }
        assertNull(case.transaction); assertEquals(30_000L, case.amount)
        assertTrue("remote pending refund can be approved", case.canProcess)
        val approved = refunds.decide(case, true, "Duyệt hoàn tiền hủy đơn")
        assertEquals(AdminRefundStatus.PROCESSING, approved.transaction!!.status); assertTrue(approved.canRecordTransfer)
        val customerOrders = RemoteCustomerOrderGateway(customerAgain.http.create(), catalog)
        assertEquals(RefundStatus.PROCESSING, customerOrders.refresh(orderId).refund?.status)

        // The first transfer bounces; the obligation stays approved and is then confirmed with a bank id + evidence.
        val bounced = refunds.failTransfer(approved, "Ngân hàng trả về: sai số tài khoản")
        assertEquals(AdminRefundStatus.FAILED, bounced.status); assertTrue(bounced.canRecordTransfer)
        val bankId = "E2E-" + System.currentTimeMillis()
        val transferredAt = System.currentTimeMillis() - 60_000
        val done = refunds.confirmTransfer(bounced, RefundTransfer(bankId, transferredAt, "content://e2e/evidence.pdf", "Đã chuyển lại"))
        assertEquals(AdminRefundStatus.COMPLETED, done.status); assertEquals(30_000L, done.server!!.refunded); assertEquals(1, uploader.count)
        assertEquals(listOf(AdminRefundStatus.PROCESSING, AdminRefundStatus.FAILED, AdminRefundStatus.COMPLETED), done.transaction!!.history.map { it.status })
        assertTrue("a fulfilled refund cannot be confirmed twice", runCatching {
            refunds.confirmTransfer(done, RefundTransfer(bankId, transferredAt, "content://e2e/evidence.pdf")) }.exceptionOrNull() is StaleRefund)
        // Customer side: the cancelled order now shows "Đã hoàn tiền".
        val refunded = customerOrders.refresh(orderId)
        assertEquals(RefundStatus.COMPLETED, refunded.refund?.status); assertEquals(30_000L, refunded.refund?.amount)

        val complaints = RemoteComplaintReviewRepository(api, RemoteCustomerOrderGateway(admin.http.create(), catalog))
        complaints.load()
        assertNotNull(RemoteAdminSettlementRepository(api, uploader).load())
    }
}
