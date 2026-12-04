package com.foodrescue.app.feature.store.data.remote

import com.foodrescue.app.core.network.IDEMPOTENCY_HEADER
import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.MAX_PAGE_SIZE
import com.foodrescue.app.feature.order.data.remote.ORDER_PAGE_SIZE
import com.foodrescue.app.core.network.PageDto
import com.foodrescue.app.feature.discovery.data.remote.OpeningHourDto
import com.foodrescue.app.feature.order.data.remote.OrderMoneyDto
import com.foodrescue.app.feature.order.data.remote.OrderSummaryDto
import com.foodrescue.app.feature.order.data.remote.OrderViewDto
import com.foodrescue.app.feature.staff.data.remote.StoreSummaryDto
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.*

/** Owner endpoints: partner application, store profile, payout, menu, templates, batches, orders, staff, finance. */
internal interface OwnerApi {
    @POST("api/v1/partner-applications/check-location") suspend fun checkPin(@Body body: WardPinDto): WardPinResponseDto
    @GET("api/v1/partner-applications/me") suspend fun myApplication(): MyApplicationDto
    @POST("api/v1/partner-applications") suspend fun apply(@Body body: PartnerApplicationDto): MyApplicationDto
    @GET("api/v1/stores/{s}/profile") suspend fun profile(@Path("s") store: String): StoreProfileDto
    @PATCH("api/v1/stores/{s}/profile") suspend fun updateProfile(@Path("s") store: String, @Body body: StoreProfileUpdateDto): StoreProfileDto
    @POST("api/v1/stores/{s}/change-requests") suspend fun changeRequest(@Path("s") store: String, @Body body: ChangeRequestDto): Response<Unit>
    @GET("api/v1/stores/{s}/change-requests") suspend fun changeRequests(@Path("s") store: String): List<StoreChangeViewDto>
    @POST("api/v1/stores/{s}/change-requests/{id}/cancel") suspend fun cancelChangeRequest(@Path("s") store: String, @Path("id") id: String): StoreChangeViewDto
    @GET("api/v1/stores/{s}/finance/payout-accounts") suspend fun payoutAccounts(@Path("s") store: String): PayoutHistoryDto
    @PUT("api/v1/stores/{s}/finance/payout-account") suspend fun putPayout(@Path("s") store: String, @Body body: PayoutUpsertDto): PayoutAccountDto

    @POST("api/v1/stores/{s}/menu-items") suspend fun createItem(@Path("s") store: String, @Body body: MenuItemWriteDto): MenuItemDetailDto
    @PATCH("api/v1/stores/{s}/menu-items/{id}") suspend fun updateItem(@Path("s") store: String, @Path("id") id: String, @Body body: MenuItemWriteDto): MenuItemDetailDto
    @POST("api/v1/stores/{s}/menu-items/{id}/status") suspend fun itemStatus(@Path("s") store: String, @Path("id") id: String, @Body body: StatusDto): MenuItemDetailDto
    @GET("api/v1/stores/{s}/price-documents") suspend fun priceDocuments(@Path("s") store: String): List<PriceDocumentDto>
    @POST("api/v1/stores/{s}/price-documents") suspend fun addPriceDocument(@Path("s") store: String, @Body body: PriceDocumentWriteDto): PriceDocumentDto

