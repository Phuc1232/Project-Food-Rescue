package com.foodrescue.app.feature.order.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.RemoteAdminCancellationRepository
import com.foodrescue.app.feature.account.data.remote.RemoteStoreChangeReviewRepository
import com.foodrescue.app.feature.account.data.remote.RemoteStoreSupervisionRepository
import com.foodrescue.app.feature.discovery.data.remote.OpeningHourDto
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.staff.data.remote.RemoteStaffInvitationRepository
import com.foodrescue.app.feature.staff.domain.EmployeePermission
import com.foodrescue.app.feature.store.domain.StaleStoreChangeReview
import com.foodrescue.app.feature.store.domain.StoreChangeStatus
import com.foodrescue.app.feature.store.domain.StoreRestrictionAction
import com.foodrescue.app.feature.surprisebox.domain.BatchControl
import kotlinx.coroutines.runBlocking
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

/** Follow-ups of the Android ↔ backend integration: paging, invitations, details, supervision, change and cancellation reviews. */
class RemoteFollowUpGapsTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<RecordedRequest, String>>()
    private val store = "5f000000-0000-4000-8000-000000000001"
    private val batch = "6f000000-0000-4000-8000-000000000001"
    private val blocked = "6f000000-0000-4000-8000-000000000002"
    private val order = "7f000000-0000-4000-8000-000000000001"
    private var cancellationRequests = "[]"
    private var decisionCode = 200

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private fun page(items: List<String>, page: Int, totalPages: Int) =
        """{"content":[${items.joinToString(",")}],"page":$page,"size":100,"totalElements":${items.size},"totalPages":$totalPages}"""
    private val conflict = """{"code":"CONFLICT","message":"already resolved","requestId":"r","timestamp":"x","fieldErrors":[]}"""
    private fun adminStore(id: String, name: String) = """{"id":"$id","name":"$name","status":"ACTIVE","owner":{"id":"a","displayName":"Chủ"},"createdAt":"2026-11-01T00:00:00Z"}"""
    private fun batchJson(id: String, status: String, reason: String? = null) = """{"id":"$id","templateId":"t-1","templateName":"Hộp bánh","sellingPrice":30000,
        "minimumValue":60000,"orderDeadline":"2026-11-30T02:00:00Z","pickupStartsAt":"2026-11-30T03:00:00Z","pickupEndsAt":"2026-11-30T05:00:00Z",
        "status":"$status","statusReason":${reason?.let { "\"$it\"" } ?: "null"}}"""
    private val orderView = """{"id":"$order","orderCode":"FR-100","status":"CONFIRMED","storeId":"$store","storeName":"Tiệm A","batchId":"$batch",
        "quantity":1,"unitPrice":30000,"totalAmount":30000,"pickupStartsAt":"2026-11-29T03:00:00Z","pickupEndsAt":"2026-11-29T05:00:00Z",
        "holdExpiresAt":"2026-11-29T01:10:00Z","acceptedAt":"2026-11-29T01:00:00Z"}"""
    private fun cancellation(status: String) = """{"id":"c-1","orderId":"$order","status":"$status","reason":"Không thể đến nhận đúng giờ",
        "requestedAt":"2026-11-29T03:10:00Z","reviewNote":${if (status == "SUBMITTED") "null" else "\"Xác nhận\""},
        "approvedRefundAmount":${if (status == "APPROVED") "30000.00" else "null"}}"""
    private fun change(status: String) = """{"request":{"id":"ch-1","status":"$status","current":{"name":"Tiệm cũ","address":"1 Lê Lợi"},
        "proposed":{"name":"Tiệm mới"},"note":"Đổi biển hiệu","requestedAt":"2026-11-28T00:00:00Z","resolvedAt":null,"resolutionReason":null},
        "store":{"id":"$store","name":"Tiệm cũ","status":"ACTIVE"},"requestedBy":{"id":"o","email":"o@example.test","displayName":"Chủ tiệm"}}"""

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to (request.body?.utf8() ?: "")
                val path = request.url.encodedPath
                val pageNo = request.url.queryParameter("page")?.toInt() ?: 0
                return when {
                    path == "/api/v1/admin/stores" -> json(200, page(listOf(adminStore(if (pageNo == 0) store else "s-2", "Tiệm $pageNo")), pageNo, 2))
                    path == "/api/v1/admin/stores/$store" -> json(200, """{"profile":{"id":"$store","name":"Tiệm A","address":"1 Lê Lợi, Q1",
                        "latitude":10.7,"longitude":106.7,"status":"ACTIVE","version":3},"owner":{"id":"a","displayName":"Chủ"}}""")
                    path == "/api/v1/stores/$store/menu-items" -> json(200, "[]")
                    path == "/api/v1/stores/$store/sale-batches" -> json(200, "[${batchJson(batch, "OPEN")},${batchJson(blocked, "BLOCKED", "Thực phẩm không an toàn")}]")
                    path.matches(Regex("/api/v1/stores/$store/sale-batches/[^/]+/box-counts")) -> json(200, """{"packed":1,"eligible":1}""")
                    path == "/api/v1/stores/$store/sale-batches/$batch/boxes" -> json(200, """[{"id":"b-1","boxCode":"BX1","batchId":"$batch","status":"ELIGIBLE",
                        "totalListedValue":60000,"safeUntil":"2026-11-30T06:00:00Z","packedAt":"2026-11-29T20:00:00Z"}]""")
                    path == "/api/v1/stores/$store/sale-batches/$blocked/boxes" -> json(200, "[]")
                    path == "/api/v1/stores/$store/boxes/b-1" -> json(200, """{"box":{"id":"b-1","boxCode":"BX1","batchId":"$batch","status":"ELIGIBLE",
                        "totalListedValue":60000,"safeUntil":"2026-11-30T06:00:00Z","packedAt":"2026-11-29T20:00:00Z"},"items":[]}""")
                    path == "/api/v1/staff/assignments" -> json(200, """[{"assignmentId":"as-1","store":{"id":"$store","name":"Tiệm A","status":"ACTIVE"},
                        "status":"INVITED","permissions":["BOX_PACK","PICKUP_HANDLE"],"assignedAt":"2026-11-29T01:00:00Z"},
                        {"assignmentId":"as-0","store":{"id":"s-0","name":"Tiệm cũ","status":"ACTIVE"},"status":"ACTIVE","permissions":[]}]""")
                    path == "/api/v1/staff/assignments/as-1/accept" -> json(200, """{"assignmentId":"as-1","store":{"id":"$store","name":"Tiệm A"},"status":"ACTIVE"}""")
                    path == "/api/v1/orders/$order/cancellation-preview" -> json(200, """{"orderId":"$order","orderStatus":"CONFIRMED",
                        "cancellableImmediately":false,"requiresReview":true,"blockedReason":null}""")
                    path == "/api/v1/orders/$order/cancellation" -> json(200, """{"orderId":"$order","orderStatus":"CONFIRMED","requests":$cancellationRequests,"refunds":[]}""")
                    path == "/api/v1/orders/$order/cancellation-requests" -> { cancellationRequests = "[${cancellation("SUBMITTED")}]"; json(201, cancellation("SUBMITTED")) }
                    path == "/api/v1/orders/$order/cancellation-requests/c-1/withdraw" -> { cancellationRequests = "[${cancellation("WITHDRAWN")}]"; json(200, cancellation("WITHDRAWN")) }
                    path == "/api/v1/admin/cancellation-requests" -> json(200, page(listOf("""{"id":"c-1","orderId":"$order","orderCode":"FR-100",
                        "customerName":"Khách A","status":"SUBMITTED","reason":"Không thể đến","requestedAt":"2026-11-29T03:10:00Z"}""",
                        """{"id":"c-0","orderId":"o-0","orderCode":"FR-099","customerName":"Khách B","status":"REJECTED","reason":"x","requestedAt":"2026-11-29T04:00:00Z"}"""), 0, 1))
                    path == "/api/v1/admin/cancellation-requests/c-1/decision" -> if (decisionCode != 200) json(decisionCode, conflict) else
                        json(200, """{"request":${cancellation("APPROVED")},"order":$orderView,"money":{"orderId":"$order","totalAmount":30000,"verifiedPaid":30000},"incidents":[]}""")
                    path == "/api/v1/admin/store-change-requests" -> json(200, page(listOf(change("PENDING")), 0, 1))
                    path == "/api/v1/admin/store-change-requests/ch-1/decision" -> if (decisionCode != 200) json(decisionCode, conflict) else json(200, change("REJECTED"))
                    path == "/api/v1/surprise-boxes" -> json(200, page(listOf("""{"batchId":"$batch","storeId":"$store","storeName":"Tiệm A","boxName":"Hộp bánh",
                        "categoryCode":"BAKERY","categoryName":"Bánh","sellingPrice":30000,"minimumValue":60000,"available":3,
                        "orderDeadline":"2026-11-30T02:00:00Z","pickupStartsAt":"2026-11-30T03:00:00Z","pickupEndsAt":"2026-11-30T05:00:00Z"}"""), 0, 1))
                    path == "/api/v1/surprise-boxes/$batch" -> json(200, """{"batchId":"$batch","boxName":"Hộp bánh","description":"Bánh mì và bánh ngọt trong ngày",
                        "categoryCode":"BAKERY","categoryName":"Bánh","sellingPrice":30000,"minimumValue":60000,"available":2,
                        "orderDeadline":"2026-11-30T02:00:00Z","pickupStartsAt":"2026-11-30T03:00:00Z","pickupEndsAt":"2026-11-30T05:00:00Z",
                        "safetyWarnings":["Có gluten","Có sữa"],"storeId":"$store","storeName":"Tiệm A","address":"1 Lê Lợi","latitude":10.7,"longitude":106.7}""")
                    path == "/api/v1/store-search" -> json(200, page(listOf("""{"id":"$store","name":"Tiệm A","address":"1 Lê Lợi","latitude":10.7,"longitude":106.7,"openOffers":1}"""), 0, 1))
                    path == "/api/v1/stores/$store" -> json(200, """{"id":"$store","name":"Tiệm A","description":"Bánh nhà làm","address":"1 Lê Lợi",
                        "latitude":10.7,"longitude":106.7,"openingHours":[${(1..7).joinToString(",") { """{"dayOfWeek":$it,"shiftNumber":1,"opensAt":"07:00:00","closesAt":"21:30:00"}""" }}]}""")
                    path == "/api/v1/financial-policies/current" -> json(200, """{"version":1}""")
                    else -> json(404, """{"code":"NOT_FOUND","message":"x","requestId":"r","timestamp":"x","fieldErrors":[]}""")
                }
            }
        }
        server.start()
    }
    @After fun stop() { server.close() }

    private val http by lazy { HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(TokenPair("t", 0, "r", 0)), SessionEvents()) }
    private fun posted(suffix: String) = requests.last { it.first.method == "POST" && it.first.url.encodedPath.endsWith(suffix) }
    private fun body(suffix: String) = Json.parseToJsonElement(posted(suffix).second).jsonObject

    @Test fun `allPages follows every page, drops rows seen twice and stops at the cap`() = runBlocking {
        val pages = listOf(listOf(1, 2), listOf(2, 3), listOf(4))
        assertEquals(listOf(1, 2, 3, 4), allPages { PageDto(pages[it], it, 2, 5, 3) })
        var calls = 0
        allPages(maxPages = 2) { calls++; PageDto(listOf(it), it, 1, 99, 99) }
        assertEquals(2, calls)
        assertEquals(emptyList<Int>(), allPages { PageDto(emptyList<Int>(), it, 1, 0, 5) })
    }

    @Test fun `admin store list reads all pages and supervision lists batches, boxes and server blocks`() = runBlocking {
        val repo = RemoteStoreSupervisionRepository(http.create(), http.create())
        assertEquals(listOf(store, "s-2"), repo.stores().map { it.accountKey })
        assertEquals(listOf("0", "1"), requests.filter { it.first.url.encodedPath == "/api/v1/admin/stores" }.map { it.first.url.queryParameter("page") })

        val detail = repo.detail(store)
        assertEquals(setOf(batch, blocked), detail.catalog.batches.map { it.id }.toSet())
        assertEquals(BatchControl.PUBLISHED, detail.catalog.batches.first { it.id == batch }.control)
        assertEquals(listOf("b-1"), detail.boxes.map { it.id })
        val block = detail.entry.store.governance.blockedBatches.getValue(blocked)
        assertEquals(StoreRestrictionAction.STOP_BATCH, block.action)
        assertTrue(block.note.contains("Thực phẩm không an toàn"))
        assertFalse(batch in detail.entry.store.governance.blockedBatches)
    }

    @Test fun `staff invitations list only INVITED rows and accepting posts to the assignment`() = runBlocking {
        val repo = RemoteStaffInvitationRepository(http.create())
        val pending = repo.pending().single()
        assertEquals("as-1", pending.id); assertEquals("Tiệm A", pending.storeName); assertTrue(pending.storeActive)
        assertEquals(Instant.parse("2026-11-29T01:00:00Z").toEpochMilli(), pending.invitedAtMillis)
        assertEquals(setOf(EmployeePermission.PREPARE_BOXES, EmployeePermission.HAND_OVER, EmployeePermission.VIEW_ORDERS), pending.permissions)
        repo.respond("as-1", accept = true)
        assertEquals("/api/v1/staff/assignments/as-1/accept", posted("/accept").first.url.encodedPath)
    }

    @Test fun `box and store details fill description, safety warnings and today's opening hours`() = runBlocking {
        val catalog = RemoteCatalogRepository(http.create())
        catalog.refresh(force = true)
        val box = catalog.getBoxes().single()
        assertEquals("Bánh", box.description); assertEquals("", box.allergens)
        val detailed = checkNotNull(catalog.detail(box.id))
        assertEquals("Bánh mì và bánh ngọt trong ngày", detailed.description)
        assertEquals("Có gluten\nCó sữa", detailed.allergens)
        assertEquals(2, detailed.remaining)
        catalog.refresh(force = true)
        assertEquals("details survive the next list refresh", "Có gluten\nCó sữa", catalog.getBoxes().single().allergens)

        val publicStore = checkNotNull(catalog.store(box.storeId))
        assertEquals("Bánh nhà làm", publicStore.description)
        assertEquals("07:00", publicStore.opensAt); assertEquals("21:30", publicStore.closesAt)
        assertEquals("" to "", RemoteCatalogRepository.todayHours(listOf(OpeningHourDto(dayOfWeek = 9)), "Asia/Ho_Chi_Minh"))
    }

    @Test fun `customer cancellation review is read, requested with an idempotency key and withdrawn`() = runBlocking {
        val gateway = RemoteCustomerOrderGateway(http.create(), RemoteCatalogRepository(http.create()))
        val before = gateway.cancellationOutlook(order)
        assertTrue(before.requiresReview); assertFalse(before.cancellableNow); assertTrue(before.canRequest)

        val requested = gateway.requestCancellation(order, "  Không thể đến nhận đúng giờ  ", "key-1")
        assertEquals("key-1", posted("/cancellation-requests").first.headers[IDEMPOTENCY_HEADER])
        assertEquals("Không thể đến nhận đúng giờ", body("/cancellation-requests")["reason"]!!.jsonPrimitive.content)
        assertEquals(CancellationRequestStatus.SUBMITTED, requested.open?.status)
        assertFalse(requested.canRequest)

        val withdrawn = gateway.withdrawCancellation(order, "c-1")
        assertNull(withdrawn.open); assertEquals(CancellationRequestStatus.WITHDRAWN, withdrawn.latest?.status)
        assertTrue(withdrawn.canRequest)
    }

    @Test fun `admin cancellation queue puts open requests first and approval sends amount, fault and key`() = runBlocking {
        val repo = RemoteAdminCancellationRepository(http.create())
        assertEquals(listOf("c-1", "c-0"), repo.list().map { it.id })
        val decided = repo.decide("c-1", CancellationDecision.APPROVE, "Khách đến muộn có lý do", 30_000, storeFault = true, key = "k-9")
        assertEquals("k-9", posted("/decision").first.headers[IDEMPOTENCY_HEADER])
        val sent = body("/decision")
        assertEquals("APPROVE", sent["decision"]!!.jsonPrimitive.content)
        assertEquals(30_000L, sent["refundAmount"]!!.jsonPrimitive.long)
        assertTrue(sent["storeFault"]!!.jsonPrimitive.boolean)
        assertEquals(CancellationRequestStatus.APPROVED, decided.request.status)
        assertEquals(30_000L, decided.request.approvedRefundAmount)

        repo.decide("c-1", CancellationDecision.REJECT, "Không đủ căn cứ", 30_000, storeFault = true, key = "k-10")
        val rejected = body("/decision")
        assertFalse("refund amount only travels with an approval", "refundAmount" in rejected)
        assertFalse(rejected["storeFault"]!!.jsonPrimitive.boolean)

        val case = decided.copy(verifiedPaid = 30_000)
        assertEquals(12_000L, approvedCancellationRefund(case, "12.000", storeFault = false))
        assertNull(approvedCancellationRefund(case, "30001", storeFault = false))
        assertNull("store fault needs a full refund", approvedCancellationRefund(case, "12000", storeFault = true))
        assertEquals(30_000L, approvedCancellationRefund(case, "30000", storeFault = true))
    }

    @Test fun `store change review maps proposals and turns a 409 into a stale decision`() = runBlocking {
        val repo = RemoteStoreChangeReviewRepository(http.create())
        val pending = repo.list().single()
        assertEquals(StoreChangeStatus.PENDING, pending.change.status)
        assertEquals("Tiệm mới", pending.change.proposed.name); assertEquals("Tiệm cũ", pending.change.current.name)
        assertEquals("Đổi biển hiệu", pending.note); assertEquals("Chủ tiệm", pending.requestedBy)

        val rejected = repo.decide("ch-1", approve = false, reason = "Tên chưa khớp giấy phép")
        assertEquals("REJECT", body("/ch-1/decision")["decision"]!!.jsonPrimitive.content)
        assertEquals(StoreChangeStatus.REJECTED, rejected.change.status)

        decisionCode = 409
        val stale = runCatching { repo.decide("ch-1", approve = true, reason = "") }.exceptionOrNull()
        assertTrue(stale is StaleStoreChangeReview)
    }
}
