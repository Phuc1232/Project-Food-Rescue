// AC-03,04 (T9.1): >=100 concurrent user contention and NFR-1/NFR-2 latency benchmark tests.
package com.foodrescue.backend

import com.foodrescue.backend.payment.gateway.FakePaymentGateway
import com.foodrescue.backend.payment.gateway.PaymentGateway
import com.foodrescue.backend.support.ConcurrentLoadHarness
import com.foodrescue.backend.support.LoadSample
import com.foodrescue.backend.support.StoreTestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.test.annotation.DirtiesContext
import java.sql.Timestamp
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.random.Random

@Import(PickupClockConfiguration::class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ConcurrentLoadAndLatencyTests : StoreTestFixtures() {
    @Autowired lateinit var clock: PickupTestClock
    @Autowired lateinit var gateway: PaymentGateway

    private val fake get() = gateway as FakePaymentGateway
    private val baseUrl get() = "http://localhost:$port$contextPath"

    @BeforeEach
    fun resetFixtures() {
        clock.time = fixtureNow().truncatedTo(ChronoUnit.MICROS)
        fake.reset()
    }

    private fun provisionCustomers(count: Int, prefix: String): List<Pair<String, String>> {
        // Clear any prior test-setup rate-limit rows from shared 127.0.0.1 before & between setup batches.
        jdbc.update("delete from auth_rate_limit")
        val accounts = mutableListOf<Pair<String, String>>()
        for (i in 1..count) {
            val email = "$prefix.$i@example.test"
            val token = user(email)
            accounts += email to token
            if (i % 5 == 0) jdbc.update("delete from auth_rate_limit")
        }
        jdbc.update("delete from auth_rate_limit")
        return accounts
    }

    @Test
    fun `AC-03 105 concurrent customers racing for 15 available boxes allocate zero duplicates and meet NFR-1`() {
        val owner = user("owner.race@example.test")
        val admin = makeAdmin("admin.race@example.test")
        val storeId = store(owner, admin, "Cửa hàng Race 105")
        openAllWeek(storeId, owner)
        val batchId = openOffer(storeId, owner, ownerEmail = "owner.race@example.test", boxes = 15, price = 30000)

        val customers = provisionCustomers(105, "racer")
        val harness = ConcurrentLoadHarness(baseUrl, mapper)

        val tasks = customers.mapIndexed { idx, (_, token) ->
            {
                harness.httpCall(
                    group = "NFR1_PLACE_ORDER",
                    path = "/api/v1/orders",
                    method = "POST",
                    body = mapOf("batchId" to batchId, "quantity" to 1, "acceptedPolicyVersion" to 1),
                    token = token,
                    extraHeaders = mapOf("Idempotency-Key" to "race-order-$idx")
                )
            }
        }

        val samples = harness.runConcurrent(tasks, timeoutSeconds = 120)
        ConcurrentLoadHarness.assertAllStatusesIn(samples, setOf(201, 409))

        val created = samples.filter { it.statusCode == 201 }
        val rejected = samples.filter { it.statusCode == 409 }
        assertEquals(15, created.size, "Expected exactly 15 winners out of 105 racers")
        assertEquals(90, rejected.size, "Expected exactly 90 409 NOT_ENOUGH_BOXES")
        assertTrue(rejected.all { mapper.readTree(it.body)["code"].asString() == "NOT_ENOUGH_BOXES" })

        assertEquals(15, count("select count(*) from customer_order where sale_batch_id=?", batchId))
        assertEquals(15, count("select count(*) from box_allocation where status in ('HELD','CONFIRMED')"))
        assertEquals(
            0,
            count("select count(*) from (select box_id from box_allocation where status in ('HELD','CONFIRMED') group by box_id having count(*) > 1) dup")
        )
        assertEquals(0, json(call("/api/v1/stores/$storeId/sale-batches/$batchId/box-counts", token = owner))["available"].asInt())

        val stats = ConcurrentLoadHarness.summarizeByGroup(samples)
        ConcurrentLoadHarness.printReport("AC-03 105-User Order Contention", stats)
        ConcurrentLoadHarness.assertP95AtMost(stats.getValue("NFR1_PLACE_ORDER"), 3000L)
    }

    @Test
    fun `AC-04a 100 plus concurrent payment webhooks and settlement payout contention remain consistent`() {
        val owner = user("owner.hook@example.test")
        val admin = makeAdmin("admin.hook@example.test")
        val storeId = store(owner, admin, "Cửa hàng Webhook 100")
        openAllWeek(storeId, owner)
        val batchId = openOffer(storeId, owner, ownerEmail = "owner.hook@example.test", boxes = 30, price = 30000)

        val customers = provisionCustomers(10, "payer")
        val payLinks = (0 until 25).map { idx ->
            val token = customers[idx % customers.size].second
            val orderId = UUID.fromString(json(placeOrder(token, batchId, 1, "hook-order-$idx"))["id"].asString())
            val payResp = call("/api/v1/orders/$orderId/payment", "POST", token = token)
            assertEquals(201, payResp.statusCode(), payResp.body())
            val code = json(payResp)["providerOrderCode"].asLong()
            val amount = json(payResp)["amount"].asLong()
            Triple(orderId, code, amount)
        }

        // Wave 1: 100 concurrent webhooks across 25 in-window orders (2 duplicate + 2 conflicting refs per order)
        val harness = ConcurrentLoadHarness(baseUrl, mapper)
        val webhookTasks = mutableListOf<() -> LoadSample>()
        payLinks.forEachIndexed { idx, (_, code, amount) ->
            val dupBody = fake.webhookFor(code, amount, "WH-DUP-$idx")
            val altA = fake.webhookFor(code, amount, "WH-EXA-$idx")
            val altB = fake.webhookFor(code, amount, "WH-EXB-$idx")
            webhookTasks += { harness.httpCall("WEBHOOK_DUP_REPLAY", "/api/v1/payments/webhooks/payos", "POST", dupBody) }
            webhookTasks += { harness.httpCall("WEBHOOK_DUP_REPLAY", "/api/v1/payments/webhooks/payos", "POST", dupBody) }
            webhookTasks += { harness.httpCall("WEBHOOK_EXCESS_RACE", "/api/v1/payments/webhooks/payos", "POST", altA) }
            webhookTasks += { harness.httpCall("WEBHOOK_EXCESS_RACE", "/api/v1/payments/webhooks/payos", "POST", altB) }
        }
        assertEquals(100, webhookTasks.size)

        val webhookSamples = harness.runConcurrent(webhookTasks, timeoutSeconds = 120)
        ConcurrentLoadHarness.assertAllStatusesIn(webhookSamples, setOf(200))

        for ((orderId, _, _) in payLinks) {
            assertEquals("CONFIRMED", jdbc.queryForObject("select status from customer_order where id=?", String::class.java, orderId))
            assertEquals(1, count("select count(*) from financial_event where order_id=? and type='PAYMENT_RECEIVED'", orderId))
            assertEquals(1, count("select count(*) from payment where order_id=? and status='VERIFIED'", orderId))
            assertEquals(1, count("select count(*) from box_allocation where order_id=? and status='CONFIRMED'", orderId))
        }
        assertEquals(50, count("select count(*) from payment where status='REQUIRES_REVIEW'"))
        assertEquals(50, count("select count(*) from refund_request where reason_code='ALREADY_PAID'"))

        // Wave 2: clean store -> handover -> settlement draft -> 10 concurrent confirms + 10 concurrent manual payouts
        val owner2 = user("owner.settle@example.test")
        val store2 = store(owner2, admin, "Cửa hàng Settlement Race")
        openAllWeek(store2, owner2)
        val batch2 = openOffer(store2, owner2, ownerEmail = "owner.settle@example.test", boxes = 2, price = 30000)
        val buyer2 = customers[0].second
        val order2 = UUID.fromString(json(placeOrder(buyer2, batch2, 2, "settle-o1"))["id"].asString())
        val code2 = json(call("/api/v1/orders/$order2/payment", "POST", token = buyer2))["providerOrderCode"].asLong()
        assertEquals(200, call("/api/v1/payments/webhooks/payos", "POST", fake.webhookFor(code2, 60000, "STL-PAY-1")).statusCode())
        val pickupStart = jdbc.queryForObject("select pickup_starts_at from customer_order where id=?", Timestamp::class.java, order2)!!.toInstant()
        clock.time = pickupStart
        val freshOwner2 = login("owner.settle@example.test")["accessToken"].asString()
        val freshAdmin = login("admin.hook@example.test")["accessToken"].asString()
        val sess2 = json(callWithHeader("/api/v1/stores/$store2/orders/$order2/pickup-sessions/start", "POST", null, freshOwner2, "Idempotency-Key", "stl-h"))["id"].asString()
        assertEquals(200, callWithHeader("/api/v1/stores/$store2/pickup-sessions/$sess2/complete", "POST", null, freshOwner2, "Idempotency-Key", "stl-h").statusCode())

        val payoutAcc = json(
            call("/api/v1/stores/$store2/finance/payout-account", "PUT", mapOf("bankCode" to "VCB", "accountNumber" to "5566778899", "accountHolderName" to "SETTLE OWNER"), freshOwner2)
        )["id"].asString()
        assertEquals(200, call("/api/v1/admin/finance/stores/$store2/payout-accounts/$payoutAcc/verify", "POST", mapOf("expectedVersion" to 1), freshAdmin).statusCode())
        val sid = json(
            call(
                "/api/v1/admin/finance/settlements/draft", "POST",
                mapOf("storeId" to store2, "periodStartsAt" to clock.time.minusSeconds(86400).toString(), "periodEndsAt" to clock.time.plusSeconds(1).toString()),
                freshAdmin
            )
        )["id"].asString()
        val payoutEvidence = imageId(freshAdmin)

        val confirmTasks = (1..10).map {
            { harness.httpCall("SETTLEMENT_CONFIRM", "/api/v1/admin/finance/settlements/$sid/confirm", "POST", null, freshAdmin) }
        }
        val confirmSamples = harness.runConcurrent(confirmTasks, timeoutSeconds = 60)
        ConcurrentLoadHarness.assertAllStatusesIn(confirmSamples, setOf(200))
        assertEquals(1, count("select count(*) from audit_log where action='SETTLEMENT_CONFIRMED' and entity_id=?", UUID.fromString(sid)))

        val payoutTasks = (1..10).map { i ->
            {
                harness.httpCall(
                    "SETTLEMENT_PAYOUT",
                    "/api/v1/admin/finance/settlements/$sid/payouts",
                    "POST",
                    mapOf(
                        "payoutAccountId" to payoutAcc,
                        "expectedAccountVersion" to 1,
                        "amount" to 30000,
                        "transferReference" to "CONC-PAYOUT-$i",
                        "status" to "VERIFIED",
                        "transferredAt" to clock.time.toString(),
                        "evidenceFileId" to payoutEvidence
                    ),
                    freshAdmin
                )
            }
        }
        val payoutSamples = harness.runConcurrent(payoutTasks, timeoutSeconds = 60)
        ConcurrentLoadHarness.assertAllStatusesIn(payoutSamples, setOf(201, 409))
        assertEquals(1, payoutSamples.count { it.statusCode == 201 })
        assertEquals(9, payoutSamples.count { it.statusCode == 409 })

        val settlementDetail = json(call("/api/v1/admin/finance/settlements/$sid", token = freshAdmin))
        assertEquals(30000, settlementDetail["verifiedPaidAmount"].asInt())
        assertEquals(24000, settlementDetail["remainingPayableAmount"].asInt())

        val stats = ConcurrentLoadHarness.summarizeByGroup(webhookSamples + confirmSamples + payoutSamples)
        ConcurrentLoadHarness.printReport("AC-04a Webhooks & Finance Contention (120 calls)", stats)
    }

    @Test
    fun `AC-04b 105 concurrent mixed hot traffic measures p95 against NFR-1 3000ms and NFR-2 5000ms`() {
        val admin = makeAdmin("admin.mix@example.test")
        val owners = (1..3).map { i -> user("owner.mix$i@example.test") }
        val stores = owners.mapIndexed { idx, o ->
            val sid = store(o, admin, "Load Shop ${idx + 1}")
            openAllWeek(sid, o)
            sid
        }
        val batches = stores.flatMapIndexed { idx, sid ->
            listOf(
                openOffer(sid, owners[idx], ownerEmail = "owner.mix${idx + 1}@example.test", boxes = 5, price = 25000 + idx * 5000),
                openOffer(sid, owners[idx], ownerEmail = "owner.mix${idx + 1}@example.test", boxes = 5, price = 35000 + idx * 5000)
            )
        }

        val customers = provisionCustomers(30, "mix")
        val refreshTokens = (0 until 10).map { i ->
            if (i % 5 == 0) jdbc.update("delete from auth_rate_limit")
            login(customers[i].first)["refreshToken"].asString()
        }
        val placedOrders = (0 until 20).map { i ->
            val token = customers[i].second
            val batch = batches[i % batches.size]
            val id = json(placeOrder(token, batch, 1, "mix-order-$i"))["id"].asString()
            token to id
        }

        jdbc.update("delete from auth_rate_limit")
        val harness = ConcurrentLoadHarness(baseUrl, mapper)
        // Warm keep-alive connection pool & JPA plans with 1 unmeasured lookup before firing 105 concurrent users.
        assertEquals(200, harness.httpCall("WARMUP", "/api/v1/accounts/me", "GET", token = customers[0].second).statusCode)

        val tasks = mutableListOf<() -> LoadSample>()

        // 5 concurrent password logins (Argon2id OWASP 19MiB; realistic mobile cold-login ratio)
        customers.take(5).forEach { (email, _) ->
            tasks += {
                harness.httpCall(
                    group = "NFR1_LOGIN",
                    path = "/api/v1/auth/login",
                    method = "POST",
                    body = mapOf("email" to email, "password" to password)
                )
            }
        }
        // 10 concurrent mobile JWT refresh rotations across distinct sessions
        refreshTokens.forEach { rt ->
            tasks += {
                harness.httpCall(
                    group = "NFR1_REFRESH",
                    path = "/api/v1/auth/refresh",
                    method = "POST",
                    body = mapOf("refreshToken" to rt)
                )
            }
        }
        // 25 /accounts/me
        repeat(25) { i ->
            val token = customers[i % customers.size].second
            tasks += { harness.httpCall("NFR1_ACCOUNT_ME", "/api/v1/accounts/me", "GET", token = token) }
        }
        // 20 /surprise-boxes/{batchId} detail
        repeat(20) { i ->
            val token = customers[i % customers.size].second
            val batch = batches[i % batches.size]
            tasks += { harness.httpCall("NFR1_OFFER_DETAIL", "/api/v1/surprise-boxes/$batch", "GET", token = token) }
        }
        // 20 /orders/{id} detail
        placedOrders.forEach { (token, orderId) ->
            tasks += { harness.httpCall("NFR1_ORDER_DETAIL", "/api/v1/orders/$orderId", "GET", token = token) }
        }
        // 25 search/filter/map requests (NFR-2)
        val searchQueries = listOf(
            "/api/v1/surprise-boxes?page=0&size=20&sort=price",
            "/api/v1/surprise-boxes?categoryCode=BAKERY&maxPrice=45000",
            "/api/v1/store-search?q=Load",
            "/api/v1/store-map?minLat=10.7&maxLat=10.85&minLng=106.6&maxLng=106.8"
        )
        repeat(25) { i ->
            val token = customers[i % customers.size].second
            val path = searchQueries[i % searchQueries.size]
            tasks += { harness.httpCall("NFR2_SEARCH_LIST", path, "GET", token = token) }
        }

        assertEquals(105, tasks.size)
        val samples = harness.runConcurrent(tasks.shuffled(Random(20261128)), timeoutSeconds = 120)
        ConcurrentLoadHarness.assertAllStatusesIn(samples, setOf(200))

        val nfr1Samples = samples.filter { it.group.startsWith("NFR1_") }
        val nfr2Samples = samples.filter { it.group.startsWith("NFR2_") }
        val stats = ConcurrentLoadHarness.summarizeByGroup(samples)

        ConcurrentLoadHarness.printReport(
            "AC-04b Mixed Hot Endpoints (105 concurrent requests)",
            stats,
            mapOf("NFR1_ALL_NORMAL" to nfr1Samples, "NFR2_ALL_SEARCH" to nfr2Samples)
        )

        stats.filterKeys { it.startsWith("NFR1_") }.values.forEach { ConcurrentLoadHarness.assertP95AtMost(it, 3000L) }
        ConcurrentLoadHarness.assertP95AtMost(ConcurrentLoadHarness.computeStats("NFR1_ALL_NORMAL", nfr1Samples), 3000L)
        ConcurrentLoadHarness.assertP95AtMost(ConcurrentLoadHarness.computeStats("NFR2_ALL_SEARCH", nfr2Samples), 5000L)
    }
}
