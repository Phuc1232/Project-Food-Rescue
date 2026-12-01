package com.foodrescue.app.feature.finance.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.*
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.auth.domain.*
import com.foodrescue.app.feature.store.data.remote.*
import kotlinx.coroutines.runBlocking
import mockwebserver3.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class FinanceDetailsRemoteTest {
    @Test fun adminReadsDisputedAmountsAndRecordsEvidence() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body("""{"content":[{"id":"review","orderCode":"FR1","providerOrderCode":100006,"expectedAmount":10000,"observedPaid":2000}],"totalPages":1}""").build())
            server.enqueue(MockResponse.Builder().code(204).build())
            server.start()
            val http = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(), SessionEvents())
            val repo = RemoteAdminPaymentRepository(http.create())
            val review = repo.linkReviews().single()
            assertEquals(10000L, review.expectedAmount)
            assertEquals(2000L, review.observedPaid)
            repo.resolveForeignLink(review.id, "Verified original receipt")
            assertEquals("/api/v1/admin/payment-link-reviews", server.takeRequest().url.encodedPath)
            val resolution = server.takeRequest()
            assertEquals("POST", resolution.method)
            assertEquals("/api/v1/admin/payment-link-reviews/review/foreign", resolution.url.encodedPath)
            assertEquals("""{"note":"Verified original receipt"}""", resolution.body!!.utf8())
        }
    }

    private val ledger = """{"orderId":"o","orderCode":"FR1","balanced":false,"collectedVerified":30000.00,"refundedVerified":0,"netCollected":30000,
        "grossCommission":6000,"commissionAdjustment":0,"netCommission":6000,"grossStorePayable":24000,"storeAdjustment":-1000.00,"netStorePayable":23000,
        "grossNoShowCompensation":0,"noShowAdjustment":0,"netNoShowCompensation":0,"netAllocated":29000,
        "entries":[{"id":"entry","type":"ADJUSTMENT","amount":-1000.00,"originalEntryId":"original","occurredAt":"2026-11-01T00:00:00Z"}]}"""
    @Test fun adminLoadsCurrentPaymentMoneyLedgerAndReconciles() = runBlocking {
        val calls = CopyOnWriteArrayList<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath; calls += "${request.method} $path"
                val body = when (path) {
                    "/api/v1/admin/payments/p" -> """{"id":"p","providerTransactionId":"BANK-1","orderId":"o","orderCode":"FR1","amount":30000,"status":"VERIFIED","bucket":"APPLIED","receivedAt":"2026-11-01T00:00:00Z"}"""
                    "/api/v1/admin/orders/o/money" -> """{"orderId":"o","orderCode":"FR1","orderStatus":"COMPLETED","totalAmount":30000,"received":45000,"applied":30000,"refundPending":15000,"refunded":0}"""
                    "/api/v1/admin/finance/orders/o/ledger" -> ledger
                    "/api/v1/admin/finance/ledger/reconcile" -> """{"eventsScanned":3,"entriesCreated":4,"entriesSkippedAlreadyPosted":2}"""
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        try {
            val http = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(), SessionEvents())
            val repository = RemoteAdminPaymentRepository(http.create())
            val detail = repository.inspect("p")
            assertEquals("o", detail.payment.orderId)
            assertEquals(15000L, detail.money!!.amounts.single { it.label == "Chờ hoàn" }.amount)
            assertFalse(detail.ledger!!.balanced)
            assertEquals(-1000L, detail.ledger.entries.single().amount)
            assertEquals("original", detail.ledger.entries.single().adjustmentOf)
            assertEquals(4, repository.reconcileLedger().created)
            assertTrue(calls.contains("GET /api/v1/admin/payments/p"))
            assertTrue(calls.contains("GET /api/v1/admin/orders/o/money"))
            assertTrue(calls.contains("POST /api/v1/admin/finance/ledger/reconcile"))
        } finally { server.close() }
    }
    @Test fun ownerLoadsSettlementLinesHoldsPayoutsOrderLedgerAndHistory() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = when (request.url.encodedPath) {
                    "/api/v1/stores/s/orders" -> """{"content":[{"id":"o","orderCode":"FR1","status":"COMPLETED"}],"totalPages":1}"""
                    "/api/v1/stores/s/finance/settlements" -> """{"content":[{"id":"settlement","settlementCode":"ST1","periodStartsAt":"2026-11-01T00:00:00Z","periodEndsAt":"2026-11-02T00:00:00Z","status":"CONFIRMED","payableAmount":23000}],"totalPages":1}"""
                    "/api/v1/stores/s/finance/settlements/settlement" -> """{"id":"settlement","storeId":"s","settlementCode":"ST1","status":"CONFIRMED","periodStartsAt":"2026-11-01T00:00:00Z","periodEndsAt":"2026-11-02T00:00:00Z","recoveryAmount":1000,"pendingPayoutAmount":23000,"payableAmount":23000,"lines":[{"id":"line","orderId":"o","orderCode":"FR1","entryType":"ADJUSTMENT","amount":-1000}],"heldItems":[{"orderId":"held","reason":"OPEN_COMPLAINT","amount":5000}],"payouts":[{"id":"payout","status":"PENDING","amount":23000,"transferReference":"BANK-2"}]}"""
                    "/api/v1/stores/s/finance/orders/o/ledger" -> ledger
                    "/api/v1/stores/s/history" -> """{"content":[{"action":"STORE_PROFILE_UPDATED","occurredAt":"2026-11-01T00:00:00Z","actorRole":"OWNER","before":{"name":"Old"},"after":{"name":"New"}}],"totalPages":1}"""
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        try {
            val http = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(), SessionEvents())
            val owner = AccountSession("owner", CustomerProfile("Owner", "owner@example.test"), 0, false, listOf(StoreAccess("s", true, emptySet())))
            val repository = RemoteOwnerFinanceDetailsRepository(http.create(), OwnerContext(http.create()) { owner })
            assertEquals("o", repository.index().orders.single().id)
            val settlement = repository.settlement("settlement")
            assertEquals(-1000L, settlement.lines.single().amount)
            assertEquals("o", settlement.orders.single().id)
            assertTrue(settlement.holds.single().contains("khiếu nại"))
            assertTrue(settlement.payouts.single().contains("BANK-2"))
            assertEquals(-1000L, repository.ledger("o").entries.single().amount)
            assertTrue(repository.history().single().changes.single().contains("Old → New"))
        } finally { server.close() }
    }
}
