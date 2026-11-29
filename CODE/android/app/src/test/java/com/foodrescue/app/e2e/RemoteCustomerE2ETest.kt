package com.foodrescue.app.e2e

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.OrderStatus
import com.foodrescue.app.feature.order.domain.statusAt
import com.foodrescue.app.feature.order.domain.pickupCode
import com.foodrescue.app.feature.order.presentation.BookingViewModel
import com.foodrescue.app.feature.payment.domain.PaymentResult
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Tầng 3 (JVM): customer journey with the real Android ViewModel/repositories against a running backend that uses
 * the FAKE payment gateway. Opt-in: FOODRESCUE_E2E_BASE_URL, FOODRESCUE_E2E_CUSTOMER_EMAIL, FOODRESCUE_E2E_PASSWORD,
 * FOODRESCUE_E2E_BATCH_ID (seeded offer with >= 2 boxes).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteCustomerE2ETest {
    private val env = System.getenv()
    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) { check(System.currentTimeMillis() < deadline) { "timeout: $what" }; Thread.sleep(50) }
    }
    @After fun tearDown() = Dispatchers.resetMain()

    /** payOS webhook signature as the FAKE gateway checks it: sorted data keys, k=v&…, null → "", HMAC-SHA256 hex. */
    private fun signedWebhook(orderCode: Long, amount: Long): String {
        val data = linkedMapOf<String, JsonPrimitive>("orderCode" to JsonPrimitive(orderCode), "amount" to JsonPrimitive(amount),
            "description" to JsonPrimitive("FR$orderCode"), "accountNumber" to JsonPrimitive("12345678"), "reference" to JsonPrimitive("FT" + System.nanoTime()),
            "transactionDateTime" to JsonPrimitive("2026-11-29 10:00:00"), "currency" to JsonPrimitive("VND"), "paymentLinkId" to JsonNull,
            "code" to JsonPrimitive("00"), "desc" to JsonPrimitive("Thành công"), "counterAccountBankId" to JsonPrimitive(""),
            "counterAccountBankName" to JsonPrimitive(""), "counterAccountName" to JsonPrimitive(""), "counterAccountNumber" to JsonPrimitive(""),
            "virtualAccountName" to JsonPrimitive(""), "virtualAccountNumber" to JsonPrimitive(""))
        val canonical = data.toSortedMap().entries.joinToString("&") { (k, v) -> "$k=" + (if (v is JsonNull) "" else v.content) }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec("fake-checksum-key-for-tests-and-dev-only".toByteArray(), "HmacSHA256")) }
        val signature = mac.doFinal(canonical.toByteArray()).joinToString("") { "%02x".format(it) }
        return buildJsonObject { put("code", "00"); put("desc", "success"); put("success", true); put("data", JsonObject(data)); put("signature", signature) }.toString()
    }

    @Test fun `search, book, pay by QR, get pickup code and release a second hold`() = runBlocking {
        val base = env["FOODRESCUE_E2E_BASE_URL"]; val batch = env["FOODRESCUE_E2E_BATCH_ID"]
        assumeTrue("set FOODRESCUE_E2E_* to run", !base.isNullOrBlank() && !batch.isNullOrBlank())
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val tokens = InMemoryTokenStore()
        val http = HttpClientFactory(ApiConfig(base!!), tokens, SessionEvents())
        RemoteAuthRepository(http.create(), http.create(), tokens).login(env["FOODRESCUE_E2E_CUSTOMER_EMAIL"]!!, env["FOODRESCUE_E2E_PASSWORD"]!!)
        val catalog = RemoteCatalogRepository(http.create())
        catalog.refresh(force = true)
        val box = catalog.getBoxes().first { it.batchId == batch }
        assertTrue(box.remaining >= 2); assertTrue(catalog.at(0).version >= 1)
        val vm = BookingViewModel(SavedStateHandle(), catalog, { PaymentResult.UNAVAILABLE }, null, policies = catalog,
            remote = RemoteCustomerOrderGateway(http.create(), catalog))

        vm.prepare(box.id); vm.acceptPolicy(true); vm.confirm()
        waitFor("order placed") { vm.pendingOpen != null && !vm.busy }
        assertNull(vm.notice)
        val orderId = vm.pendingOpen!!.substringAfter(':'); vm.consumePendingOpen()
        assertEquals(OrderStatus.WAITING_PAYMENT, vm.state.reservations.first { it.id == orderId }.statusAt(System.currentTimeMillis()))

        vm.openPayment(orderId)
        waitFor("payment request") { vm.pendingOpen == "payment:$orderId" }
        val qr = vm.state.reservations.first { it.id == orderId }.payment!!
        assertEquals(PaymentStatus.READY, qr.status); assertNotNull(qr.qrPayload); assertEquals(box.price.toLong(), qr.amount)

        val plain = OkHttpClient()
        val paymentJson = plain.newCall(Request.Builder().url("${base}api/v1/orders/$orderId/payment")
            .header("Authorization", "Bearer " + tokens.read()!!.accessToken).build()).execute().use { it.body.string() }
        val providerCode = Json.parseToJsonElement(paymentJson).jsonObject["providerOrderCode"]!!.jsonPrimitive.long
        val hook = plain.newCall(Request.Builder().url("${base}api/v1/payments/webhooks/payos")
            .post(signedWebhook(providerCode, qr.amount).toRequestBody("application/json".toMediaType())).build()).execute()
        assertEquals(200, hook.code); hook.close()

        vm.checkPayment(orderId)
        waitFor("payment confirmed") { vm.state.reservations.first { it.id == orderId }.serverStatus == "CONFIRMED" }
        val paid = vm.state.reservations.first { it.id == orderId }
        assertEquals(OrderStatus.WAITING_PICKUP, paid.statusAt(System.currentTimeMillis()))
        assertNotNull("server pickup code", paid.pickupCode(System.currentTimeMillis()))

        vm.prepare(box.id, reset = true); vm.acceptPolicy(true); vm.confirm()
        waitFor("second order") { vm.pendingOpen != null && !vm.busy }
        val second = vm.pendingOpen!!.substringAfter(':'); vm.consumePendingOpen()
        vm.release(second)
        waitFor("hold released") { vm.state.reservations.first { it.id == second }.serverStatus == "CANCELLED" }
        assertEquals(OrderStatus.CANCELLED, vm.state.reservations.first { it.id == second }.statusAt(System.currentTimeMillis()))

        vm.restoreHistory()
        waitFor("history") { vm.state.reservations.count { it.id == orderId || it.id == second } == 2 }
    }
}
