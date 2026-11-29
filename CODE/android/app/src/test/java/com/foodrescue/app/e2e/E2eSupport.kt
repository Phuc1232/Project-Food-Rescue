package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.auth.data.remote.RemoteAuthRepository
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.order.domain.canHandOverFor
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Helpers for the opt-in live-backend tests (FOODRESCUE_E2E_BASE_URL). */
internal object E2e {
    val baseUrl: String? = System.getenv("FOODRESCUE_E2E_BASE_URL")
    val setup: JsonObject? = System.getenv("FOODRESCUE_E2E_SETUP")?.let { Json.parseToJsonElement(java.io.File(it).readText()).jsonObject }
    fun s(key: String) = setup!![key]!!.jsonPrimitive.content
    private val plain = OkHttpClient()

    class Account(val tokens: InMemoryTokenStore, val http: HttpClientFactory, val session: AccountSession) {
        val token: String get() = tokens.read()!!.accessToken
    }

    suspend fun login(email: String): Account {
        val tokens = InMemoryTokenStore()
        val http = HttpClientFactory(ApiConfig(baseUrl!!), tokens, SessionEvents())
        val session = RemoteAuthRepository(http.create(), http.create(), tokens).login(email, s("password"))
        return Account(tokens, http, session)
    }

    fun raw(method: String, path: String, token: String?, body: JsonElement? = null, headers: Map<String, String> = emptyMap()): Pair<Int, JsonElement?> {
        val builder = Request.Builder().url(baseUrl!! + path.removePrefix("/"))
        token?.let { builder.header("Authorization", "Bearer $it") }
        headers.forEach { (k, v) -> builder.header(k, v) }
        builder.method(method, body?.toString()?.toRequestBody("application/json".toMediaType())
            ?: if (method == "GET") null else "".toRequestBody(null))
        return plain.newCall(builder.build()).execute().use { r ->
            val text = r.body.string(); r.code to text.takeIf { it.isNotBlank() }?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
        }
    }

    /** JVM stand-in for [FileUploader] (no ContentResolver): uploads a tiny valid PDF through the real FileApi. */
    class PdfUploader(private val api: FileApi) : FileUploading {
        var count = 0; private set
        override suspend fun upload(uri: String, fallbackName: String): StoredFileDto {
            count++
            val pdf = ("%PDF-1.4\n" + "0".repeat(200) + "\n%%EOF\n").toByteArray()
            return apiCall { api.upload(MultipartBody.Part.createFormData("file", "$fallbackName.pdf", pdf.toRequestBody("application/pdf".toMediaType()))) }
        }
    }

    /** A valid 1x1 PNG fixture for protected covers and complaint image evidence. */
    class ImageUploader(private val api: FileApi) : FileUploading {
        var count = 0; private set
        val bytes: ByteArray = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+j1xoAAAAASUVORK5CYII=")
        override suspend fun upload(uri: String, fallbackName: String): StoredFileDto {
            count++
            return apiCall { api.upload(MultipartBody.Part.createFormData("file", "$fallbackName.png", bytes.toRequestBody("image/png".toMediaType()))) }
        }
    }

    fun sql(query: String): String = ProcessBuilder("docker", "exec", "fr-fe-e2e-db", "psql", "-U", "e2e", "-d", "foodrescue_e2e", "-tAc", query)
        .redirectErrorStream(true).start().let { p -> p.inputStream.bufferedReader().readText().also { check(p.waitFor() == 0) { it } } }.trim()

    /** Moves an order (and its batch) pickup window; test database only (order terms are trigger-protected). */
    fun shiftPickup(orderId: String, startOffsetMinutes: Int, endOffsetMinutes: Int) = sql("""
        begin; alter table customer_order disable trigger user; alter table sale_batch disable trigger user;
        update sale_batch set order_deadline = now() + interval '$startOffsetMinutes minutes' - interval '1 minute',
          pickup_starts_at = now() + interval '$startOffsetMinutes minutes', pickup_ends_at = now() + interval '$endOffsetMinutes minutes'
          where id = (select sale_batch_id from customer_order where id = '$orderId');
        update customer_order set pickup_starts_at = now() + interval '$startOffsetMinutes minutes', pickup_ends_at = now() + interval '$endOffsetMinutes minutes',
          accepted_at = now() + interval '$startOffsetMinutes minutes' - interval '20 minutes',
          hold_expires_at = now() + interval '$startOffsetMinutes minutes' - interval '19 minutes' where id = '$orderId';
        alter table customer_order enable trigger user; alter table sale_batch enable trigger user; commit;""")

