package com.foodrescue.app.feature.complaint.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.ComplaintDetailDto
import com.foodrescue.app.feature.account.data.remote.RemoteComplaintReviewRepository
import com.foodrescue.app.feature.complaint.domain.*
import com.foodrescue.app.feature.order.data.remote.OrderApi
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import retrofit2.http.*
import java.util.UUID

internal interface ComplaintApi {
    @POST("api/v1/complaints/{id}/refunds/{refundId}/recipient")
    suspend fun submitRecipient(@Path("id") id: String, @Path("refundId") refundId: String, @Body body: SubmitRecipientDto):
        com.foodrescue.app.feature.account.data.remote.RefundRequestDto
    @GET("api/v1/complaints") suspend fun list(@Query("size") size: Int = 50, @Query("page") page: Int = 0): PageDto<CustomerComplaintSummaryDto>
    @GET("api/v1/complaints/{id}") suspend fun get(@Path("id") id: String): ComplaintDetailDto
    @POST("api/v1/complaints") suspend fun submit(@Header(IDEMPOTENCY_HEADER) key: String, @Body body: ComplaintSubmitDto): ComplaintDetailDto
    @POST("api/v1/complaints/{id}/supplement") suspend fun supplement(@Path("id") id: String, @Body body: ComplaintSupplementDto): ComplaintDetailDto
}
@Serializable internal data class CustomerComplaintSummaryDto(val id: String, val orderId: String, val status: String, val createdAt: String)
@Serializable internal class SubmitRecipientDto(val bank: String, val holder: String, val number: String, val expectedVersion: Long)
@Serializable internal data class ComplaintSubmitDto(val orderId: String, val type: String, val description: String, val attachmentIds: List<String> = emptyList())
@Serializable internal data class ComplaintSupplementDto(val description: String, val attachmentIds: List<String> = emptyList())

/** Confirm writes before navigating. Keep uploaded IDs and the exact POST body across a retry after an unknown outcome. */
internal class RemoteComplaintRepository(private val api: ComplaintApi, private val orderApi: OrderApi, private val uploader: FileUploading,
    private val drafts: ComplaintRepository) : ComplaintRepository {
    override val requiresConfirmation: Boolean = true
    @Volatile private var server: List<CustomerComplaint> = emptyList()
    private val writing = Mutex()
    private val refreshing = Mutex()
    private val uploads = mutableMapOf<String, String>()
    private val orders = java.util.concurrent.ConcurrentHashMap<String, ComplaintOrder>()

    override fun load(): List<CustomerComplaint> = server
    override fun loadDraft(): ComplaintDraft? = drafts.loadDraft()
    override fun saveDraft(draft: ComplaintDraft?) = drafts.saveDraft(draft)
    // A synchronous Boolean cannot acknowledge a network write. The ViewModel uses submitConfirmed.
    override fun submit(complaint: CustomerComplaint): Boolean = false

    override suspend fun refresh(): List<CustomerComplaint> = refreshing.withLock {
        val result = mutableListOf<CustomerComplaint>()
        var page = 0
        do {
            val next = apiCall { api.list(page = page) }
            result += next.content.map {
                val complaint = apiCall { api.get(it.id) }
                map(complaint, loadOrder(complaint.orderId))
            }
            page++
        } while (!next.isLast)
        server = result.distinctBy { it.id }.sortedByDescending { it.createdAtMillis }
        server
    }

    override suspend fun submitConfirmed(complaint: CustomerComplaint): CustomerComplaint = writing.withLock {
        orders[complaint.order.id] = complaint.order
        val body = ComplaintSubmitDto(complaint.order.id,
            RemoteComplaintReviewRepository.typeOf(complaint.reason), complaint.description.trim(), upload(complaint.evidence))
        // Same draft + same payload reuses a key. An explicit content edit is a new intent.
        val key = UUID.nameUUIDFromBytes("${complaint.id}:$body".toByteArray()).toString()
        val result = map(apiCall { api.submit(key, body) }, complaint.order)
        remember(result)
    }

    override suspend fun supplement(id: String, description: String, evidence: List<ComplaintEvidence>): CustomerComplaint = writing.withLock {
        // No Idempotency-Key here: inspect the status after an unknown response, never blindly replay the POST.
        val current = apiCall { api.get(id) }
        val order = loadOrder(current.orderId)
        if (current.status != "AWAITING_EVIDENCE") return@withLock remember(map(current, order))
        remember(map(apiCall { api.supplement(id, ComplaintSupplementDto(description.trim(), upload(evidence))) }, order))
    }

    private suspend fun upload(evidence: List<ComplaintEvidence>): List<String> = evidence.map {
        uploads[it.id] ?: uploader.upload(it.previewUri, it.name).id.also { file -> uploads[it.id] = file }
    }

    override suspend fun submitRecipient(complaintId: String, requestId: String, version: Long, account: RefundAccountInput) =
        writing.withLock {
            apiCall { api.submitRecipient(complaintId, requestId, SubmitRecipientDto(account.bank, account.holder, account.number, version)) }
            val updated = apiCall { api.get(complaintId) }
            remember(map(updated, loadOrder(updated.orderId)))
        }

    private fun remember(item: CustomerComplaint): CustomerComplaint {
        server = (server.filterNot { it.id == item.id } + item).sortedByDescending { it.createdAtMillis }
        return item
    }

    private suspend fun loadOrder(id: String): ComplaintOrder {
        orders[id]?.let { return it }
        val order = apiCall { orderApi.get(id) }
        val snapshot = ComplaintOrder(order.id, order.orderCode, order.storeName, "Surprise Box",
            order.quantity, order.totalAmount, parseInstantMillisOrNull(order.acceptedAt) ?: 0)
        return orders.putIfAbsent(id, snapshot) ?: snapshot
    }

    private fun map(c: ComplaintDetailDto, order: ComplaintOrder): CustomerComplaint {
        val created = parseInstantMillisOrNull(c.createdAt) ?: 0
        val status = when (c.status) {
            "OPEN" -> ComplaintStatus.PENDING
            "INVESTIGATING", "AWAITING_EVIDENCE" -> ComplaintStatus.IN_REVIEW
            else -> if (c.outcome == "REJECTED") ComplaintStatus.REJECTED else ComplaintStatus.RESOLVED
        }
        return CustomerComplaint(c.id, order,
            RemoteComplaintReviewRepository.reasonOf(c.type), c.description, emptyList(), status, created,
            maxOf(created, parseInstantMillisOrNull(c.resolvedAt) ?: 0, parseInstantMillisOrNull(c.closedAt) ?: 0),
            c.decision ?: c.requestedInfoNote,
            server = ComplaintServerFacts(c.status, c.outcome, c.approvedRefundAmount ?: 0,
                c.refundRequests.sumOf { it.refundedAmount }, c.attachmentFileIds, c.responsibility,
                c.refundRequests.mapNotNull { r ->
                    val destination = if (r.status == "FULFILLED") "RECORDED" else r.recipientStatus ?: return@mapNotNull null
                    ComplaintRefundDestination(r.id, r.approvedAmount ?: r.requestedAmount, destination,
                        r.paymentReference, r.recipientLastFour, r.recipientNote, r.version)
                }))
    }
}