    @GET("api/v1/stores/{s}/box-templates") suspend fun templates(@Path("s") store: String): List<BoxTemplateDto>
    @POST("api/v1/stores/{s}/box-templates") suspend fun createTemplate(@Path("s") store: String, @Body body: BoxTemplateWriteDto): BoxTemplateDto
    @PATCH("api/v1/stores/{s}/box-templates/{id}") suspend fun updateTemplate(@Path("s") store: String, @Path("id") id: String, @Body body: BoxTemplateWriteDto): BoxTemplateDto
    @POST("api/v1/stores/{s}/box-templates/{id}/status") suspend fun templateStatus(@Path("s") store: String, @Path("id") id: String, @Body body: TemplateStatusDto): BoxTemplateDto
    @POST("api/v1/stores/{s}/sale-batches") suspend fun createBatch(@Path("s") store: String, @Body body: SaleBatchWriteDto): Response<Unit>
    @PATCH("api/v1/stores/{s}/sale-batches/{id}") suspend fun updateBatch(@Path("s") store: String, @Path("id") id: String, @Body body: SaleBatchWriteDto): Response<Unit>
    @POST("api/v1/stores/{s}/sale-batches/{id}/status") suspend fun batchAction(@Path("s") store: String, @Path("id") id: String, @Body body: BatchActionDto): Response<Unit>

    @GET("api/v1/stores/{s}/orders") suspend fun orders(@Path("s") store: String, @Query("page") page: Int = 0, @Query("size") size: Int = ORDER_PAGE_SIZE): PageDto<OrderSummaryDto>
    @GET("api/v1/stores/{s}/orders/{o}") suspend fun order(@Path("s") store: String, @Path("o") order: String): StoreOrderDetailDto
    @POST("api/v1/stores/{s}/orders/{o}/cancel") suspend fun cancelOrder(@Path("s") store: String, @Path("o") order: String,
        @Header(IDEMPOTENCY_HEADER) key: String, @Body body: StoreCancelDto): Response<Unit>

    @GET("api/v1/stores/{s}/staff") suspend fun staff(@Path("s") store: String): List<StaffMemberDto>
    @POST("api/v1/stores/{s}/staff") suspend fun invite(@Path("s") store: String, @Body body: StaffInviteDto): StaffMemberDto
    @PUT("api/v1/stores/{s}/staff/{a}/permissions") suspend fun permissions(@Path("s") store: String, @Path("a") assignment: String, @Body body: PermissionsDto): StaffMemberDto
    @POST("api/v1/stores/{s}/staff/{a}/revoke") suspend fun revoke(@Path("s") store: String, @Path("a") assignment: String, @Body body: ReasonDto): StaffMemberDto

