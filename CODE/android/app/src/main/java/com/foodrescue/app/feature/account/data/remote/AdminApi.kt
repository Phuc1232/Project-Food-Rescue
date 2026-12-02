package com.foodrescue.app.feature.account.data.remote

import com.foodrescue.app.core.network.IDEMPOTENCY_HEADER
import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.MAX_PAGE_SIZE
import com.foodrescue.app.core.network.PageDto
import com.foodrescue.app.feature.order.data.remote.OrderCancellationDto
import com.foodrescue.app.feature.order.data.remote.OrderMoneyDto
import com.foodrescue.app.feature.order.data.remote.OrderViewDto
import com.foodrescue.app.feature.store.data.remote.AccountSummaryDto
import com.foodrescue.app.feature.store.data.remote.StoreChangeViewDto
import com.foodrescue.app.feature.store.data.remote.StoreProfileDto
import com.foodrescue.app.feature.staff.data.remote.StoreSummaryDto
import com.foodrescue.app.feature.store.data.remote.SubmissionDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.*

/** Admin endpoints (role ADMIN): applications, stores, accounts, complaints, refunds, settlements, policies. */
internal interface AdminApi {
    @GET("api/v1/admin/partner-applications") suspend fun applications(@Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminApplicationSummaryDto>
    @GET("api/v1/admin/partner-applications/{id}") suspend fun application(@Path("id") id: String): AdminApplicationDetailDto
    @POST("api/v1/admin/partner-applications/{id}/decision") suspend fun decideApplication(@Path("id") id: String, @Body body: DecisionDto): AdminApplicationDetailDto

    @GET("api/v1/admin/stores") suspend fun stores(@Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminStoreSummaryDto>
    @GET("api/v1/admin/stores/{id}") suspend fun store(@Path("id") id: String): AdminStoreDetailDto
    @POST("api/v1/admin/stores/{id}/status") suspend fun storeStatus(@Path("id") id: String, @Body body: StoreStatusDto): AdminStoreDetailDto
    @GET("api/v1/admin/finance/statistics") suspend fun financeStatistics(@Query("storeId") storeId: String?, @Query("from") from: String?): FinanceStatisticsDto
    @GET("api/v1/admin/payment-link-reviews") suspend fun linkReviews(@Query("page") page: Int, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<LinkReviewDto>
    @POST("api/v1/admin/payment-link-reviews/{id}/foreign") suspend fun resolveForeignLink(@Path("id") id: String, @Body body: LinkReviewNoteDto): Response<Unit>
    @GET("api/v1/admin/payments/{id}") suspend fun paymentDetail(@Path("id") id: String): AdminPaymentDto
    @GET("api/v1/admin/orders/{id}/money") suspend fun orderMoney(@Path("id") id: String): com.foodrescue.app.feature.finance.data.remote.AdminOrderMoneyDto
    @GET("api/v1/admin/finance/orders/{id}/ledger") suspend fun orderLedger(@Path("id") id: String): com.foodrescue.app.feature.finance.data.remote.OrderLedgerDto
    @POST("api/v1/admin/finance/ledger/reconcile") suspend fun reconcileLedger(): com.foodrescue.app.feature.finance.data.remote.LedgerReconcileDto
    @GET("api/v1/admin/store-change-requests/{id}") suspend fun storeChangeDetail(@Path("id") id: String): AdminStoreChangeDto
    @GET("api/v1/admin/payments") suspend fun payments(@Query("bucket") bucket: String?, @Query("page") page: Int = 0,
        @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminPaymentDto>
    @POST("api/v1/admin/payments/{id}/assign") suspend fun assignPayment(@Path("id") id: String, @Body body: PaymentAssignDto): AdminPaymentDto
    @POST("api/v1/admin/payment-reconciliation/run") suspend fun reconcilePayments(): ReconciliationReportDto
    @GET("api/v1/admin/audit-logs") suspend fun auditLogs(@Query("storeId") storeId: String, @Query("entityType") entityType: String?,
        @Query("from") from: String?, @Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AuditLogDto>
    @GET("api/v1/admin/stores/{id}/menu-price-audit") suspend fun menuPriceAudit(@Path("id") storeId: String, @Query("page") page: Int = 0,
        @Query("size") size: Int = MAX_PAGE_SIZE): MenuPriceAuditPageDto
    @POST("api/v1/admin/boxes/{id}/block") suspend fun blockBox(@Path("id") id: String, @Header(IDEMPOTENCY_HEADER) key: String,
        @Body body: BoxBlockDto): JsonObject
    @POST("api/v1/admin/sale-batches/{id}/block") suspend fun blockBatch(@Path("id") id: String, @Body body: ReasonBodyDto): Response<Unit>

    @GET("api/v1/admin/accounts") suspend fun accounts(@Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminAccountSummaryDto>
    @GET("api/v1/admin/accounts/{id}") suspend fun account(@Path("id") id: String): AdminAccountDetailDto
    @POST("api/v1/admin/accounts/{id}/status") suspend fun accountStatus(@Path("id") id: String, @Body body: AccountStatusDto): AdminAccountDetailDto

    @GET("api/v1/admin/complaints") suspend fun complaints(@Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminComplaintSummaryDto>
    @GET("api/v1/admin/complaints/{id}") suspend fun complaint(@Path("id") id: String): AdminComplaintDetailDto
    @POST("api/v1/admin/complaints/{id}/close") suspend fun closeComplaint(@Path("id") id: String): AdminComplaintDetailDto
    @POST("api/v1/admin/complaints/{id}/receive") suspend fun receiveComplaint(@Path("id") id: String): AdminComplaintDetailDto
    @POST("api/v1/admin/complaints/{id}/request-info") suspend fun requestInfo(@Path("id") id: String, @Body body: NoteDto): AdminComplaintDetailDto
    @POST("api/v1/admin/complaints/{id}/decide") suspend fun decideComplaint(@Path("id") id: String, @Header(IDEMPOTENCY_HEADER) key: String,
        @Body body: ComplaintDecisionDto): AdminComplaintDetailDto

    @GET("api/v1/admin/refund-requests") suspend fun refunds(@Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<RefundRequestDto>
    @GET("api/v1/admin/refund-requests/{id}") suspend fun refund(@Path("id") id: String): RefundRequestDto
    @GET("api/v1/admin/refund-requests/{id}/recipient") suspend fun refundRecipient(@Path("id") id: String): RefundRecipientResponseDto
    @POST("api/v1/admin/refund-requests/{id}/recipient/review")
    suspend fun reviewRecipient(@Path("id") id: String, @Body body: ReviewRecipientDto): RefundRequestDto
    @POST("api/v1/admin/refund-requests/{id}/approve") suspend fun approveRefund(@Path("id") id: String, @Body body: RefundApproveDto): RefundRequestDto
    @POST("api/v1/admin/refund-requests/{id}/confirm") suspend fun confirmRefund(@Path("id") id: String, @Body body: RefundConfirmDto): RefundRequestDto
    @POST("api/v1/admin/refund-requests/{id}/fail") suspend fun failRefund(@Path("id") id: String, @Body body: NoteDto): RefundRequestDto

    @GET("api/v1/admin/finance/settlements") suspend fun settlements(@Query("page") page: Int = 0, @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminSettlementDto>
    @GET("api/v1/admin/finance/settlements/{id}") suspend fun settlement(@Path("id") id: String): AdminSettlementDetailDto
    @POST("api/v1/admin/finance/settlements/draft") suspend fun draftSettlement(@Body body: SettlementDraftDto): AdminSettlementDetailDto
    @POST("api/v1/admin/finance/settlements/{id}/confirm") suspend fun confirmSettlement(@Path("id") id: String): Response<Unit>
    @POST("api/v1/admin/finance/settlements/{id}/payouts") suspend fun createPayout(@Path("id") id: String, @Body body: CreatePayoutDto): PayoutDto
    @POST("api/v1/admin/finance/payouts/{id}/verify") suspend fun verifyPayout(@Path("id") id: String, @Body body: VerifyPayoutDto): PayoutDto
    @POST("api/v1/admin/finance/payouts/{id}/fail") suspend fun failPayout(@Path("id") id: String, @Body body: ReasonBodyDto): PayoutDto
    /** Reveals the full account number and is audited (PAYOUT_ACCOUNT_REVEALED): call only when recording a payout. */
    @GET("api/v1/admin/finance/stores/{storeId}/payout-accounts/active-for-payout") suspend fun payoutAccount(@Path("storeId") storeId: String): AdminPayoutAccountDto
    @GET("api/v1/admin/finance/stores/{storeId}/payout-accounts") suspend fun payoutAccounts(@Path("storeId") storeId: String): PayoutAccountHistoryDto


    @GET("api/v1/admin/cancellation-requests") suspend fun cancellations(@Query("page") page: Int = 0,
        @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminCancellationSummaryDto>
    @GET("api/v1/admin/cancellation-requests/{id}") suspend fun cancellation(@Path("id") id: String): AdminCancellationDetailDto
    @POST("api/v1/admin/cancellation-requests/{id}/decision") suspend fun decideCancellation(@Path("id") id: String,
        @Header(IDEMPOTENCY_HEADER) key: String, @Body body: CancellationDecisionDto): AdminCancellationDetailDto

    @GET("api/v1/admin/store-change-requests") suspend fun storeChanges(@Query("page") page: Int = 0,
        @Query("size") size: Int = MAX_PAGE_SIZE): PageDto<AdminStoreChangeDto>
    @POST("api/v1/admin/store-change-requests/{id}/decision") suspend fun decideStoreChange(@Path("id") id: String,
        @Body body: StoreChangeDecisionDto): AdminStoreChangeDto

    @GET("api/v1/admin/financial-policies") suspend fun policies(): List<PolicyDto>
    @POST("api/v1/admin/financial-policies") suspend fun publishPolicy(@Body body: PolicyWriteDto): PolicyDto
}

@Serializable internal data class AdminApplicationSummaryDto(val id: String, val storeId: String, val storeName: String, val applicant: AccountSummaryDto,
    val revision: Int = 1, val status: String, val submittedAt: String)
@Serializable internal data class AdminApplicationDetailDto(val id: String, val revision: Int = 1, val status: String, val submittedAt: String,
    val reviewedAt: String? = null, val reviewReason: String? = null, val applicant: AccountSummaryDto, val submission: SubmissionDto,
    val documents: List<ApplicationDocumentDto> = emptyList(), val history: List<ApplicationHistoryDto> = emptyList())
@Serializable internal data class ApplicationDocumentDto(val fileId: String, val type: String, val originalName: String, val mimeType: String, val sizeBytes: Long)
@Serializable internal data class ApplicationHistoryDto(val id: String, val revision: Int, val status: String, val submittedAt: String, val reviewedAt: String? = null, val reviewReason: String? = null)
@Serializable internal data class DecisionDto(val decision: String, val reason: String? = null)
@Serializable internal data class AdminCancellationSummaryDto(val id: String, val orderId: String, val orderCode: String = "",
    val customerName: String = "", val status: String, val initiator: String = "CUSTOMER", val reason: String = "", val requestedAt: String)
@Serializable internal data class CancellationIncidentDto(val reason: String = "", val occurredAt: String = "", val customerArrived: Boolean = false,
    val resolution: String? = null)
@Serializable internal data class AdminCancellationDetailDto(val request: OrderCancellationDto, val order: OrderViewDto, val money: OrderMoneyDto,
    val incidents: List<CancellationIncidentDto> = emptyList())
@Serializable internal data class CancellationDecisionDto(val decision: String, val reason: String, val refundAmount: Long? = null,
    val storeFault: Boolean = false, val releaseBoxesToAvailable: Boolean = false)
@Serializable internal data class AdminStoreChangeDto(val request: StoreChangeViewDto, val store: StoreSummaryDto,
    val requestedBy: AccountSummaryDto, val resolvedBy: AccountSummaryDto? = null)
@Serializable internal data class StoreChangeDecisionDto(val decision: String, val reason: String? = null)
@Serializable internal data class AdminStoreSummaryDto(val id: String, val name: String, val status: String, val owner: AccountSummaryDto,
    val statusChangedAt: String? = null, val createdAt: String)
@Serializable internal data class StoreHistoryDto(val action: String, val occurredAt: String, val actorRole: String = "")
@Serializable internal data class AdminStoreDetailDto(val profile: StoreProfileDto, val owner: AccountSummaryDto,
    val recentHistory: List<StoreHistoryDto> = emptyList(), val orderCounts: JsonObject? = null)
@Serializable internal data class StoreStatusDto(val action: String, val reason: String, val existingOrderHandling: String? = null)
@Serializable internal data class ReasonBodyDto(val reason: String)
@Serializable internal data class LedgerStatsDto(
    @Serializable(with = MoneySerializer::class) val verifiedCollectedAmount: Long = 0, @Serializable(with = MoneySerializer::class) val verifiedRefundedAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val netCashFlowAmount: Long = 0, @Serializable(with = MoneySerializer::class) val completedOrderGrossRevenue: Long = 0,
    @Serializable(with = MoneySerializer::class) val netCommissionAmount: Long = 0, @Serializable(with = MoneySerializer::class) val totalStoreEntitlementNetAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val pendingRefundAmount: Long? = null,
    @Serializable(with = MoneySerializer::class) val eligibleCommissionAmount: Long? = null)
@Serializable internal data class SettlementStatsDto(
    @Serializable(with = MoneySerializer::class) val heldAmount: Long = 0, @Serializable(with = MoneySerializer::class) val confirmedRemainingPayableAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val pendingPayoutAmount: Long = 0, @Serializable(with = MoneySerializer::class) val paidOutVerifiedAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val totalEstimatedPayableAmount: Long = 0)
@Serializable internal data class StoreStatsDto(val storeId: String, val storeName: String = "", val storeStatus: String = "", val totalOrderCount: Long = 0,
    val ledger: LedgerStatsDto = LedgerStatsDto(), val settlementAndHold: SettlementStatsDto = SettlementStatsDto())
@Serializable internal data class FinanceStatisticsDto(val totalOrderCount: Long = 0, val orderCountsByStatus: Map<String, Long> = emptyMap(),
    val ledger: LedgerStatsDto = LedgerStatsDto(), val settlementAndHold: SettlementStatsDto = SettlementStatsDto(), val byStore: List<StoreStatsDto> = emptyList())
@Serializable internal data class AdminPaymentDto(val id: String, val providerTransactionId: String = "", val providerOrderCode: Long? = null,
    val orderCode: String? = null, val orderId: String? = null, @Serializable(with = MoneySerializer::class) val amount: Long = 0, val status: String = "", val bucket: String = "",
    val receivedAt: String, val verifiedAt: String? = null, val refundReason: String? = null)
@Serializable internal data class PaymentAssignDto(val orderCode: String, val note: String)
@Serializable internal data class LinkReviewDto(val id: String, val orderCode: String, val providerOrderCode: Long,
    val expectedAmount: Long, val observedPaid: Long? = null)
@Serializable internal data class LinkReviewNoteDto(val note: String)
@Serializable internal data class ReconciliationReportDto(val checked: Int = 0, val expiredRequests: Int = 0, val ordersReleased: Int = 0,
    val missingWebhook: Int = 0, val providerErrors: Int = 0)
@Serializable internal data class AuditLogDto(val id: String, val entityType: String = "", val action: String = "", val actorDisplayName: String? = null,
    val actorLoginIdentifier: String? = null, val actorRole: String = "", val occurredAt: String)
@Serializable internal data class PriceChangeDto(@Serializable(with = MoneySerializer::class) val previousPrice: Long,
    @Serializable(with = MoneySerializer::class) val newPrice: Long, val changedAt: String, val changedByDisplayName: String = "", val reason: String = "")
@Serializable internal data class PackedPriceDto(@Serializable(with = MoneySerializer::class) val unitPriceSnapshot: Long, val boxCount: Long = 0,
    val totalQuantity: Long = 0, val lastPackedAt: String = "", val differsFromCurrentListedPrice: Boolean = false,
    @Serializable(with = MoneySerializer::class) val priceDeltaFromCurrentListedPrice: Long = 0)
@Serializable internal data class MenuAuditItemRefDto(val id: String)
@Serializable internal data class MenuItemPriceAuditDto(val item: MenuAuditItemRefDto, val priceHistory: List<PriceChangeDto> = emptyList(),
    val packedBoxPriceSummary: List<PackedPriceDto> = emptyList(), val hasPackedPriceMismatch: Boolean = false)
@Serializable internal data class MenuPriceAuditPageDto(val items: PageDto<MenuItemPriceAuditDto> = PageDto())
@Serializable internal data class BoxBlockDto(val reason: String, val notes: String? = null)
@Serializable internal data class NoteDto(val note: String)
@Serializable internal data class AdminAccountSummaryDto(val id: String, val email: String, val displayName: String, val roles: List<String> = emptyList(),
    val status: String, val emailVerified: Boolean = false, val createdAt: String)
@Serializable internal data class AccountStoreLinkDto(val storeId: String, val storeName: String, val storeStatus: String, val relation: String,
    val assignmentStatus: String? = null, val permissions: List<String> = emptyList())
@Serializable internal data class AdminAccountDetailDto(val account: AdminAccountSummaryDto, val statusReason: String? = null, val statusChangedAt: String? = null,
    val stores: List<AccountStoreLinkDto> = emptyList(), val outstandingCustomerOrders: Int = 0, val outstandingStoreOrders: Int = 0)
@Serializable internal data class AccountStatusDto(val action: String, val reason: String, val outstandingPlan: String? = null)
@Serializable internal data class ComplaintDetailDto(val id: String, val complaintCode: String = "", val orderId: String, val orderCode: String = "",
    val type: String, val status: String, val createdAt: String, val resolvedAt: String? = null, val closedAt: String? = null,
    val description: String = "", val decision: String? = null, val requestedInfoNote: String? = null, val outcome: String? = null,
    @Serializable(with = MoneySerializer::class) val approvedRefundAmount: Long? = null, val attachmentFileIds: List<String> = emptyList(),
    val refundRequests: List<RefundRequestDto> = emptyList(), val responsibility: String? = null)
@Serializable internal data class AdminComplaintSummaryDto(val id: String, val orderId: String, val status: String, val createdAt: String,
    val storeName: String = "", val customerDisplayName: String = "")
@Serializable internal data class ComplaintPaymentDto(val id: String, val status: String = "",
    @Serializable(with = MoneySerializer::class) val refundableAmount: Long = 0)
@Serializable internal data class AdminComplaintDetailDto(val complaint: ComplaintDetailDto, val order: OrderViewDto, val money: OrderMoneyDto,
    val payments: List<ComplaintPaymentDto> = emptyList(),
    val boxes: List<ComplaintBoxDto> = emptyList(), val refundRequests: List<RefundRequestDto> = emptyList(),
    val handover: ComplaintHandoverDto = ComplaintHandoverDto(), val noShowCase: ComplaintNoShowDto? = null,
    val history: List<JsonObject> = emptyList())
@Serializable internal data class ComplaintBoxDto(val allocation: com.foodrescue.app.feature.staff.data.remote.AllocatedBoxDto,
    val box: com.foodrescue.app.feature.staff.data.remote.BoxDetailDto)
@Serializable internal data class ComplaintHandoverDto(val sessions: List<ComplaintSessionDto> = emptyList(), val incidents: List<ComplaintIncidentDto> = emptyList())
@Serializable internal data class ComplaintSessionDto(val id: String, val status: String, val actorId: String, val startedAt: String, val completedAt: String? = null)
@Serializable internal data class ComplaintIncidentDto(val id: String, val reason: String, val occurredAt: String, val customerArrived: Boolean, val resolution: String? = null)
@Serializable internal data class ComplaintNoShowDto(val id: String, val verifiedAt: String, val evidence: String, val compensationStatus: String,
    val disputeDeadline: String? = null)
@Serializable internal data class AllocationDto(val paymentId: String, @Serializable(with = MoneySerializer::class) val amount: Long)
@Serializable internal data class ComplaintDecisionDto(val outcome: String, val responsibility: String, val reason: String,
    val refundAllocations: List<AllocationDto>? = null)
@Serializable internal data class RefundAttemptDto(val id: String, val status: String, @Serializable(with = MoneySerializer::class) val amount: Long = 0,
    val bankTransactionId: String? = null, val transferredAt: String? = null, val verifiedAt: String? = null,
    val recordedAt: String = "", val note: String? = null, val evidenceFileIds: List<String> = emptyList())
@Serializable internal data class RefundRequestDto(val id: String, val orderId: String, val orderCode: String = "", val status: String,
    val reasonCode: String? = null, val reason: String = "", @Serializable(with = MoneySerializer::class) val requestedAmount: Long,
    @Serializable(with = MoneySerializer::class) val approvedAmount: Long? = null,
    @Serializable(with = MoneySerializer::class) val refundedAmount: Long = 0, val paymentId: String? = null, val paymentReference: String? = null,
    @Serializable(with = MoneySerializer::class) val paymentAmount: Long? = null,
    @Serializable(with = MoneySerializer::class) val refundableFromPayment: Long? = null,
    val customerName: String? = null, val createdAt: String,
    val approvedAt: String? = null, val attempts: List<RefundAttemptDto> = emptyList(),
    val recipientStatus: String? = null, val recipientLastFour: String? = null, val recipientNote: String? = null,
    val version: Long = 0)
@Serializable internal class RefundRecipientDto(val bank: String, val holder: String, val number: String)
@Serializable internal class RefundRecipientResponseDto(val account: RefundRecipientDto? = null, val version: Long = 0)
@Serializable internal class ReviewRecipientDto(val accept: Boolean, val expectedVersion: Long, val note: String?)
@Serializable internal data class RefundConfirmDto(val bankTransactionId: String, val transferredAt: String, val evidenceFileId: String,
    val note: String? = null, val expectedVersion: Long? = null)
@Serializable internal data class RefundApproveDto(@Serializable(with = MoneySerializer::class) val amount: Long, val note: String)
@Serializable internal data class AdminSettlementDto(val id: String, val storeId: String, val settlementCode: String = "", val periodStartsAt: String,
    val periodEndsAt: String, val status: String, @Serializable(with = MoneySerializer::class) val payableAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val remainingPayableAmount: Long = 0, val confirmedAt: String? = null)
@Serializable internal data class PayoutDto(val id: String, val settlementId: String = "", @Serializable(with = MoneySerializer::class) val amount: Long = 0,
    val transferReference: String = "", val status: String, val failureReason: String? = null, val transferredAt: String? = null,
    val confirmedAt: String? = null, val note: String? = null)
@Serializable internal data class SettlementLineDto(val id: String, val orderId: String, val orderCode: String = "", val entryType: String = "",
    @Serializable(with = MoneySerializer::class) val amount: Long = 0)
@Serializable internal data class SettlementOrderDto(val orderId: String, val orderCode: String,
    val quantity: Int, val includesSale: Boolean, val commissionBps: Int,
    @Serializable(with = MoneySerializer::class) val grossAmount: Long,
    @Serializable(with = MoneySerializer::class) val commissionAmount: Long,
    @Serializable(with = MoneySerializer::class) val refundedAmount: Long,
    @Serializable(with = MoneySerializer::class) val noShowAmount: Long,
    @Serializable(with = MoneySerializer::class) val storeAdjustmentAmount: Long,
    @Serializable(with = MoneySerializer::class) val storeAmount: Long)
@Serializable internal data class HeldItemDto(val orderId: String, val reason: String, @Serializable(with = MoneySerializer::class) val amount: Long = 0,
    val detail: String = "")
@Serializable internal data class AdminSettlementDetailDto(val id: String, val storeId: String, val settlementCode: String? = null,
    val periodStartsAt: String = "", val periodEndsAt: String = "", val status: String,
    @Serializable(with = MoneySerializer::class) val totalAmount: Long = 0, @Serializable(with = MoneySerializer::class) val payableAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val verifiedPaidAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val recoveryAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val carriedOverRecoveryAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val pendingPayoutAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val remainingPayableAmount: Long = 0, val confirmedAt: String? = null,
    val snapshotTakenAt: String? = null, val lines: List<SettlementLineDto> = emptyList(), val heldItems: List<HeldItemDto> = emptyList(),
    val unresolvedExceptions: List<HeldItemDto> = emptyList(), val payouts: List<PayoutDto> = emptyList(),
    val orders: List<SettlementOrderDto>? = null)
@Serializable internal data class VerifyPayoutDto(val transferredAt: String, val evidenceFileId: String, val note: String? = null)
@Serializable internal data class SettlementDraftDto(val storeId: String, val periodStartsAt: String, val periodEndsAt: String)
@Serializable internal data class AdminPayoutAccountDto(val id: String, val bankCode: String, val accountNumber: String = "", val accountNumberMasked: String = "",
    val accountHolderName: String = "", val accountVersion: Long = 0, val verifiedAt: String? = null)
@Serializable internal data class PayoutAccountHistoryDto(val activeAccount: MaskedPayoutAccountDto? = null, val versions: List<MaskedPayoutAccountDto> = emptyList())
@Serializable internal data class MaskedPayoutAccountDto(val id: String, val bankCode: String, val accountNumberMasked: String = "", val accountHolderName: String = "",
    val accountVersion: Long = 0, val verifiedAt: String? = null, val effectiveUntil: String? = null)
@Serializable internal data class CreatePayoutDto(val payoutAccountId: String, val expectedAccountVersion: Long,
    @Serializable(with = MoneySerializer::class) val amount: Long, val transferReference: String,
    /** PENDING: the transfer still has to be verified against the bank statement (verify/fail); the server default is VERIFIED. */
    val status: String = "PENDING")
@Serializable internal data class PolicyDto(val id: String, val version: Long, val state: String, val effectiveFrom: String,
    val commissionRate: Double, val noShowRetentionRate: Double, val disputeWindowHours: Int = 48, val cancellationTerms: String = "",
    val refundTerms: String = "", val reason: String? = null, val createdAt: String = "")
@Serializable internal data class PolicyWriteDto(val basedOnVersion: Long, val commissionRate: Double, val noShowRetentionRate: Double,
    val disputeWindowHours: Int = 48, val cancellationTerms: String, val refundTerms: String, val effectiveFrom: String, val reason: String)
