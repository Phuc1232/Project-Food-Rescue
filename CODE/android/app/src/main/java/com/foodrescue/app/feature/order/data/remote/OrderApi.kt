package com.foodrescue.app.feature.order.data.remote

import com.foodrescue.app.core.network.IDEMPOTENCY_HEADER
import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.PageDto
import com.foodrescue.app.core.network.parseInstantMillisOrNull
import com.foodrescue.app.feature.order.domain.CancellationRequest
import com.foodrescue.app.feature.order.domain.CancellationRequestStatus
import kotlinx.serialization.Serializable
import retrofit2.http.*

/** T5.2/T5.3/T6.2/T7.1/T7.3 customer order endpoints. */
internal interface OrderApi {
    @POST("api/v1/orders/preview") suspend fun preview(@Body body: OrderPreviewRequestDto): OrderPreviewDto
    @POST("api/v1/orders") suspend fun place(@Header(IDEMPOTENCY_HEADER) key: String, @Body body: OrderCreateDto): OrderViewDto
    @GET("api/v1/orders") suspend fun list(@Query("page") page: Int = 0, @Query("size") size: Int = ORDER_PAGE_SIZE): PageDto<OrderSummaryDto>
    @GET("api/v1/orders/{id}") suspend fun get(@Path("id") id: String): OrderViewDto
    @GET("api/v1/orders/{id}/refunds") suspend fun refunds(@Path("id") id: String): List<com.foodrescue.app.feature.account.data.remote.RefundRequestDto>
    @GET("api/v1/orders/{id}/money") suspend fun money(@Path("id") id: String): OrderMoneyDto
    @POST("api/v1/orders/{id}/payment") suspend fun requestPayment(@Path("id") id: String): PaymentRequestDto
    @GET("api/v1/orders/{id}/payment") suspend fun payment(@Path("id") id: String): PaymentRequestDto
    @GET("api/v1/orders/{id}/pickup-code") suspend fun pickupCode(@Path("id") id: String): PickupCodeDto
    @POST("api/v1/orders/{id}/cancel") suspend fun cancel(@Path("id") id: String, @Header(IDEMPOTENCY_HEADER) key: String, @Body body: CancelDto): OrderViewDto
    @GET("api/v1/orders/{id}/cancellation-preview") suspend fun cancellationPreview(@Path("id") id: String): CancellationPreviewDto
    @GET("api/v1/orders/{id}/cancellation") suspend fun cancellation(@Path("id") id: String): CancellationStatusDto
    @POST("api/v1/orders/{id}/cancellation-requests") suspend fun requestCancellation(@Path("id") id: String,
        @Header(IDEMPOTENCY_HEADER) key: String, @Body body: CancellationReasonDto): OrderCancellationDto
    @POST("api/v1/orders/{id}/cancellation-requests/{r}/supplement") suspend fun supplementCancellation(@Path("id") id: String,
        @Path("r") requestId: String, @Body body: CancellationReasonDto): OrderCancellationDto
    @POST("api/v1/orders/{id}/cancellation-requests/{r}/withdraw") suspend fun withdrawCancellation(@Path("id") id: String,
        @Path("r") requestId: String): OrderCancellationDto
}

@Serializable internal data class CancellationPreviewDto(val orderId: String, val orderStatus: String,
    val cancellableImmediately: Boolean = false, val requiresReview: Boolean = false,
    @Serializable(with = MoneySerializer::class) val estimatedRefundAmount: Long? = null, val blockedReason: String? = null)
@Serializable internal data class OrderCancellationDto(val id: String, val orderId: String, val initiator: String = "CUSTOMER",
    val status: String, val reason: String = "", val storeFault: Boolean = false, val requestedAt: String,
    val reviewedAt: String? = null, val reviewNote: String? = null,
    @Serializable(with = MoneySerializer::class) val approvedRefundAmount: Long? = null, val attachmentIds: List<String> = emptyList())