    @GET("api/v1/stores/{s}/finance/entitlements") suspend fun entitlements(@Path("s") store: String, @Query("status") status: String,
        @Query("from") from: String?, @Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): EntitlementReportDto
    @GET("api/v1/stores/{s}/finance/revenue") suspend fun revenue(@Path("s") store: String, @Query("size") size: Int = 100): RevenueReportDto
    @GET("api/v1/stores/{s}/finance/orders/{id}/ledger") suspend fun orderLedger(@Path("s") store: String, @Path("id") id: String): com.foodrescue.app.feature.finance.data.remote.OrderLedgerDto
    @GET("api/v1/stores/{s}/finance/settlements/{id}") suspend fun settlementDetail(@Path("s") store: String, @Path("id") id: String): com.foodrescue.app.feature.account.data.remote.AdminSettlementDetailDto
    @GET("api/v1/stores/{s}/history") suspend fun history(@Path("s") store: String, @Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<OwnerHistoryDto>
    @GET("api/v1/stores/{s}/finance/settlements") suspend fun settlements(@Path("s") store: String, @Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<SettlementSummaryDto>
}

@Serializable internal data class OpeningHourWriteDto(val dayOfWeek: Int, val opensAt: String, val closesAt: String)
@Serializable internal data class DocumentRefDto(val type: String, val fileId: String)
@Serializable internal data class WardPinDto(val wardCode: String, val latitude: Double, val longitude: Double)
@Serializable internal data class WardPinResponseDto(val status: String, val actualWard: String? = null)
@Serializable internal data class PartnerApplicationDto(val storeName: String, val address: String, val latitude: Double, val longitude: Double,
    val timezone: String = "Asia/Ho_Chi_Minh", val contactPhone: String, val businessDescription: String? = null,
    val openingHours: List<OpeningHourWriteDto>, val documents: List<DocumentRefDto>, val wardCode: String)
@Serializable internal data class SubmissionDto(val storeName: String, val address: String, val latitude: Double, val longitude: Double,
    val contactPhone: String = "", val businessDescription: String? = null, val openingHours: List<OpeningHourDto> = emptyList())
@Serializable internal data class ApplicationDto(val id: String, val revision: Int = 1, val status: String, val submittedAt: String,
    val reviewedAt: String? = null, val reviewReason: String? = null, val submission: SubmissionDto)
@Serializable internal data class ApplicationHistoryDto(val id: String, val revision: Int = 1, val status: String, val submittedAt: String,
    val reviewedAt: String? = null, val reviewReason: String? = null)
@Serializable internal data class MyApplicationDto(val store: StoreSummaryDto, val current: ApplicationDto, val history: List<ApplicationHistoryDto> = emptyList())
@Serializable internal data class StoreProfileDto(val id: String, val name: String, val description: String? = null, val address: String,
    val latitude: Double, val longitude: Double, val status: String, val statusReason: String? = null, val version: Long,
    val openingHours: List<OpeningHourDto> = emptyList(), val avatarFileId: String? = null, val avatarSupported: Boolean = false)
@Serializable internal data class StoreProfileUpdateDto(val version: Long, val description: String?, val openingHours: List<OpeningHourWriteDto>)
@Serializable internal data class ChangeRequestDto(val name: String? = null, val address: String? = null, val latitude: Double? = null,
    val longitude: Double? = null, val note: String? = null)
@Serializable internal data class StoreChangeValuesDto(val name: String? = null, val address: String? = null,
    val latitude: Double? = null, val longitude: Double? = null)
@Serializable internal data class StoreChangeViewDto(val id: String, val status: String, val current: StoreChangeValuesDto,
    val proposed: StoreChangeValuesDto, val requestedAt: String, val resolvedAt: String? = null, val resolutionReason: String? = null,
    val note: String? = null)
@Serializable internal data class PayoutAccountDto(val id: String, val bankCode: String, val accountNumberMasked: String, val accountHolderName: String,
    val accountVersion: Long = 0, val verifiedAt: String? = null)
@Serializable internal data class PayoutHistoryDto(val activeAccount: PayoutAccountDto? = null, val versions: List<PayoutAccountDto> = emptyList())
@Serializable internal data class PayoutUpsertDto(val bankCode: String, val accountNumber: String, val accountHolderName: String)

@Serializable internal data class MenuItemWriteDto(val version: Long? = null, val name: String, val categoryCode: String,
    @Serializable(with = MoneySerializer::class) val listedPrice: Long, val ingredients: String, val safetyWarnings: String,
    val priceChangeReason: String? = null)
@Serializable internal data class MenuItemDetailDto(val item: com.foodrescue.app.feature.staff.data.remote.MenuItemDto)
@Serializable internal data class StatusDto(val version: Long, val status: String, val reason: String)
@Serializable internal data class PriceDocumentDto(val id: String, val fileId: String, val originalName: String = "", val description: String = "",
    val appliesFrom: String = "", val uploadedAt: String = "", val replacedById: String? = null)
@Serializable internal data class PriceDocumentWriteDto(val fileId: String, val description: String, val appliesFrom: String, val replacesDocumentId: String? = null)

@Serializable internal data class BoxTemplateDto(val id: String, val name: String, val categoryCode: String, val description: String = "",
    val safetyWarnings: String = "", @Serializable(with = MoneySerializer::class) val defaultSellingPrice: Long,
    @Serializable(with = MoneySerializer::class) val defaultMinimumValue: Long, val active: Boolean = true, val version: Long = 0,
    val coverFileId: String? = null)
@Serializable internal data class BoxTemplateWriteDto(val version: Long? = null, val name: String, val categoryCode: String, val description: String,
    val safetyWarnings: String, @Serializable(with = MoneySerializer::class) val defaultSellingPrice: Long,
    @Serializable(with = MoneySerializer::class) val defaultMinimumValue: Long, val coverFileId: String? = null)
@Serializable internal data class TemplateStatusDto(val version: Long, val active: Boolean, val reason: String)
@Serializable internal data class SaleBatchWriteDto(val version: Long? = null, val templateId: String? = null, val orderDeadline: String,
    val pickupStartsAt: String?, val pickupEndsAt: String?, val salesStart: String? = null, val plannedQuantity: Int? = null)
@Serializable internal data class BatchActionDto(val action: String)

@Serializable internal data class StoreOrderDetailDto(val order: OrderViewDto, val customerName: String = "", val money: OrderMoneyDto)
@Serializable internal data class StoreCancelDto(val reason: String, val boxesUnsafe: Boolean = false)

@Serializable internal data class AccountSummaryDto(val id: String, val email: String? = null, val displayName: String = "")
@Serializable internal data class StaffMemberDto(val assignmentId: String, val account: AccountSummaryDto, val status: String,
    val permissions: List<String> = emptyList(), val assignedAt: String, val revokedAt: String? = null)
@Serializable internal data class StaffInviteDto(val email: String, val displayName: String? = null, val permissions: List<String>)
@Serializable internal data class PermissionsDto(val permissions: List<String>)
@Serializable internal data class ReasonDto(val reason: String)

@Serializable internal data class RevenueItemDto(val orderId: String, val orderCode: String, val completedAt: String, val commissionRateSnapshot: Double = 0.0,
    @Serializable(with = MoneySerializer::class) val actualSellingPrice: Long = 0, @Serializable(with = MoneySerializer::class) val netCommissionAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val storeAdjustmentAmount: Long = 0, @Serializable(with = MoneySerializer::class) val netStoreRevenueAmount: Long = 0)
@Serializable internal data class RevenueSummaryDto(val completedOrderCount: Int = 0, @Serializable(with = MoneySerializer::class) val grossSalesAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val netCommissionAmount: Long = 0, @Serializable(with = MoneySerializer::class) val netStoreRevenueAmount: Long = 0)
@Serializable internal data class EntitlementSummaryDto(
    @Serializable(with = MoneySerializer::class) val salesPayableEligibleAmount: Long = 0, @Serializable(with = MoneySerializer::class) val noShowCompensationEligibleAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val totalEligibleToSettleAmount: Long = 0, @Serializable(with = MoneySerializer::class) val heldNoShowAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val heldDisputedSalesAmount: Long = 0, @Serializable(with = MoneySerializer::class) val totalHeldAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val forfeitedNoShowAmount: Long = 0)
@Serializable internal data class EntitlementItemDto(val ledgerEntryId: String, val orderCode: String = "", val type: String = "",
    @Serializable(with = MoneySerializer::class) val grossAmount: Long = 0, @Serializable(with = MoneySerializer::class) val adjustmentAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val netAmount: Long = 0, val eligibilityStatus: String = "", val holdReason: String? = null, val occurredAt: String)
@Serializable internal data class EntitlementReportDto(val summary: EntitlementSummaryDto = EntitlementSummaryDto(), val items: PageDto<EntitlementItemDto> = PageDto())
@Serializable internal data class RevenueReportDto(val summary: RevenueSummaryDto = RevenueSummaryDto(), val orders: PageDto<RevenueItemDto> = PageDto())
@Serializable internal data class SettlementSummaryDto(val id: String, val settlementCode: String = "", val periodStartsAt: String, val periodEndsAt: String,
    val status: String, @Serializable(with = MoneySerializer::class) val totalAmount: Long = 0, @Serializable(with = MoneySerializer::class) val payableAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val verifiedPaidAmount: Long = 0, val confirmedAt: String? = null)

@Serializable internal data class OwnerHistoryDto(val action: String, val occurredAt: String, val actorRole: String, val before: kotlinx.serialization.json.JsonElement? = null, val after: kotlinx.serialization.json.JsonElement? = null)
