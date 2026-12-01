package com.foodrescue.app.feature.staff.data.remote

import com.foodrescue.app.core.network.IDEMPOTENCY_HEADER
import com.foodrescue.app.core.network.MoneySerializer
import kotlinx.serialization.Serializable
import retrofit2.http.*

/** Store-side operations used by staff (and owner): menu, batches, boxes, pickup, no-show, inspection. */
internal interface StoreOpsApi {
    @GET("api/v1/stores/{s}/profile") suspend fun storeProfile(@Path("s") store: String): com.foodrescue.app.feature.store.data.remote.StoreProfileDto
    @GET("api/v1/staff/assignments") suspend fun assignments(): List<AssignmentDto>
    @POST("api/v1/staff/assignments/{id}/accept") suspend fun acceptAssignment(@Path("id") id: String): AssignmentDto
    @POST("api/v1/staff/assignments/{id}/decline") suspend fun declineAssignment(@Path("id") id: String): AssignmentDto
    @GET("api/v1/stores/{s}/menu-items") suspend fun menu(@Path("s") store: String): List<MenuItemDto>
    @GET("api/v1/stores/{s}/sale-batches") suspend fun batches(@Path("s") store: String): List<SaleBatchDto>
    @GET("api/v1/stores/{s}/sale-batches/{b}/box-counts") suspend fun counts(@Path("s") store: String, @Path("b") batch: String): BoxCountsDto
    @GET("api/v1/stores/{s}/sale-batches/{b}/boxes") suspend fun boxes(@Path("s") store: String, @Path("b") batch: String): List<BoxDto>
    @POST("api/v1/stores/{s}/sale-batches/{b}/boxes") suspend fun pack(@Path("s") store: String, @Path("b") batch: String, @Body body: BoxPackDto): BoxDetailDto
    @GET("api/v1/stores/{s}/boxes/{id}/prefill") suspend fun prefill(@Path("s") store: String, @Path("id") box: String): List<PrefillItemDto>
    @GET("api/v1/stores/{s}/boxes/{id}") suspend fun box(@Path("s") store: String, @Path("id") box: String): BoxDetailDto
    @GET("api/v1/stores/{s}/pickup-orders") suspend fun pickupOrders(@Path("s") store: String,
        @Query("includeCompleted") includeCompleted: Boolean? = null): List<PickupOrderDto>
    @POST("api/v1/stores/{s}/pickup-codes/verify") suspend fun verify(@Path("s") store: String, @Body body: PickupVerifyDto): PickupVerificationDto
    @POST("api/v1/stores/{s}/orders/{o}/pickup-sessions/start") suspend fun startSession(@Path("s") store: String, @Path("o") order: String,
        @Header(IDEMPOTENCY_HEADER) key: String): PickupSessionDto
    @POST("api/v1/stores/{s}/pickup-sessions/{id}/complete") suspend fun completeSession(@Path("s") store: String, @Path("id") session: String,
        @Header(IDEMPOTENCY_HEADER) key: String): PickupSessionDto
    @POST("api/v1/stores/{s}/orders/{o}/pickup-incidents") suspend fun incident(@Path("s") store: String, @Path("o") order: String,
        @Body body: IncidentDto): IncidentViewDto
    @GET("api/v1/stores/{s}/no-shows/overdue") suspend fun overdue(@Path("s") store: String): List<OverdueOrderDto>
    @POST("api/v1/stores/{s}/orders/{o}/no-show") suspend fun noShow(@Path("s") store: String, @Path("o") order: String,
        @Header(IDEMPOTENCY_HEADER) key: String, @Body body: NoShowConfirmDto): NoShowCaseDto
    @GET("api/v1/stores/{s}/boxes/awaiting-inspection") suspend fun awaiting(@Path("s") store: String): List<AwaitingBoxDto>
    @POST("api/v1/stores/{s}/boxes/{id}/recheck") suspend fun recheck(@Path("s") store: String, @Path("id") box: String, @Body body: RecheckDto): BoxDetailDto
    @POST("api/v1/stores/{s}/boxes/{id}/unfit") suspend fun unfit(@Path("s") store: String, @Path("id") box: String,
        @Header(IDEMPOTENCY_HEADER) key: String, @Body body: UnfitDto): BoxImpactDto
}

@Serializable internal data class StoreSummaryDto(val id: String, val name: String, val status: String = "ACTIVE")
@Serializable internal data class AssignmentDto(val assignmentId: String, val store: StoreSummaryDto, val status: String, val permissions: List<String> = emptyList(),
    val assignedAt: String? = null)
@Serializable internal data class MenuItemDto(val id: String, val name: String, val categoryCode: String = "", val categoryName: String = "",
    @Serializable(with = MoneySerializer::class) val listedPrice: Long, val ingredients: String = "", val safetyWarnings: String = "",
    val status: String = "ACTIVE", val version: Long = 0)
