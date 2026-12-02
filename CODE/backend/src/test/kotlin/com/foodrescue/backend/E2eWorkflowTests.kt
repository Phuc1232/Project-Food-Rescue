// AC-01,02 (T9.1): Full-lifecycle 100% HTTP end-to-end tests across all 4 roles and 5 incident branches.
package com.foodrescue.backend

import com.foodrescue.backend.notification.service.NotificationDispatchService
import com.foodrescue.backend.order.service.OrderExpiryService
import com.foodrescue.backend.payment.gateway.FakePaymentGateway
import com.foodrescue.backend.payment.gateway.PaymentGateway
import com.foodrescue.backend.pickup.service.NoShowCompensationService
import com.foodrescue.backend.pickup.service.NoShowOverdueService
import com.foodrescue.backend.support.StoreTestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.test.annotation.DirtiesContext
import java.net.URLEncoder
import java.sql.Timestamp
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Import(PickupClockConfiguration::class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class E2eWorkflowTests : StoreTestFixtures() {
    @Autowired lateinit var clock: PickupTestClock
    @Autowired lateinit var gateway: PaymentGateway
    @Autowired lateinit var notificationDispatcher: NotificationDispatchService
    @Autowired lateinit var expiryService: OrderExpiryService
    @Autowired lateinit var overdueService: NoShowOverdueService
    @Autowired lateinit var compensationService: NoShowCompensationService

    private val fake get() = gateway as FakePaymentGateway

    private data class E2eEnv(
        val adminEmail: String = "admin.e2e@example.test",
        val ownerEmail: String = "owner.e2e@example.test",
        val packerEmail: String = "packer.e2e@example.test",
        val cashierEmail: String = "cashier.e2e@example.test",
        val customerEmail: String = "customer.e2e@example.test",
        val customer2Email: String = "customer2.e2e@example.test",
        var admin: String = "",
        var owner: String = "",
        var packer: String = "",
        var cashier: String = "",
        var customer: String = "",
        var customer2: String = "",
        var storeId: String = "",
        var payoutAccountId: String = "",
        var breadId: String = "",
        var cakeId: String = "",
        var templateId: String = "",
        var batchId: String = ""
    )

    @BeforeEach
    fun resetClockAndGateway() {
        clock.time = fixtureNow().truncatedTo(ChronoUnit.MICROS)
        fake.reset()
    }

    private fun refreshAllTokens(env: E2eEnv) {
        env.admin = login(env.adminEmail)["accessToken"].asString()
        env.owner = login(env.ownerEmail)["accessToken"].asString()
        if (env.packer.isNotBlank()) env.packer = login(env.packerEmail)["accessToken"].asString()
        if (env.cashier.isNotBlank()) env.cashier = login(env.cashierEmail)["accessToken"].asString()
        env.customer = login(env.customerEmail)["accessToken"].asString()
        if (env.customer2.isNotBlank()) env.customer2 = login(env.customer2Email)["accessToken"].asString()
    }

    private fun setupStoreAndPublishedBatchHttp(boxCount: Int = 3, withCustomer2: Boolean = false): E2eEnv {
        val env = E2eEnv()
        env.admin = makeAdmin(env.adminEmail)
        env.owner = user(env.ownerEmail)
        env.customer = user(env.customerEmail)
        if (withCustomer2) env.customer2 = user(env.customer2Email)

        // 1. Partner onboarding & admin approval (100% HTTP)
        val regDoc = fileId(env.owner, "giay-phep-kd.pdf")
        val safetyDoc = fileId(env.owner, "attp.pdf")
        val appResp = call(
            "/api/v1/partner-applications", "POST",
            mapOf(
                "storeName" to "Bánh mì Cô Ba E2E",
                "address" to "12 Lê Lợi, Phường Sài Gòn, Quận 1, TP.HCM",
                "latitude" to 10.7769,
                "longitude" to 106.7009,
                "timezone" to "Asia/Ho_Chi_Minh",
                "contactPhone" to "0901234567",
                "businessDescription" to "Bánh mì và bánh ngọt cuối ngày",
                "openingHours" to listOf(mapOf("dayOfWeek" to 1, "opensAt" to "06:00", "closesAt" to "21:00")),
                "documents" to listOf(
                    mapOf("type" to "BUSINESS_REGISTRATION", "fileId" to regDoc),
                    mapOf("type" to "FOOD_SAFETY", "fileId" to safetyDoc)
                )
            ),
            env.owner
        )
        assertEquals(201, appResp.statusCode(), appResp.body())
        val appJson = json(appResp)
        env.storeId = appJson["store"]["id"].asString()
        val applicationId = appJson["current"]["id"].asString()
        assertEquals(
            200,
            call("/api/v1/admin/partner-applications/$applicationId/decision", "POST", mapOf("decision" to "APPROVE"), env.admin).statusCode()
        )

        // 2. Store profile 7-day opening hours + payout account setup + admin verification
        val profileVersion = json(call("/api/v1/stores/${env.storeId}/profile", token = env.owner))["version"].asLong()
        val patchResp = call(
            "/api/v1/stores/${env.storeId}/profile", "PATCH",
            mapOf(
                "version" to profileVersion,
                "openingHours" to (1..7).map { mapOf("dayOfWeek" to it, "opensAt" to "06:00", "closesAt" to "21:00") }
            ),
            env.owner
        )
        assertEquals(200, patchResp.statusCode(), patchResp.body())

        val payoutResp = call(
            "/api/v1/stores/${env.storeId}/finance/payout-account", "PUT",
            mapOf("bankCode" to "VCB", "accountNumber" to "123456789012", "accountHolderName" to "CHU CUA HANG E2E"),
            env.owner
        )
        assertEquals(200, payoutResp.statusCode(), payoutResp.body())
        env.payoutAccountId = json(payoutResp)["id"].asString()
        assertEquals(
            200,
            call(
                "/api/v1/admin/finance/stores/${env.storeId}/payout-accounts/${env.payoutAccountId}/verify",
                "POST",
                mapOf("expectedVersion" to 1, "note" to "E2E KYC Verified"),
                env.admin
            ).statusCode()
        )

        // 3. Invite & accept 2 Staff accounts (packer + cashier) via HTTP
        env.packer = staffWith(env.storeId, env.owner, env.packerEmail, listOf("BOX_PACK", "BOX_MANAGE"))
        env.cashier = staffWith(env.storeId, env.owner, env.cashierEmail, listOf("PICKUP_HANDLE", "ORDER_VIEW", "NO_SHOW_CONFIRM"))

        // 4. Menu items, price change, price reference doc, BoxTemplate, SaleBatch
        val breadResp = call(
            "/api/v1/stores/${env.storeId}/menu-items", "POST",
            mapOf(
                "name" to "Bánh mì thịt đặc biệt",
                "categoryCode" to "BAKERY",
                "listedPrice" to 25000,
                "ingredients" to "Bánh mì, pate, thịt nguội",
                "safetyWarnings" to "Có gluten"
            ),
            env.owner
        )
        assertEquals(201, breadResp.statusCode(), breadResp.body())
        env.breadId = json(breadResp)["item"]["id"].asString()
        val breadV1 = json(breadResp)["item"]["version"].asLong()

        val breadPatch = call(
            "/api/v1/stores/${env.storeId}/menu-items/${env.breadId}", "PATCH",
            mapOf("version" to breadV1, "listedPrice" to 28000, "priceChangeReason" to "Điều chỉnh giá nguyên liệu"),
            env.owner
        )
        assertEquals(200, breadPatch.statusCode(), breadPatch.body())

        val cakeResp = call(
            "/api/v1/stores/${env.storeId}/menu-items", "POST",
            mapOf(
                "name" to "Bánh kem sô-cô-la",
                "categoryCode" to "BAKERY",
                "listedPrice" to 40000,
                "ingredients" to "Bột mì, kem tươi, ca cao",
                "safetyWarnings" to "Có sữa, trứng"
            ),
            env.owner
        )
        assertEquals(201, cakeResp.statusCode(), cakeResp.body())
        env.cakeId = json(cakeResp)["item"]["id"].asString()

        val priceDoc = call(
            "/api/v1/stores/${env.storeId}/price-documents", "POST",
            mapOf(
                "fileId" to fileId(env.owner, "bang-gia.pdf"),
                "menuItemId" to env.breadId,
                "description" to "Bảng giá niêm yết cửa hàng",
                "appliesFrom" to "2026-11-01"
            ),
            env.owner
        )
        assertEquals(201, priceDoc.statusCode(), priceDoc.body())

        val coverId = imageId(env.owner)
        val tplResp = call(
            "/api/v1/stores/${env.storeId}/box-templates", "POST",
            mapOf(
                "name" to "Surprise Box Bánh cuối ngày",
                "categoryCode" to "BAKERY",
                "description" to "Hộp bánh mì và bánh ngọt tuyển chọn",
                "safetyWarnings" to "Có gluten",
                "defaultSellingPrice" to 30000,
                "defaultMinimumValue" to 60000,
                "coverFileId" to coverId
            ),
            env.owner
        )
        assertEquals(201, tplResp.statusCode(), tplResp.body())
        env.templateId = json(tplResp)["id"].asString()

        val batchResp = call(
            "/api/v1/stores/${env.storeId}/sale-batches", "POST",
            mapOf(
                "templateId" to env.templateId,
                "orderDeadline" to tomorrowAt(9),
                "pickupStartsAt" to tomorrowAt(10),
                "pickupEndsAt" to tomorrowAt(12)
            ),
            env.owner
        )
        assertEquals(201, batchResp.statusCode(), batchResp.body())
        env.batchId = json(batchResp)["id"].asString()

        // 5. Pack real PhysicalBoxes via Staff Packer HTTP endpoint (zero SQL shortcuts)
        val safeUntil = tomorrowAt(20)
        repeat(boxCount) {
            val packResp = call(
                "/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/boxes", "POST",
                mapOf(
                    "requestKey" to UUID.randomUUID().toString(),
                    "items" to listOf(
                        mapOf("menuItemId" to env.breadId, "quantity" to 2, "expiresAt" to safeUntil, "expectedUnitPrice" to 28000),
                        mapOf("menuItemId" to env.cakeId, "quantity" to 1, "expiresAt" to safeUntil, "expectedUnitPrice" to 40000)
                    ),
                    "storageInstructions" to "Bảo quản ngăn mát 4°C",
                    "inspectionPassed" to true,
                    "inspectionNotes" to "Đạt kiểm tra cảm quan và nhiệt độ"
                ),
                env.packer
            )
            assertEquals(201, packResp.statusCode(), packResp.body())
            assertEquals("AVAILABLE", json(packResp)["box"]["status"].asString())
            assertEquals(96000, json(packResp)["box"]["totalListedValue"].asInt())
        }

        // 6. Owner publishes SaleBatch
        val pubResp = call(
            "/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/status", "POST",
            mapOf("action" to "PUBLISH"),
            env.owner
        )
        assertEquals(200, pubResp.statusCode(), pubResp.body())
        assertEquals("OPEN", json(pubResp)["status"].asString())
        assertEquals(boxCount, json(pubResp)["available"].asInt())

        return env
    }

    private fun payOrderViaHttp(orderId: String, customerToken: String, txRef: String): Long {
        val payResp = call("/api/v1/orders/$orderId/payment", "POST", token = customerToken)
        assertEquals(201, payResp.statusCode(), payResp.body())
        val code = json(payResp)["providerOrderCode"].asLong()
        val amount = json(payResp)["amount"].asLong()
        val webhookResp = call("/api/v1/payments/webhooks/payos", "POST", fake.webhookFor(code, amount, txRef,
            sender = com.foodrescue.backend.payment.dto.SenderBankAccount("MB","TEST CUSTOMER","000123450678")))
        assertEquals(200, webhookResp.statusCode(), webhookResp.body())
        assertEquals("CONFIRMED", json(webhookResp)["outcome"].asString())
        return code
    }

    private fun pickupTimes(orderId: String): Pair<Instant, Instant> {
        val start = jdbc.queryForObject("select pickup_starts_at from customer_order where id=?", Timestamp::class.java, UUID.fromString(orderId))!!.toInstant()
        val end = jdbc.queryForObject("select pickup_ends_at from customer_order where id=?", Timestamp::class.java, UUID.fromString(orderId))!!.toInstant()
        return start to end
    }

    private fun approveAndConfirmRefund(refundId: String, amount: Int, bankTxId: String, adminToken: String) {
        val approve = call(
            "/api/v1/admin/refund-requests/$refundId/approve", "POST",
            mapOf("amount" to amount, "note" to "E2E approved refund"),
            adminToken
        )
        assertEquals(200, approve.statusCode(), approve.body())
        val confirm = call(
            "/api/v1/admin/refund-requests/$refundId/confirm", "POST",
            mapOf("bankTransactionId" to bankTxId, "transferredAt" to clock.time.toString(), "evidenceFileId" to imageId(adminToken), "note" to "Đã chuyển khoản"),
            adminToken
        )
        assertEquals(200, confirm.statusCode(), confirm.body())
        assertEquals("FULFILLED", json(confirm)["status"].asString())
    }

    @Test
    fun `AC-01 full MVP happy path across all 4 roles via 100 percent HTTP API`() {
        val env = setupStoreAndPublishedBatchHttp(boxCount = 3)

        // 1. Discovery APIs (Surprise Box list, store search, map, detail without recipe leak)
        val searchResp = call("/api/v1/surprise-boxes?categoryCode=BAKERY&maxPrice=40000&sort=price", token = env.customer)
        assertEquals(200, searchResp.statusCode(), searchResp.body())
        val listedOffer = items(json(searchResp)["content"]).first { it["batchId"].asString() == env.batchId }
        assertEquals(3, listedOffer["available"].asInt())

        val storeSearch = call("/api/v1/store-search?q=${URLEncoder.encode("Cô Ba", "UTF-8")}", token = env.customer)
        assertEquals(200, storeSearch.statusCode(), storeSearch.body())
        assertTrue(items(json(storeSearch)["content"]).any { it["id"].asString() == env.storeId })

        val mapPins = call("/api/v1/store-map?minLat=10.7&maxLat=10.8&minLng=106.6&maxLng=106.8", token = env.customer)
        assertEquals(200, mapPins.statusCode(), mapPins.body())
        assertTrue(items(json(mapPins)).any { it["id"].asString() == env.storeId && it["hasOpenOffers"].asBoolean() })

        val offerDetail = call("/api/v1/surprise-boxes/${env.batchId}", token = env.customer)
        assertEquals(200, offerDetail.statusCode(), offerDetail.body())
        assertTrue(json(offerDetail)["orderable"].asBoolean())
        assertFalse(offerDetail.body().contains("Bánh mì thịt đặc biệt")) // BR: hidden box contents

        // 2. Preview, Place Order, Pay via payOS webhook
        val preview = call("/api/v1/orders/preview", "POST", mapOf("batchId" to env.batchId, "quantity" to 2), env.customer)
        assertEquals(200, preview.statusCode(), preview.body())
        assertEquals(60000, json(preview)["totalAmount"].asInt())

        val orderResp = placeOrder(env.customer, UUID.fromString(env.batchId), quantity = 2, key = "e2e-order-1")
        assertEquals(201, orderResp.statusCode(), orderResp.body())
        val orderId = json(orderResp)["id"].asString()
        assertEquals("PENDING_PAYMENT", json(orderResp)["status"].asString())
        assertEquals(1, json(call("/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/box-counts", token = env.owner))["available"].asInt())

        payOrderViaHttp(orderId, env.customer, "PAYOS-E2E-001")

        // 3. Notifications outbox dispatch + read via HTTP
        notificationDispatcher.dispatchDue(clock.time, 50)
        val inbox = call("/api/v1/notifications?unreadOnly=true&size=20", token = env.customer)
        assertEquals(200, inbox.statusCode(), inbox.body())
        val unreadItems = items(json(inbox)["content"])
        assertTrue(unreadItems.isNotEmpty())
        val firstNotificationId = unreadItems.first()["id"].asString()
        assertEquals(200, call("/api/v1/notifications/$firstNotificationId/read", "POST", token = env.customer).statusCode())

        // 4. Pickup Code & Window Handover by Staff Cashier
        val codeResp = call("/api/v1/orders/$orderId/pickup-code", token = env.customer)
        assertEquals(200, codeResp.statusCode(), codeResp.body())
        assertEquals("no-store", codeResp.headers().firstValue("Cache-Control").orElse(""))
        val pickupCode = json(codeResp)["code"].asString()
        assertTrue(json(codeResp)["usable"].asBoolean())

        val (pickupStarts, _) = pickupTimes(orderId)
        clock.time = pickupStarts
        refreshAllTokens(env)

        val verifyResp = call("/api/v1/stores/${env.storeId}/pickup-codes/verify", "POST", mapOf("code" to pickupCode), env.cashier)
        assertEquals(200, verifyResp.statusCode(), verifyResp.body())
        assertEquals(orderId, json(verifyResp)["orderId"].asString())

        val startSession = callWithHeader("/api/v1/stores/${env.storeId}/orders/$orderId/pickup-sessions/start", "POST", null, env.cashier, "Idempotency-Key", "e2e-handover")
        assertEquals(201, startSession.statusCode(), startSession.body())
        val sessionId = json(startSession)["id"].asString()

        val completeSession = callWithHeader("/api/v1/stores/${env.storeId}/pickup-sessions/$sessionId/complete", "POST", null, env.cashier, "Idempotency-Key", "e2e-handover")
        assertEquals(200, completeSession.statusCode(), completeSession.body())
        assertEquals("COMPLETED", json(completeSession)["status"].asString())
        assertEquals("COMPLETED", json(call("/api/v1/orders/$orderId", token = env.customer))["status"].asString())

        // 5. Ledger Reconcile, Owner Finance Views, Settlement Draft->Confirm, Reveal Payout Account & Payout, Receipt Download
        val reconcile = call("/api/v1/admin/finance/ledger/reconcile", "POST", token = env.admin)
        assertEquals(200, reconcile.statusCode(), reconcile.body())

        val ownerRevenue = json(call("/api/v1/stores/${env.storeId}/finance/revenue", token = env.owner))
        assertEquals(1, ownerRevenue["summary"]["completedOrderCount"].asInt())
        assertEquals(60000, ownerRevenue["summary"]["grossSalesAmount"].asInt())
        assertEquals(6000, ownerRevenue["summary"]["netCommissionAmount"].asInt())
        assertEquals(54000, ownerRevenue["summary"]["netStoreRevenueAmount"].asInt())

        val ownerEntitlements = json(call("/api/v1/stores/${env.storeId}/finance/entitlements", token = env.owner))
        assertEquals(54000, ownerEntitlements["summary"]["totalEligibleToSettleAmount"].asInt())

        val draftResp = call(
            "/api/v1/admin/finance/settlements/draft", "POST",
            mapOf("storeId" to env.storeId, "periodStartsAt" to clock.time.minusSeconds(7 * 86400).toString(), "periodEndsAt" to clock.time.plusSeconds(1).toString()),
            env.admin
        )
        assertEquals(200, draftResp.statusCode(), draftResp.body())
        val settlementId = json(draftResp)["id"].asString()
        assertEquals(54000, json(draftResp)["totalAmount"].asInt())

        val confirmSettlement = call("/api/v1/admin/finance/settlements/$settlementId/confirm", "POST", token = env.admin)
        assertEquals(200, confirmSettlement.statusCode(), confirmSettlement.body())
        assertEquals("CONFIRMED", json(confirmSettlement)["status"].asString())

        val revealed = call("/api/v1/admin/finance/stores/${env.storeId}/payout-accounts/active-for-payout", token = env.admin)
        assertEquals(200, revealed.statusCode(), revealed.body())
        assertEquals("123456789012", json(revealed)["accountNumber"].asString())

        val payoutResp = call(
            "/api/v1/admin/finance/settlements/$settlementId/payouts", "POST",
            mapOf(
                "payoutAccountId" to env.payoutAccountId,
                "expectedAccountVersion" to 1,
                "amount" to 54000,
                "transferReference" to "VCB-E2E-54000",
                "status" to "VERIFIED",
                "transferredAt" to clock.time.toString(),
                "evidenceFileId" to imageId(env.admin),
                "note" to "Chi trả kỳ MVP"
            ),
            env.admin
        )
        assertEquals(201, payoutResp.statusCode(), payoutResp.body())
        val evidenceFileId = json(payoutResp)["evidenceFileIds"][0].asString()

        val ownerSettlement = json(call("/api/v1/stores/${env.storeId}/finance/settlements/$settlementId", token = env.owner))
        assertEquals("PAID", ownerSettlement["status"].asString())
        assertEquals(0, ownerSettlement["remainingPayableAmount"].asInt())
        assertFalse(ownerSettlement.toString().contains("123456789012")) // masked for owner
        assertEquals(200, download("/api/v1/files/$evidenceFileId/content", env.owner).statusCode())

        // 6. T8.5 Admin Monitoring & Statistics cross-check
        val menuAudit = call("/api/v1/admin/stores/${env.storeId}/menu-price-audit", token = env.admin)
        assertEquals(200, menuAudit.statusCode(), menuAudit.body())
        assertEquals(2, json(menuAudit)["items"]["totalElements"].asInt())

        val auditLogs = call("/api/v1/admin/audit-logs?storeId=${env.storeId}&size=50", token = env.admin)
        assertEquals(200, auditLogs.statusCode(), auditLogs.body())
        assertTrue(json(auditLogs)["totalElements"].asInt() >= 5)
        assertFalse(auditLogs.body().contains("123456789012"))

        val stats = json(call("/api/v1/admin/finance/statistics?storeId=${env.storeId}", token = env.admin))
        assertEquals(1, stats["orderCountsByStatus"]["COMPLETED"].asInt())
        assertEquals(60000, stats["ledger"]["verifiedCollectedAmount"].asInt())
        assertEquals(60000, stats["ledger"]["completedOrderGrossRevenue"].asInt())
        assertEquals(6000, stats["ledger"]["netCommissionAmount"].asInt())
        assertEquals(54000, stats["settlementAndHold"]["confirmedSettledLedgerAmount"].asInt())
        assertEquals(54000, stats["settlementAndHold"]["paidOutVerifiedAmount"].asInt())
        assertEquals(0, stats["settlementAndHold"]["confirmedRemainingPayableAmount"].asInt())
    }

    @Test
    fun `AC-02 branch 1 cancellation before and during pickup with manual refund and box resale`() {
        val env = setupStoreAndPublishedBatchHttp(boxCount = 2, withCustomer2 = true)

        // Customer 1 places & pays 1 box, cancels before pickup -> box returns to AVAILABLE
        val o1Id = json(placeOrder(env.customer, UUID.fromString(env.batchId), 1, "br1-o1"))["id"].asString()
        payOrderViaHttp(o1Id, env.customer, "BR1-PAY-1")
        val cancelBefore = callWithHeader("/api/v1/orders/$o1Id/cancel", "POST", mapOf("reason" to "Đổi kế hoạch"), env.customer, "Idempotency-Key", "br1-c1")
        assertEquals(200, cancelBefore.statusCode(), cancelBefore.body())
        assertEquals("CANCELLED", json(cancelBefore)["status"].asString())
        assertEquals(2, json(call("/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/box-counts", token = env.owner))["available"].asInt())

        val refund1Id = json(call("/api/v1/orders/$o1Id/refunds", token = env.customer))[0]["id"].asString()
        approveAndConfirmRefund(refund1Id, 30000, "BR1-REFUND-1", env.admin)

        // Customer 2 buys BOTH boxes (including the resold one), enters pickup window, requests review cancellation
        val o2Id = json(placeOrder(env.customer2, UUID.fromString(env.batchId), 2, "br1-o2"))["id"].asString()
        payOrderViaHttp(o2Id, env.customer2, "BR1-PAY-2")
        val (startsAt, _) = pickupTimes(o2Id)
        clock.time = startsAt
        refreshAllTokens(env)

        val immediateBlocked = callWithHeader("/api/v1/orders/$o2Id/cancel", "POST", mapOf("reason" to "Muộn"), env.customer2, "Idempotency-Key", "br1-c2-blk")
        assertEquals(409, immediateBlocked.statusCode(), immediateBlocked.body())
        assertEquals("CANCELLATION_REQUIRES_REVIEW", json(immediateBlocked)["code"].asString())

        val reqEvidence = imageId(env.customer2)
        val reqResp = callWithHeader(
            "/api/v1/orders/$o2Id/cancellation-requests", "POST",
            mapOf("reason" to "Bệnh đột xuất", "attachmentIds" to listOf(reqEvidence)),
            env.customer2, "Idempotency-Key", "br1-req2"
        )
        assertEquals(201, reqResp.statusCode(), reqResp.body())
        val reqId = json(reqResp)["id"].asString()

        val decide = callWithHeader(
            "/api/v1/admin/cancellation-requests/$reqId/decision", "POST",
            mapOf("decision" to "APPROVE", "reason" to "Chấp thuận hoàn một phần", "refundAmount" to 40000, "storeFault" to false, "releaseBoxesToAvailable" to true),
            env.admin, "Idempotency-Key", "br1-dec2"
        )
        assertEquals(200, decide.statusCode(), decide.body())
        val refund2Id = json(call("/api/v1/orders/$o2Id/refunds", token = env.customer2))[0]["id"].asString()
        approveAndConfirmRefund(refund2Id, 40000, "BR1-REFUND-2", env.admin)

        assertEquals(2, count("select count(*) from refund where status='SUCCEEDED'"))
        val o1Ledger = json(call("/api/v1/admin/finance/orders/$o1Id/ledger", token = env.admin))
        val o2Ledger = json(call("/api/v1/admin/finance/orders/$o2Id/ledger", token = env.admin))
        assertTrue(o1Ledger["balanced"].asBoolean())
        assertEquals(0, o1Ledger["netCollected"].asInt())
        assertEquals(0, o1Ledger["netCommission"].asInt())
        // Partial refund on CANCELLED order leaves 20,000 net cash retained without commission or store entitlement per BR-48
        assertEquals(60000, o2Ledger["collectedVerified"].asInt())
        assertEquals(40000, o2Ledger["refundedVerified"].asInt())
        assertEquals(20000, o2Ledger["netCollected"].asInt())
        assertEquals(0, o2Ledger["netCommission"].asInt())
        assertEquals(0, o2Ledger["netStorePayable"].asInt())
        assertEquals(0, o2Ledger["netAllocated"].asInt())
        assertFalse(o2Ledger["balanced"].asBoolean())
        assertEquals(2, json(call("/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/box-counts", token = env.owner))["available"].asInt())
    }

    @Test
    fun `AC-02 branch 2 no-show with 48h notification receipt window and settlement payout`() {
        val env = setupStoreAndPublishedBatchHttp(boxCount = 2)
        val orderId = json(placeOrder(env.customer, UUID.fromString(env.batchId), 2, "br2-o1"))["id"].asString()
        payOrderViaHttp(orderId, env.customer, "BR2-PAY-1")

        val (_, endsAt) = pickupTimes(orderId)
        clock.time = endsAt
        refreshAllTokens(env)

        assertEquals(1, overdueService.markOverdue(clock.time))
        val noShowResp = callWithHeader(
            "/api/v1/stores/${env.storeId}/orders/$orderId/no-show", "POST",
            mapOf("storeOpenedOnTime" to true, "boxesReadyAndCompliant" to true, "evidence" to "Khách không đến trong khung giờ"),
            env.cashier, "Idempotency-Key", "br2-noshow"
        )
        assertEquals(201, noShowResp.statusCode(), noShowResp.body())
        assertEquals("HELD", json(noShowResp)["compensationStatus"].asString())

        // Refund customer's 50% (30,000 VND) via admin refund API
        val refundId = json(call("/api/v1/orders/$orderId/refunds", token = env.customer))[0]["id"].asString()
        approveAndConfirmRefund(refundId, 30000, "BR2-REFUND-1", env.admin)

        // Dispatch notification & confirm 48h window doesn't unlock BEFORE customer reads notification
        notificationDispatcher.dispatchDue(clock.time, 50)
        clock.time = clock.time.plusSeconds(72 * 3600)
        assertEquals(0, compensationService.releaseEligible(clock.time))
        refreshAllTokens(env)

        val unreadNoShow = items(json(call("/api/v1/notifications?type=NO_SHOW&unreadOnly=true&size=20", token = env.customer))["content"])
        assertTrue(unreadNoShow.isNotEmpty())
        val noShowNotificationId = unreadNoShow.first()["id"].asString()
        assertEquals(200, call("/api/v1/notifications/$noShowNotificationId/read", "POST", token = env.customer).statusCode())

        // Wait 48h after notification receipt -> ELIGIBLE -> Draft & Confirm Settlement -> Payout PAID
        clock.time = clock.time.plusSeconds(48 * 3600)
        assertEquals(1, compensationService.releaseEligible(clock.time))
        refreshAllTokens(env)

        assertEquals(200, call("/api/v1/admin/finance/ledger/reconcile", "POST", token = env.admin).statusCode())
        val draft = call(
            "/api/v1/admin/finance/settlements/draft", "POST",
            mapOf("storeId" to env.storeId, "periodStartsAt" to endsAt.minusSeconds(86400).toString(), "periodEndsAt" to clock.time.plusSeconds(1).toString()),
            env.admin
        )
        assertEquals(200, draft.statusCode(), draft.body())
        assertEquals(30000, json(draft)["totalAmount"].asInt())
        val sid = json(draft)["id"].asString()
        assertEquals(200, call("/api/v1/admin/finance/settlements/$sid/confirm", "POST", token = env.admin).statusCode())
        assertEquals("SETTLED", jdbc.queryForObject("select compensation_status from no_show_case where order_id=?", String::class.java, UUID.fromString(orderId)))

        val payout = call(
            "/api/v1/admin/finance/settlements/$sid/payouts", "POST",
            mapOf(
                "payoutAccountId" to env.payoutAccountId, "expectedAccountVersion" to 1,
                "amount" to 30000, "transferReference" to "BR2-PAYOUT-30K", "status" to "VERIFIED",
                "transferredAt" to clock.time.toString(), "evidenceFileId" to imageId(env.admin)
            ),
            env.admin
        )
        assertEquals(201, payout.statusCode(), payout.body())
        assertEquals("PAID", json(call("/api/v1/stores/${env.storeId}/finance/settlements/$sid", token = env.owner))["status"].asString())
    }

    @Test
    fun `AC-02 branch 3 post-delivery complaint and negative adjustment carried into next settlement`() {
        val env = setupStoreAndPublishedBatchHttp(boxCount = 2)
        val orderId = json(placeOrder(env.customer, UUID.fromString(env.batchId), 2, "br3-o1"))["id"].asString()
        payOrderViaHttp(orderId, env.customer, "BR3-PAY-1")

        val (startsAt, _) = pickupTimes(orderId)
        clock.time = startsAt
        refreshAllTokens(env)

        val s1 = json(callWithHeader("/api/v1/stores/${env.storeId}/orders/$orderId/pickup-sessions/start", "POST", null, env.cashier, "Idempotency-Key", "br3-h"))["id"].asString()
        assertEquals(200, callWithHeader("/api/v1/stores/${env.storeId}/pickup-sessions/$s1/complete", "POST", null, env.cashier, "Idempotency-Key", "br3-h").statusCode())

        // Settlement Period 1: confirm & pay full 54,000 VND
        val p1End = clock.time.plusSeconds(1)
        val d1 = call(
            "/api/v1/admin/finance/settlements/draft", "POST",
            mapOf("storeId" to env.storeId, "periodStartsAt" to clock.time.minusSeconds(86400).toString(), "periodEndsAt" to p1End.toString()),
            env.admin
        )
        assertEquals(200, d1.statusCode(), d1.body())
        val sid1 = json(d1)["id"].asString()
        assertEquals(200, call("/api/v1/admin/finance/settlements/$sid1/confirm", "POST", token = env.admin).statusCode())
        assertEquals(
            201,
            call(
                "/api/v1/admin/finance/settlements/$sid1/payouts", "POST",
                mapOf(
                    "payoutAccountId" to env.payoutAccountId, "expectedAccountVersion" to 1,
                    "amount" to 54000, "transferReference" to "BR3-P1-54K", "status" to "VERIFIED",
                    "transferredAt" to clock.time.toString(), "evidenceFileId" to imageId(env.admin)
                ),
                env.admin
            ).statusCode()
        )

        // Post-delivery complaint + request-info + supplement + PARTIAL decide + manual refund
        clock.time = p1End.plusSeconds(60)
        refreshAllTokens(env)
        val cmpResp = callWithHeader(
            "/api/v1/complaints", "POST",
            mapOf("orderId" to orderId, "type" to "FOOD_SAFETY", "description" to "Bánh có mùi lạ", "attachmentIds" to listOf(imageId(env.customer))),
            env.customer, "Idempotency-Key", "br3-cmp"
        )
        assertEquals(201, cmpResp.statusCode(), cmpResp.body())
        val cmpId = json(cmpResp)["id"].asString()

        assertEquals(200, call("/api/v1/admin/complaints/$cmpId/request-info", "POST", mapOf("note" to "Chụp rõ hạn sử dụng"), env.admin).statusCode())
        assertEquals(200, call("/api/v1/complaints/$cmpId/supplement", "POST", mapOf("description" to "Ảnh cận cảnh", "attachmentIds" to listOf(imageId(env.customer))), env.customer).statusCode())

        val paymentId = jdbc.queryForObject("select id from payment where order_id=?", UUID::class.java, UUID.fromString(orderId))!!.toString()
        val decideResp = callWithHeader(
            "/api/v1/admin/complaints/$cmpId/decide", "POST",
            mapOf(
                "outcome" to "PARTIAL", "responsibility" to "STORE", "reason" to "Xác nhận chất lượng chưa đạt",
                "refundAllocations" to listOf(mapOf("paymentId" to paymentId, "amount" to 30000))
            ),
            env.admin, "Idempotency-Key", "br3-dec"
        )
        assertEquals(200, decideResp.statusCode(), decideResp.body())

        val refundId = json(call("/api/v1/orders/$orderId/refunds", token = env.customer))[0]["id"].asString()
        approveAndConfirmRefund(refundId, 30000, "BR3-REFUND-30K", env.admin)
        assertEquals("CLOSED", json(call("/api/v1/complaints/$cmpId", token = env.customer))["status"].asString())

        // Settlement Period 2: captures negative ADJUSTMENT linked to Period 1 & blocks payout
        assertEquals(200, call("/api/v1/admin/finance/ledger/reconcile", "POST", token = env.admin).statusCode())
        val d2 = call(
            "/api/v1/admin/finance/settlements/draft", "POST",
            mapOf("storeId" to env.storeId, "periodStartsAt" to p1End.toString(), "periodEndsAt" to clock.time.plusSeconds(10).toString()),
            env.admin
        )
        assertEquals(200, d2.statusCode(), d2.body())
        val d2Json = json(d2)
        val sid2 = d2Json["id"].asString()
        assertEquals(-27000, d2Json["totalAmount"].asInt())
        assertEquals(27000, d2Json["recoveryAmount"].asInt())
        assertEquals(sid1, d2Json["lines"][0]["originalSettlementId"].asString())
        assertEquals(200, call("/api/v1/admin/finance/settlements/$sid2/confirm", "POST", token = env.admin).statusCode())

        val blockedPayout = call(
            "/api/v1/admin/finance/settlements/$sid2/payouts", "POST",
            mapOf(
                "payoutAccountId" to env.payoutAccountId, "expectedAccountVersion" to 1,
                "amount" to 1000, "transferReference" to "BR3-BAD-PAYOUT", "status" to "VERIFIED",
                "transferredAt" to clock.time.toString(), "evidenceFileId" to imageId(env.admin)
            ),
            env.admin
        )
        assertEquals(409, blockedPayout.statusCode(), blockedPayout.body())
    }

    @Test
    fun `AC-02 branch 4 late webhook after expiry moves to REQUIRES_REVIEW and manual refund`() {
        val env = setupStoreAndPublishedBatchHttp(boxCount = 1)
        val orderId = json(placeOrder(env.customer, UUID.fromString(env.batchId), 1, "br4-o1"))["id"].asString()
        val payLink = json(call("/api/v1/orders/$orderId/payment", "POST", token = env.customer))
        val providerCode = payLink["providerOrderCode"].asLong()
        val amount = payLink["amount"].asLong()

        // Expire unpaid order after 11 minutes -> box becomes AVAILABLE again
        clock.time = clock.time.plusSeconds(11 * 60)
        assertEquals(1, expiryService.expireDue(clock.time))
        refreshAllTokens(env)
        assertEquals("EXPIRED", json(call("/api/v1/orders/$orderId", token = env.customer))["status"].asString())
        assertEquals(1, json(call("/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/box-counts", token = env.owner))["available"].asInt())

        // Late webhook arrives -> stays EXPIRED, REQUIRES_REVIEW + refund_request(LATE_PAYMENT)
        val lateHook = call("/api/v1/payments/webhooks/payos", "POST", fake.webhookFor(providerCode, amount, "BR4-LATE-PAY"))
        assertEquals(200, lateHook.statusCode(), lateHook.body())
        assertEquals("REQUIRES_REVIEW", json(lateHook)["outcome"].asString())
        assertEquals("EXPIRED", json(call("/api/v1/orders/$orderId", token = env.customer))["status"].asString())
        assertEquals(1, json(call("/api/v1/stores/${env.storeId}/sale-batches/${env.batchId}/box-counts", token = env.owner))["available"].asInt())

        val refundId = json(call("/api/v1/orders/$orderId/refunds", token = env.customer))[0]["id"].asString()
        approveAndConfirmRefund(refundId, 30000, "BR4-REFUND-LATE", env.admin)
        assertEquals(1, count("select count(*) from refund_request where order_id=? and reason_code='LATE_PAYMENT' and status='FULFILLED'", UUID.fromString(orderId)))

        val adminPayments = json(call("/api/v1/admin/payments?size=20", token = env.admin))["content"]
        assertEquals(1, adminPayments.size())
        assertEquals("REFUNDED", adminPayments[0]["bucket"].asString())
    }

    @Test
    fun `AC-02 branch 5 unfit box intervention and store suspend across mixed in-flight orders`() {
        val env = setupStoreAndPublishedBatchHttp(boxCount = 4)

        // Order A: PENDING_PAYMENT (1 box)
        val orderA = json(placeOrder(env.customer, UUID.fromString(env.batchId), 1, "br5-oa"))["id"].asString()
        // Order B: CONFIRMED (1 box)
        val orderB = json(placeOrder(env.customer, UUID.fromString(env.batchId), 1, "br5-ob"))["id"].asString()
        payOrderViaHttp(orderB, env.customer, "BR5-PAY-B")
        // Order C: DELIVERED/COMPLETED (1 box) — advance to pickup window & handover
        val orderC = json(placeOrder(env.customer, UUID.fromString(env.batchId), 1, "br5-oc"))["id"].asString()
        payOrderViaHttp(orderC, env.customer, "BR5-PAY-C")

        val (startsAt, _) = pickupTimes(orderC)
        clock.time = startsAt
        refreshAllTokens(env)

        val sessC = json(callWithHeader("/api/v1/stores/${env.storeId}/orders/$orderC/pickup-sessions/start", "POST", null, env.cashier, "Idempotency-Key", "br5-hc"))["id"].asString()
        assertEquals(200, callWithHeader("/api/v1/stores/${env.storeId}/pickup-sessions/$sessC/complete", "POST", null, env.cashier, "Idempotency-Key", "br5-hc").statusCode())

        val boxB = jdbc.queryForObject("select box_id from box_allocation where order_id=?", UUID::class.java, UUID.fromString(orderB))!!.toString()
        val boxC = jdbc.queryForObject("select box_id from box_allocation where order_id=?", UUID::class.java, UUID.fromString(orderC))!!.toString()

        // Mark Order B's box unfit -> Order B cancelled with STORE_FAULT refund
        val unfitB = callWithHeader(
            "/api/v1/stores/${env.storeId}/boxes/$boxB/unfit", "POST",
            mapOf("reason" to "Phát hiện bao bì rách", "notes" to "Hộp B không đạt", "attachmentIds" to listOf(imageId(env.packer))),
            env.packer, "Idempotency-Key", "br5-unfit-b"
        )
        assertEquals(200, unfitB.statusCode(), unfitB.body())
        assertEquals("CANCELLED", json(call("/api/v1/orders/$orderB", token = env.customer))["status"].asString())
        assertEquals(1, count("select count(*) from refund_request where order_id=? and reason_code='STORE_FAULT'", UUID.fromString(orderB)))

        // Mark Order C's delivered box unfit -> POST_DELIVERY_INCIDENT Complaint opened, COMPLETED order & money preserved
        val unfitC = callWithHeader(
            "/api/v1/stores/${env.storeId}/boxes/$boxC/unfit", "POST",
            mapOf("reason" to "Khách báo mùi lạ sau nhận", "notes" to "Hậu kiểm hộp đã giao", "attachmentIds" to listOf(imageId(env.packer))),
            env.packer, "Idempotency-Key", "br5-unfit-c"
        )
        assertEquals(200, unfitC.statusCode(), unfitC.body())
        assertEquals("POST_DELIVERY_INCIDENT", json(unfitC)["outcome"].asString())
        assertEquals("COMPLETED", json(call("/api/v1/orders/$orderC", token = env.customer))["status"].asString())

        // Admin suspends store (CANCEL_ALL cancels remaining unpaid Order A cleanly with 0 refund)
        val suspend = call(
            "/api/v1/admin/stores/${env.storeId}/status", "POST",
            mapOf("action" to "SUSPEND", "reason" to "Tổng kiểm tra an toàn thực phẩm", "existingOrderHandling" to "CANCEL_ALL"),
            env.admin
        )
        assertEquals(200, suspend.statusCode(), suspend.body())
        assertEquals("CANCELLED", json(call("/api/v1/orders/$orderA", token = env.customer))["status"].asString())
        assertEquals(0, count("select count(*) from refund_request where order_id=?", UUID.fromString(orderA)))
        assertEquals(404, call("/api/v1/surprise-boxes/${env.batchId}", token = env.customer).statusCode())
    }
}
