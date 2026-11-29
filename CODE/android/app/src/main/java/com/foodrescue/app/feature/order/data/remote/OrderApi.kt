package com.foodrescue.app.feature.order.data.remote

import com.foodrescue.app.core.network.IDEMPOTENCY_HEADER
import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.PageDto
import kotlinx.serialization.Serializable
import retrofit2.http.*

/** T5.2/T5.3/T6.2/T7.1/T7.3 customer order endpoints. */
internal interface OrderApi {
    @POST("api/v1/orders") suspend fun place(@Header(IDEMPOTENCY_HEADER) key: String, @Body body: OrderCreateDto): OrderViewDto
    @GET("api/v1/orders") suspend fun list(@Query("page") page: Int = 0, @Query("size") size: Int = 20): PageDto<OrderSummaryDto>
    @GET("api/v1/orders/{id}") suspend fun get(@Path("id") id: String): OrderViewDto
    @GET("api/v1/orders/{id}/money") suspend fun money(@Path("id") id: String): OrderMoneyDto
    @POST("api/v1/orders/{id}/payment") suspend fun requestPayment(@Path("id") id: String): PaymentRequestDto
    @GET("api/v1/orders/{id}/payment") suspend fun payment(@Path("id") id: String): PaymentRequestDto
    @GET("api/v1/orders/{id}/pickup-code") suspend fun pickupCode(@Path("id") id: String): PickupCodeDto
    @POST("api/v1/orders/{id}/cancel") suspend fun cancel(@Path("id") id: String, @Header(IDEMPOTENCY_HEADER) key: String, @Body body: CancelDto): OrderViewDto
}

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
