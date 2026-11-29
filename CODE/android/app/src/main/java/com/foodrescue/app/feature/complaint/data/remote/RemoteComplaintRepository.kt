package com.foodrescue.app.feature.complaint.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.data.remote.ComplaintDetailDto
import com.foodrescue.app.feature.account.data.remote.RemoteComplaintReviewRepository
import com.foodrescue.app.feature.complaint.domain.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import retrofit2.http.*
import java.util.UUID

internal interface ComplaintApi {
    @GET("api/v1/complaints") suspend fun list(@Query("size") size: Int = 50): PageDto<CustomerComplaintSummaryDto>
    @GET("api/v1/complaints/{id}") suspend fun get(@Path("id") id: String): ComplaintDetailDto
    @POST("api/v1/complaints") suspend fun submit(@Header(IDEMPOTENCY_HEADER) key: String, @Body body: ComplaintSubmitDto): ComplaintDetailDto
}
@Serializable internal data class CustomerComplaintSummaryDto(val id: String, val orderId: String, val status: String, val createdAt: String)
@Serializable internal data class ComplaintSubmitDto(val orderId: String, val type: String, val description: String, val attachmentIds: List<String> = emptyList())

/**
 * T8.1 customer complaints. The screens use a synchronous repository, so the server list is cached and refreshed in the
 * background; a new complaint is shown at once and sent with an Idempotency-Key derived from its id (retries are safe).
 */
internal class RemoteComplaintRepository(
    private val api: ComplaintApi,
    private val uploader: FileUploading,
    private val drafts: ComplaintRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
) : ComplaintRepository {
    @Volatile private var server: List<CustomerComplaint> = emptyList()
    private val pending = java.util.concurrent.ConcurrentHashMap<String, CustomerComplaint>()
    @Volatile private var loadedAt = 0L
    @Volatile private var refreshing = false

    override fun load(): List<CustomerComplaint> {
        if (!refreshing && clock() - loadedAt > REFRESH_MILLIS) refresh()
        val sent = server.map { it.order.id }.toSet()
        return (pending.values.filter { it.order.id !in sent } + server).sortedByDescending { it.createdAtMillis }
    }
    override fun loadDraft(): ComplaintDraft? = drafts.loadDraft()
    override fun saveDraft(draft: ComplaintDraft?) = drafts.saveDraft(draft)

    override fun submit(complaint: CustomerComplaint): Boolean {
        pending[complaint.id] = complaint.copy(response = "Đang gửi khiếu nại…")
        send(complaint)
        return true
    }

    private fun send(complaint: CustomerComplaint): kotlinx.coroutines.Job = scope.launch {
        try {
            val files = complaint.evidence.map { uploader.upload(it.previewUri, it.name).id }
            apiCall { api.submit(UUID.nameUUIDFromBytes(complaint.id.toByteArray()).toString(),
                ComplaintSubmitDto(complaint.order.id, RemoteComplaintReviewRepository.typeOf(complaint.reason), complaint.description.trim(), files)) }
            pending.remove(complaint.id)
            loadedAt = 0; refresh()
        } catch (failure: Exception) {
            val error = failure.apiErrorOrNull()
            pending[complaint.id] = complaint.copy(response = "Chưa gửi được: " + (error?.userMessage() ?: "lỗi kết nối") +
                if (error is ApiError.Network || error is ApiError.Server) " Ứng dụng sẽ thử lại." else "")
            if (error is ApiError.Network || error is ApiError.Server) { kotlinx.coroutines.delay(15_000); send(complaint) }
        }
    }

    private fun refresh() {
        refreshing = true
        scope.launch {
            try {
                server = apiCall { api.list() }.content.map { s -> map(apiCall { api.get(s.id) }) }
                loadedAt = clock()
            } catch (_: Exception) { loadedAt = clock() - REFRESH_MILLIS / 2 } finally { refreshing = false }
        }
    }

    private fun map(c: ComplaintDetailDto): CustomerComplaint {
        val created = parseInstantMillisOrNull(c.createdAt) ?: 0
        val status = when (c.status) {
            "OPEN" -> ComplaintStatus.PENDING
            "INVESTIGATING", "AWAITING_EVIDENCE" -> ComplaintStatus.IN_REVIEW
            else -> if (c.outcome == "REJECTED") ComplaintStatus.REJECTED else ComplaintStatus.RESOLVED
        }
        val local = pending.values.firstOrNull { it.order.id == c.orderId }?.order
        return CustomerComplaint(c.id, local ?: ComplaintOrder(c.orderId, c.orderCode, "", "Surprise Box", 1, 0, created),
            RemoteComplaintReviewRepository.reasonOf(c.type), c.description, emptyList(), status, created,
            maxOf(created, parseInstantMillisOrNull(c.resolvedAt) ?: 0, parseInstantMillisOrNull(c.closedAt) ?: 0),
            c.decision ?: c.requestedInfoNote)
    }

    private companion object { const val REFRESH_MILLIS = 20_000L }
}