@Serializable internal data class CancellationStatusDto(val orderId: String, val orderStatus: String,
    val requests: List<OrderCancellationDto> = emptyList())
@Serializable internal data class CancellationReasonDto(val reason: String, val attachmentIds: List<String> = emptyList())

internal fun OrderCancellationDto.toCancellationRequest() = CancellationRequest(id, orderId,
    CancellationRequestStatus.entries.firstOrNull { it.name == status } ?: CancellationRequestStatus.UNKNOWN, reason,
    parseInstantMillisOrNull(requestedAt) ?: 0L, reviewNote, parseInstantMillisOrNull(reviewedAt), approvedRefundAmount, storeFault, initiator)

@Serializable internal data class OrderCreateDto(val batchId: String, val quantity: Int, val acceptedPolicyVersion: Long)
@Serializable internal data class CancelDto(val reason: String)
@Serializable internal data class PolicySummaryDto(val version: Long = 0, val noShowRetentionRate: Double = 0.0,
    @Serializable(with = MoneySerializer::class) val noShowRetentionAmount: Long = 0, val disputeWindowHours: Int = 48,
    val cancellationTerms: String = "", val refundTerms: String = "")
@Serializable internal data class OrderViewDto(
    val id: String, val orderCode: String, val status: String, val storeId: String, val storeName: String, val batchId: String,
    val quantity: Int, @Serializable(with = MoneySerializer::class) val unitPrice: Long,
    @Serializable(with = MoneySerializer::class) val totalAmount: Long,
    @Serializable(with = MoneySerializer::class) val minimumValuePerBox: Long = 0,
    val safetyWarnings: String = "", val pickupAddress: String = "", val pickupStartsAt: String, val pickupEndsAt: String,
    val holdExpiresAt: String, val acceptedAt: String, val policy: PolicySummaryDto = PolicySummaryDto(),
    val statusReason: String? = null, val statusChangedAt: String? = null,
    val pickupLatitude: Double? = null, val pickupLongitude: Double? = null,
)
@Serializable internal data class OrderSummaryDto(val id: String, val orderCode: String, val status: String, val storeId: String = "",
    val storeName: String = "", val quantity: Int = 1, @Serializable(with = MoneySerializer::class) val totalAmount: Long = 0)
@Serializable internal data class OrderMoneyDto(val orderId: String,
    @Serializable(with = MoneySerializer::class) val totalAmount: Long = 0, @Serializable(with = MoneySerializer::class) val verifiedPaid: Long = 0,
    @Serializable(with = MoneySerializer::class) val remainingToPay: Long = 0, @Serializable(with = MoneySerializer::class) val refunded: Long = 0,
    @Serializable(with = MoneySerializer::class) val refundInProgress: Long = 0)
@Serializable internal data class PaymentRequestDto(val id: String, val orderId: String, val orderCode: String, val status: String,
    @Serializable(with = MoneySerializer::class) val amount: Long, val checkoutUrl: String? = null, val qrCode: String? = null,
    val transferDescription: String? = null, val expiresAt: String, val orderStatus: String)
@Serializable internal data class PickupCodeDto(val orderId: String, val orderCode: String = "", val orderStatus: String = "",
    val code: String? = null, val usable: Boolean = false)

/** Order lists (customer and store) accept size 1..50 on the server. */
internal const val ORDER_PAGE_SIZE = 50

@Serializable internal data class OrderPreviewRequestDto(val batchId: String, val quantity: Int)
@Serializable internal data class OrderPreviewDto(val batchId: String, val quantity: Int, val available: Long,
    @Serializable(with = MoneySerializer::class) val unitPrice: Long,
    @Serializable(with = MoneySerializer::class) val totalAmount: Long,
    @Serializable(with = MoneySerializer::class) val minimumValuePerBox: Long,
    val pickupStartsAt: String, val pickupEndsAt: String, val pickupAddress: String,
    val safetyWarnings: List<String>, val holdMinutes: Long, val policy: PolicySummaryDto)
