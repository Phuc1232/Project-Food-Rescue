package com.foodrescue.app.feature.order.remote

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.order.presentation.BookingViewModel
import com.foodrescue.app.feature.payment.domain.PaymentResult
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.surprisebox.domain.BoxCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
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

@OptIn(ExperimentalCoroutinesApi::class)
class RemoteCustomerFlowTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val now = Instant.parse("2026-11-29T08:00:00Z").toEpochMilli()
    private var orderStatus = "PENDING_PAYMENT"
    @Volatile private var paymentStatus = "READY"
    private var placeStatus = 201
    private var coordinateFields = ""
    private val batch = "0b6d7a0e-1111-4c1b-9a51-000000000001"
    private val store = "5a1c3f00-2222-4c1b-9a51-000000000002"
    private val order = "9e9e9e9e-3333-4c1b-9a51-000000000003"

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()
    private fun orderView() = """{"id":"$order","orderCode":"FR123456","status":"$orderStatus","storeId":"$store","storeName":"Tiệm An","batchId":"$batch",
        "quantity":2,"unitPrice":50000,"totalAmount":100000,"minimumValuePerBox":120000,"currency":"VND","safetyWarnings":"Có sữa",
        "pickupAddress":"1 Lê Lợi",${coordinateFields}"pickupStartsAt":"2026-11-29T11:00:00Z","pickupEndsAt":"2026-11-29T12:00:00Z",
        "holdExpiresAt":"2026-11-29T08:10:00Z","acceptedAt":"2026-11-29T08:00:00Z",
        "policy":{"version":3,"noShowRetentionRate":0.5,"noShowRetentionAmount":50000,"disputeWindowHours":48,"cancellationTerms":"","refundTerms":""},
        "statusReason":null,"statusChangedAt":"2026-11-29T08:02:00Z"}"""

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) { check(System.currentTimeMillis() < deadline) { "timeout: $what" }; Thread.sleep(10) }
    }

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val path = request.url.encodedPath
                return when {
                    path == "/api/v1/surprise-boxes" -> json(200, """{"content":[{"batchId":"$batch","storeId":"$store","storeName":"Tiệm An","boxName":"Hộp bánh",
                        "categoryCode":"NOODLE_SOUP","categoryName":"Bún, phở, mì","sellingPrice":50000.00,"minimumValue":120000,"available":4,
                        "orderDeadline":"2026-11-29T10:30:00Z","pickupStartsAt":"2026-11-29T11:00:00Z","pickupEndsAt":"2026-11-29T12:00:00Z",
                        "distanceKm":1.25,"hasCover":false}],"page":0,"size":100,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/store-map" -> json(200, """[{"id":"$store","name":"Tiệm An","latitude":10.77,"longitude":106.7,"hasOpenOffers":true}]""")
                    path == "/api/v1/store-search" -> json(200, """{"content":[{"id":"$store","name":"Tiệm An","address":"1 Lê Lợi","latitude":10.77,"longitude":106.7,
                        "distanceKm":null,"openOffers":1,"directionsUrl":"x"}],"page":0,"size":100,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/financial-policies/current" -> json(200, """{"id":"p","version":3,"state":"ACTIVE","effectiveFrom":"2026-01-01T00:00:00Z",
                        "commissionRate":0.10,"noShowRetentionRate":0.5,"disputeWindowHours":48,"cancellationTerms":"","refundTerms":"","rounding":"HALF_UP","createdAt":"2026-01-01T00:00:00Z"}""")
                    path == "/api/v1/orders/preview" -> json(200, """{"batchId":"$batch","quantity":2,"available":4,"unitPrice":50000,"totalAmount":100000,"minimumValuePerBox":120000,"pickupAddress":"1 Lê Lợi","pickupStartsAt":"2026-11-29T11:00:00Z","pickupEndsAt":"2026-11-29T12:00:00Z","holdMinutes":10,"safetyWarnings":["Có sữa"],"policy":{"version":3,"cancellationTerms":"Điều khoản hủy","refundTerms":"Điều khoản hoàn"}}""")
                    path == "/api/v1/orders/$order/cancellation-preview" -> json(200, """{"orderId":"$order","orderStatus":"CONFIRMED","requiresReview":true}""")
                    path == "/api/v1/orders/$order/cancellation" -> json(200, """{"orderId":"$order","orderStatus":"CONFIRMED","requests":[]}""")
                    path == "/api/v1/orders/$order/cancellation-requests" -> json(200, """{"id":"request","orderId":"$order","status":"SUBMITTED","requestedAt":"2026-11-29T08:00:00Z"}""")
                    path == "/api/v1/orders" && request.method == "POST" ->
                        if (placeStatus == 201) json(201, orderView()) else json(placeStatus, """{"code":"INSUFFICIENT_STOCK","message":"Hết hộp","requestId":"r-7","timestamp":"x","fieldErrors":[]}""")
                    path == "/api/v1/orders" -> json(200, """{"content":[{"id":"$order","orderCode":"FR123456","status":"$orderStatus","storeId":"$store","storeName":"Tiệm An","quantity":2,"totalAmount":100000,
                        "pickupStartsAt":"2026-11-29T11:00:00Z","pickupEndsAt":"2026-11-29T12:00:00Z","acceptedAt":"2026-11-29T08:00:00Z","holdExpiresAt":"2026-11-29T08:10:00Z"}],
                        "page":0,"size":20,"totalElements":1,"totalPages":1}""")
                    path == "/api/v1/orders/$order" -> json(200, orderView())
                    path == "/api/v1/orders/$order/payment" -> json(if (request.method == "POST") 201 else 200,
                        """{"id":"pay","orderId":"$order","orderCode":"FR123456","provider":"FAKE","status":"$paymentStatus","amount":100000,"currency":"VND",
                        "checkoutUrl":"https://pay.example/c","qrCode":"00020101021238570010A000000727","transferDescription":"FR FR123456",
                        "expiresAt":"2026-11-29T08:10:00Z","orderStatus":"PENDING_PAYMENT"}""")
                    path == "/api/v1/orders/$order/refunds" -> json(200, "[]")
                    path == "/api/v1/orders/$order/money" -> json(200, """{"orderId":"$order","totalAmount":100000,"verifiedPaid":100000,"remainingToPay":0,"refunded":0,"refundInProgress":0,"currency":"VND"}""")
                    path == "/api/v1/orders/$order/pickup-code" -> json(200, """{"orderId":"$order","orderCode":"FR123456","orderStatus":"CONFIRMED","code":"482913","usable":true}""")
                    else -> json(404, """{"code":"NOT_FOUND","message":"x","requestId":"r","timestamp":"x","fieldErrors":[]}""")
                }
            }
        }
        server.start()
    }
    @After fun stop() { server.close(); Dispatchers.resetMain() }

    private fun stack(files: FileUploading? = null): Pair<RemoteCatalogRepository, RemoteCustomerOrderGateway> {
        val http = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(TokenPair("t", 0, "r", 0)), SessionEvents())
        val catalog = RemoteCatalogRepository(http.create(), clock = { now })
        return catalog to RemoteCustomerOrderGateway(http.create(), catalog, files)
    }

    @Test fun `paid order directions survive empty catalog and never adopt a newer store pin`() = runBlocking {
        orderStatus = "CONFIRMED"
        val (catalog, gateway) = stack()
        coordinateFields = """"pickupLatitude":10.78,"pickupLongitude":106.75,"""
        val orderPin = gateway.refresh(order).boxSnapshot!!.location!!
        assertEquals(10.78, orderPin.latitude, 0.0)
        assertEquals(106.75, orderPin.longitude, 0.0)
        assertEquals("1 Lê Lợi", orderPin.address)

        catalog.refresh(force = true)
        assertNotEquals(orderPin, catalog.getBoxes().single().location)
        for (fields in listOf("", """"pickupLatitude":10.78,""", """"pickupLatitude":99,"pickupLongitude":106.75,""")) {
            coordinateFields = fields
            val historical = gateway.refresh(order)
            assertNull(historical.boxSnapshot!!.location)
            assertEquals("1 Lê Lợi", historical.pickupAddress)
        }
    }

    @Test fun `preview reads authoritative price pickup and policy before a hold exists`() = runBlocking {
        val (catalog, orders) = stack()
        catalog.refresh(force = true)
        val preview = requireNotNull(orders.preview(catalog.getBoxes().single(), 2))
        assertEquals(100000L, preview.total)
        assertEquals(3L, preview.terms.version)
        assertEquals("Điều khoản hủy", preview.terms.cancellationTerms)
        assertEquals("Có sữa", preview.safetyWarnings)
        assertFalse(requests.any { it.url.encodedPath == "/api/v1/orders" && it.method == "POST" })
    }

    @Test fun `cancellation retries reuse uploaded evidence and submit its file id`() = runBlocking {
        var uploads = 0
        val files = object : FileUploading {
            override suspend fun upload(uri: String, fallbackName: String): StoredFileDto { uploads++; return StoredFileDto("evidence-file") }
        }
        val (_, orders) = stack(files)
        repeat(2) { orders.requestCancellationWithEvidence(order, "Không thể nhận hộp", "stable-key", listOf("content://evidence")) }
        assertEquals(1, uploads)
        val posts = requests.filter { it.url.encodedPath.endsWith("/cancellation-requests") }
        assertEquals(2, posts.size)
        assertTrue(posts.all { it.body!!.utf8().contains("evidence-file") })
        assertTrue(posts.all { it.headers[IDEMPOTENCY_HEADER] == "stable-key" })
    }

    @Test fun `search forwards criteria and map loads stores in camera bounds`() = runBlocking {
        val (catalog, _) = stack()
        catalog.search(com.foodrescue.app.feature.discovery.domain.CatalogSearch("bánh", com.foodrescue.app.core.common.GeoPoint(10.77, 106.7),
            com.foodrescue.app.feature.discovery.domain.DiscoveryFilters(category = BoxCategory.BAKERY,
                price = com.foodrescue.app.feature.discovery.domain.PriceRange(10000, 100000), sort = com.foodrescue.app.feature.discovery.domain.CatalogSort.PRICE)))
        val offers = requests.filter { it.url.encodedPath == "/api/v1/surprise-boxes" }
        assertEquals(setOf("BAKERY", "DESSERT"), offers.map { it.url.queryParameter("categoryCode") }.toSet())
        assertTrue(offers.all { it.url.queryParameter("q") == "bánh" && it.url.queryParameter("sort") == "price" && it.url.queryParameter("minPrice") == "10000" })
        val pins = catalog.mapStores(com.foodrescue.app.feature.discovery.domain.StoreMapBounds(10.7, 10.8, 106.6, 106.8))
        assertEquals("Tiệm An", pins.single().name)
        assertEquals("10.7", requests.last().url.queryParameter("minLat"))
    }

    @Test fun `server offers map to catalogue boxes with stable ids, location and policy terms`() = runBlocking {
        val (catalog, _) = stack()
        catalog.refresh(force = true)
        val box = catalog.getBoxes().single()
        assertEquals(stableIntId(batch), box.id); assertEquals(batch, box.batchId); assertEquals(batch, catalog.batchIdOf(box.id))
        assertEquals(50_000, box.price); assertEquals(4, box.remaining); assertEquals(1250, box.distanceMeters)
        assertEquals(BoxCategory.MEALS, box.category); assertEquals("18:00–19:00", box.pickup); assertEquals(18, box.pickupStartHour)
        assertEquals("1 Lê Lợi", box.location!!.address); assertEquals(3L, catalog.at(now).version); assertEquals(1000, catalog.at(now).commissionBps)
        assertEquals(5000, catalog.at(now).noShowRefundBps); assertEquals("TP. Hồ Chí Minh", catalog.defaultDistrict)
        assertEquals("Tiệm An", catalog.getStores().single().name)
    }

    @Test fun `booking places the order with policy version and idempotency key, then payment and confirmation come from the server`() = runBlocking {
        val (catalog, gateway) = stack(); catalog.refresh(force = true)
        val vm = BookingViewModel(SavedStateHandle(), catalog, { PaymentResult.UNAVAILABLE }, null, policies = catalog, clock = { now }, remote = gateway)
        val box = catalog.getBoxes().single()
        vm.prepare(box.id); vm.changeQuantity(+1); vm.acceptPolicy(true)
        vm.confirm()
        waitFor("order placed") { vm.pendingOpen != null && !vm.busy }
        assertEquals("reservation:$order", vm.pendingOpen); vm.consumePendingOpen()
        val place = requests.first { it.method == "POST" && it.url.encodedPath == "/api/v1/orders" }
        assertNotNull(place.headers[IDEMPOTENCY_HEADER])
        assertEquals("""{"batchId":"$batch","quantity":2,"acceptedPolicyVersion":3}""", place.body!!.utf8())
        val held = vm.state.reservations.single()
        assertEquals(OrderStatus.WAITING_PAYMENT, held.statusAt(now)); assertEquals("FR123456", held.reference); assertNull(held.pickupCode(now))

        assertFalse(vm.openPayment(order))
        waitFor("payment requested") { vm.pendingOpen != null && !vm.busy }
        assertEquals("payment:$order", vm.pendingOpen)
        val payment = vm.state.reservations.single().payment!!
        assertEquals(PaymentStatus.READY, payment.status); assertEquals(100_000L, payment.amount)
        assertEquals("00020101021238570010A000000727", payment.qrPayload); assertEquals("https://pay.example/c", payment.checkoutUrl)

        vm.checkPayment(order)
        Thread.sleep(300)
        assertEquals("still pending on the server → keeps verifying, never assumes success",
            PaymentStatus.PROCESSING, vm.state.reservations.single().payment!!.status)
        orderStatus = "CONFIRMED"
        vm.checkPayment(order)
        waitFor("confirmed") { vm.state.reservations.single().serverStatus == "CONFIRMED" }
        val paid = vm.state.reservations.single()
        assertEquals(OrderStatus.WAITING_PICKUP, paid.statusAt(now)); assertEquals("482913", paid.pickupCode(now))
    }

    @Test fun `accepted preview survives refreshing catalogue metadata before placement`() = runBlocking {
        val (catalog, gateway) = stack(); catalog.refresh(force = true)
        val vm = BookingViewModel(SavedStateHandle(), catalog, { PaymentResult.UNAVAILABLE }, null, policies = catalog, clock = { now }, remote = gateway)
        vm.prepare(catalog.getBoxes().single().id); vm.changeQuantity(+1); vm.loadPreview()
        waitFor("preview ready") { vm.state.preview != null && !vm.state.previewLoading }
        vm.acceptPolicy(true)
        assertTrue(vm.state.canConfirm)
        vm.confirm()
        waitFor("preview accepted order placed") { vm.pendingOpen != null && !vm.busy }
        assertEquals("reservation:$order", vm.pendingOpen)
    }

    @Test fun `checking a disputed code reads status until admin releases it`() = runBlocking {
        paymentStatus = "UNDER_REVIEW"
        val (catalog, gateway) = stack()
        val vm = BookingViewModel(SavedStateHandle(), catalog, { PaymentResult.UNAVAILABLE }, remote = gateway, clock = { now })
        vm.restoreHistory()
        waitFor("disputed payment") { vm.state.reservations.firstOrNull()?.payment?.linkCheck != null }
        fun payment() = vm.state.reservations.single().payment!!
        fun creations() = requests.count { it.method == "POST" && it.url.encodedPath.endsWith("/payment") }
        assertNull(payment().qrPayload)
        assertNull(payment().checkoutUrl)
        vm.checkPayment(order)
        waitFor("review checked") { !vm.busy }
        assertEquals(0, creations())
        paymentStatus = "FAILED"
        vm.checkPayment(order)
        waitFor("admin decision received") { !vm.busy && payment().status == PaymentStatus.FAILED }
        assertEquals(0, creations())
        paymentStatus = "READY"
        vm.checkPayment(order)
        waitFor("replacement available") { !vm.busy && payment().status == PaymentStatus.READY }
        assertEquals(1, creations())
        assertNotNull(payment().qrPayload)
    }

    @Test fun `sold out conflict shows the server message and a new intent gets a new key`() = runBlocking {
        val (catalog, gateway) = stack(); catalog.refresh(force = true)
        placeStatus = 409
        val saved = SavedStateHandle()
        val vm = BookingViewModel(saved, catalog, { PaymentResult.UNAVAILABLE }, null, policies = catalog, clock = { now }, remote = gateway)
        vm.prepare(catalog.getBoxes().single().id); vm.acceptPolicy(true); vm.confirm()
        waitFor("conflict handled") { vm.notice != null && !vm.busy }
        assertEquals(BookingIssue.SOLD_OUT, vm.state.issue); assertTrue(vm.notice!!.contains("r-7"))
        assertNull(saved.get<String>("booking.idempotency.v1"))
        assertTrue(vm.state.reservations.isEmpty())
    }

    @Test fun `order history is read from the server`() = runBlocking {
        orderStatus = "COMPLETED"
        val (catalog, gateway) = stack(); catalog.refresh(force = true)
        val orders = gateway.orders()
        assertEquals(OrderStatus.COLLECTED, orders.single().statusAt(now)); assertEquals(100_000L, orders.single().total)
    }
}