@Serializable internal data class SaleBatchDto(val id: String, val templateId: String, val templateName: String, val saleDate: String = "",
    @Serializable(with = MoneySerializer::class) val sellingPrice: Long, @Serializable(with = MoneySerializer::class) val minimumValue: Long,
    val orderDeadline: String, val pickupStartsAt: String, val pickupEndsAt: String, val safetyWarnings: String = "",
    val status: String, val statusReason: String? = null, val version: Long = 0, val available: Long = 0,
    val salesStart: String? = null, val plannedQuantity: Int? = null)
@Serializable internal data class PrefillItemDto(val menuItemId: String, val quantity: Int, val status: String, @Serializable(with = MoneySerializer::class) val currentUnitPrice: Long)
@Serializable internal data class BoxCountsDto(val packed: Int = 0, val eligible: Int = 0, val held: Int = 0, val allocated: Int = 0,
    val delivered: Int = 0, val blocked: Int = 0, val awaitingInspection: Int = 0, val ineligible: Int = 0, val available: Int = 0)
@Serializable internal data class BoxDto(val id: String, val boxCode: String, val batchId: String? = null, val status: String,
    @Serializable(with = MoneySerializer::class) val totalListedValue: Long, val safeUntil: String, val packedAt: String,
    val packedById: String = "", val meetsBatchTerms: Boolean = true)
@Serializable internal data class BoxItemDto(val menuItemId: String, val name: String, val quantity: Int,
    @Serializable(with = MoneySerializer::class) val unitPrice: Long, val safetyWarnings: String = "", val expiresAt: String = "")
@Serializable internal data class BoxInspectionDto(val result: String, val inspectorId: String = "", val inspectedAt: String, val safeUntil: String = "", val notes: String = "")
@Serializable internal data class BoxDetailDto(val box: BoxDto, val storageInstructions: String = "", val safetyWarnings: String = "",
    val items: List<BoxItemDto> = emptyList(), val inspections: List<BoxInspectionDto> = emptyList(), val allocatedOrderId: String? = null)
@Serializable internal data class BoxPackItemDto(val menuItemId: String, val quantity: Int, val expiresAt: String,
    @Serializable(with = MoneySerializer::class) val expectedUnitPrice: Long)
@Serializable internal data class BoxPackDto(val requestKey: String, val items: List<BoxPackItemDto>, val storageInstructions: String,
    val inspectionPassed: Boolean, val inspectionNotes: String? = null)
@Serializable internal data class MoneyDto(@Serializable(with = MoneySerializer::class) val totalAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val verifiedPaid: Long = 0)
@Serializable internal data class AllocatedBoxDto(val boxId: String, val boxCode: String = "", val boxStatus: String = "", val allocationStatus: String = "")
@Serializable internal data class PickupOrderDto(val orderId: String, val orderCode: String, val status: String, val customerName: String? = null,
    val quantity: Int, val pickupStartsAt: String, val pickupEndsAt: String, val pickupAddress: String = "",
    val boxes: List<AllocatedBoxDto> = emptyList(), val money: MoneyDto = MoneyDto(), val activeSessionId: String? = null, val completedAt: String? = null)
@Serializable internal data class PickupVerifyDto(val code: String)
@Serializable internal data class PickupVerificationDto(val orderId: String, val orderCode: String, val orderStatus: String, val quantity: Int,
    val boxes: List<AllocatedBoxDto> = emptyList())
@Serializable internal data class PickupSessionDto(val id: String, val orderId: String, val status: String, val completedAt: String? = null)
@Serializable internal data class IncidentDto(val reason: String, val customerArrived: Boolean, val affectedBoxIds: List<String>? = null, val resolution: String? = null)
@Serializable internal data class IncidentViewDto(val id: String, val orderId: String, val reason: String, val occurredAt: String, val actorId: String = "")
@Serializable internal data class OverdueOrderDto(val orderId: String, val orderCode: String, val status: String, val customerDisplayName: String = "",
    val quantity: Int, val pickupStartsAt: String, val pickupEndsAt: String, val boxes: List<AllocatedBoxDto> = emptyList(),
    val money: MoneyDto = MoneyDto(), val incidents: List<IncidentViewDto> = emptyList(), val customerArrivedIncident: Boolean = false,
    val noShowCase: NoShowCaseDto? = null)
@Serializable internal data class NoShowConfirmDto(val storeOpenedOnTime: Boolean, val boxesReadyAndCompliant: Boolean, val evidence: String)
@Serializable internal data class NoShowCaseDto(val id: String, val orderId: String, val verifiedAt: String, val evidence: String = "", val orderCode: String = "", val verifiedById: String = "store")
@Serializable internal data class AwaitingBoxDto(val box: BoxDto, val sourceOrderId: String = "", val sourceOrderCode: String = "",
    val noShowCaseId: String = "", val noShowVerifiedAt: String = "")
@Serializable internal data class RecheckDto(val result: String, val safeUntil: String, val notes: String? = null)
@Serializable internal data class UnfitDto(val reason: String, val notes: String? = null)
@Serializable internal data class BoxImpactDto(val box: BoxDetailDto, val outcome: String = "")