    /** Places and pays an order as [customer] (FAKE gateway webhook); returns order id. */
    fun placeAndPay(customer: Account, batchId: String, policyVersion: Long): String {
        val (code, order) = raw("POST", "api/v1/orders", customer.token, buildJsonObject {
            put("batchId", batchId); put("quantity", 1); put("acceptedPolicyVersion", policyVersion) },
            mapOf(IDEMPOTENCY_HEADER to java.util.UUID.randomUUID().toString()))
        check(code == 201) { "place $code $order" }
        val orderId = order!!.jsonObject["id"]!!.jsonPrimitive.content
        val (_, pay) = raw("POST", "api/v1/orders/$orderId/payment", customer.token)
        val p = pay!!.jsonObject
        val (hook, _) = raw("POST", "api/v1/payments/webhooks/payos", null, Json.parseToJsonElement(
            signedWebhook(p["providerOrderCode"]!!.jsonPrimitive.long, p["amount"]!!.jsonPrimitive.long)))
        check(hook == 200)
        return orderId
    }

    /**
     * Staff packs a box, owner publishes the batch, [customer] pays, staff hands over with the customer's code (RemoteStaffE2ETest flow).
     * Returns the COMPLETED order id. Needs a setup from setup_staff.py.
     */
    suspend fun completedOrder(staff: Account, owner: Account, customer: Account, store: String, batchId: String): String {
        val api = staff.http.create<com.foodrescue.app.feature.staff.data.remote.StoreOpsApi>()
        val context = com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext(api) { staff.session }
        val packing = com.foodrescue.app.feature.staff.data.remote.RemoteStaffPackingRepository(api, context)
        val workspace = packing.load()
        val item = workspace.menu.first(); val batch = workspace.batches.single { it.id == batchId }
        packing.complete(com.foodrescue.app.feature.surprisebox.domain.PackingDraft(java.util.UUID.randomUUID().toString(), batchId,
            listOf(com.foodrescue.app.feature.surprisebox.domain.PackingSelection(item.id, "3", item.price,
                com.foodrescue.app.feature.menu.domain.MenuUnit.PORTION, item.updatedAtMillis)),
            batch.pickupEnd + 86_400_000, com.foodrescue.app.feature.surprisebox.domain.BoxStorage.CHILLED, true, true, true))
        raw("POST", "api/v1/stores/$store/sale-batches/$batchId/status", owner.token, buildJsonObject { put("action", "PUBLISH") })
        val policy = raw("GET", "api/v1/financial-policies/current", customer.token).second!!.jsonObject["version"]!!.jsonPrimitive.long
        val orderId = placeAndPay(customer, batchId, policy)
        val code = raw("GET", "api/v1/orders/$orderId/pickup-code", customer.token).second!!.jsonObject["code"]!!.jsonPrimitive.content
        shiftPickup(orderId, -5, 60)
        val handover = com.foodrescue.app.feature.staff.data.remote.RemoteStaffHandoverRepository(api, context)
        val desk = handover.load()
        val order = desk.orders.single { it.id == orderId }
        val boxes = desk.boxes.filter { it.canHandOverFor(order, System.currentTimeMillis()) }.map { it.id }
        handover.complete(com.foodrescue.app.feature.order.domain.HandoverDraft(java.util.UUID.randomUUID().toString(), orderId, code, boxes))
        check(raw("GET", "api/v1/orders/$orderId", customer.token).second!!.jsonObject["status"]!!.jsonPrimitive.content == "COMPLETED")
        return orderId
    }

    fun signedWebhook(orderCode: Long, amount: Long): String {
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
}
