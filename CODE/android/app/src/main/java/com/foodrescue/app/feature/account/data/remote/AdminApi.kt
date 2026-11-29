package com.foodrescue.app.feature.account.data.remote

import com.foodrescue.app.core.network.IDEMPOTENCY_HEADER
import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.PageDto
import com.foodrescue.app.feature.order.data.remote.OrderMoneyDto
import com.foodrescue.app.feature.order.data.remote.OrderViewDto
import com.foodrescue.app.feature.store.data.remote.AccountSummaryDto
import com.foodrescue.app.feature.store.data.remote.StoreProfileDto
import com.foodrescue.app.feature.store.data.remote.SubmissionDto
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import retrofit2.Response
import retrofit2.http.*

/** Admin endpoints (role ADMIN): applications, stores, accounts, complaints, refunds, settlements, policies. */
internal interface AdminApi {
    @GET("api/v1/admin/partner-applications") suspend fun applications(@Query("size") size: Int = 50): PageDto<AdminApplicationSummaryDto>
    @GET("api/v1/admin/partner-applications/{id}") suspend fun application(@Path("id") id: String): AdminApplicationDetailDto
    @POST("api/v1/admin/partner-applications/{id}/decision") suspend fun decideApplication(@Path("id") id: String, @Body body: DecisionDto): AdminApplicationDetailDto

    @GET("api/v1/admin/stores") suspend fun stores(@Query("size") size: Int = 50): PageDto<AdminStoreSummaryDto>
    @GET("api/v1/admin/stores/{id}") suspend fun store(@Path("id") id: String): AdminStoreDetailDto
    @POST("api/v1/admin/stores/{id}/status") suspend fun storeStatus(@Path("id") id: String, @Body body: StoreStatusDto): AdminStoreDetailDto
    @POST("api/v1/admin/sale-batches/{id}/block") suspend fun blockBatch(@Path("id") id: String, @Body body: ReasonBodyDto): Response<Unit>

    @GET("api/v1/admin/accounts") suspend fun accounts(@Query("size") size: Int = 50): PageDto<AdminAccountSummaryDto>
    @GET("api/v1/admin/accounts/{id}") suspend fun account(@Path("id") id: String): AdminAccountDetailDto
    @POST("api/v1/admin/accounts/{id}/status") suspend fun accountStatus(@Path("id") id: String, @Body body: AccountStatusDto): AdminAccountDetailDto

    @GET("api/v1/admin/complaints") suspend fun complaints(@Query("size") size: Int = 50): PageDto<AdminComplaintSummaryDto>
    @GET("api/v1/admin/complaints/{id}") suspend fun complaint(@Path("id") id: String): AdminComplaintDetailDto
    @POST("api/v1/admin/complaints/{id}/request-info") suspend fun requestInfo(@Path("id") id: String, @Body body: NoteDto): AdminComplaintDetailDto
    @POST("api/v1/admin/complaints/{id}/decide") suspend fun decideComplaint(@Path("id") id: String, @Header(IDEMPOTENCY_HEADER) key: String,
        @Body body: ComplaintDecisionDto): AdminComplaintDetailDto

    @GET("api/v1/admin/refund-requests") suspend fun refunds(@Query("size") size: Int = 50): PageDto<RefundRequestDto>
    @GET("api/v1/admin/refund-requests/{id}") suspend fun refund(@Path("id") id: String): RefundRequestDto
    @POST("api/v1/admin/refund-requests/{id}/approve") suspend fun approveRefund(@Path("id") id: String, @Body body: RefundApproveDto): RefundRequestDto
    @POST("api/v1/admin/refund-requests/{id}/confirm") suspend fun confirmRefund(@Path("id") id: String, @Body body: RefundConfirmDto): RefundRequestDto
    @POST("api/v1/admin/refund-requests/{id}/fail") suspend fun failRefund(@Path("id") id: String, @Body body: NoteDto): RefundRequestDto

    @GET("api/v1/admin/finance/settlements") suspend fun settlements(@Query("size") size: Int = 50): PageDto<AdminSettlementDto>
    @GET("api/v1/admin/finance/settlements/{id}") suspend fun settlement(@Path("id") id: String): AdminSettlementDetailDto
    @POST("api/v1/admin/finance/settlements/draft") suspend fun draftSettlement(@Body body: SettlementDraftDto): AdminSettlementDetailDto
    @POST("api/v1/admin/finance/settlements/{id}/confirm") suspend fun confirmSettlement(@Path("id") id: String): Response<Unit>
    @POST("api/v1/admin/finance/settlements/{id}/payouts") suspend fun createPayout(@Path("id") id: String, @Body body: CreatePayoutDto): PayoutDto
    @POST("api/v1/admin/finance/payouts/{id}/verify") suspend fun verifyPayout(@Path("id") id: String, @Body body: VerifyPayoutDto): PayoutDto
    @POST("api/v1/admin/finance/payouts/{id}/fail") suspend fun failPayout(@Path("id") id: String, @Body body: ReasonBodyDto): PayoutDto
    /** Reveals the full account number and is audited (PAYOUT_ACCOUNT_REVEALED): call only when recording a payout. */
    @GET("api/v1/admin/finance/stores/{storeId}/payout-accounts/active-for-payout") suspend fun payoutAccount(@Path("storeId") storeId: String): AdminPayoutAccountDto
    @GET("api/v1/admin/finance/stores/{storeId}/payout-accounts") suspend fun payoutAccounts(@Path("storeId") storeId: String): PayoutAccountHistoryDto

    @GET("api/v1/admin/financial-policies") suspend fun policies(): List<PolicyDto>
    @POST("api/v1/admin/financial-policies") suspend fun publishPolicy(@Body body: PolicyWriteDto): PolicyDto
}

@Serializable internal data class AdminApplicationSummaryDto(val id: String, val storeId: String, val storeName: String, val applicant: AccountSummaryDto,
    val revision: Int = 1, val status: String, val submittedAt: String)
@Serializable internal data class AdminApplicationDetailDto(val id: String, val revision: Int = 1, val status: String, val submittedAt: String,
    val reviewedAt: String? = null, val reviewReason: String? = null, val applicant: AccountSummaryDto, val submission: SubmissionDto)
@Serializable internal data class DecisionDto(val decision: String, val reason: String? = null)
@Serializable internal data class AdminStoreSummaryDto(val id: String, val name: String, val status: String, val owner: AccountSummaryDto,
    val statusChangedAt: String? = null, val createdAt: String)
@Serializable internal data class StoreHistoryDto(val action: String, val occurredAt: String, val actorRole: String = "")
@Serializable internal data class AdminStoreDetailDto(val profile: StoreProfileDto, val owner: AccountSummaryDto,
    val recentHistory: List<StoreHistoryDto> = emptyList(), val orderCounts: JsonObject? = null)
@Serializable internal data class StoreStatusDto(val action: String, val reason: String, val existingOrderHandling: String? = null)
@Serializable internal data class ReasonBodyDto(val reason: String)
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
    val refundRequests: List<RefundRequestDto> = emptyList())
@Serializable internal data class AdminComplaintSummaryDto(val id: String, val orderId: String, val status: String, val createdAt: String,
    val storeName: String = "", val customerDisplayName: String = "")
@Serializable internal data class ComplaintPaymentDto(val id: String, val status: String = "",
    @Serializable(with = MoneySerializer::class) val refundableAmount: Long = 0)
@Serializable internal data class AdminComplaintDetailDto(val complaint: ComplaintDetailDto, val order: OrderViewDto, val money: OrderMoneyDto,
    val payments: List<ComplaintPaymentDto> = emptyList())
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
    val approvedAt: String? = null, val attempts: List<RefundAttemptDto> = emptyList())
@Serializable internal data class RefundConfirmDto(val bankTransactionId: String, val transferredAt: String, val evidenceFileId: String,
    val note: String? = null)
@Serializable internal data class RefundApproveDto(@Serializable(with = MoneySerializer::class) val amount: Long, val note: String)
@Serializable internal data class AdminSettlementDto(val id: String, val storeId: String, val settlementCode: String = "", val periodStartsAt: String,
    val periodEndsAt: String, val status: String, @Serializable(with = MoneySerializer::class) val payableAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val remainingPayableAmount: Long = 0, val confirmedAt: String? = null)
@Serializable internal data class PayoutDto(val id: String, val settlementId: String = "", @Serializable(with = MoneySerializer::class) val amount: Long = 0,
    val transferReference: String = "", val status: String, val failureReason: String? = null, val transferredAt: String? = null,
    val confirmedAt: String? = null, val note: String? = null)
@Serializable internal data class SettlementLineDto(val id: String, val orderId: String, val orderCode: String = "", val entryType: String = "",
    @Serializable(with = MoneySerializer::class) val amount: Long = 0)
@Serializable internal data class HeldItemDto(val orderId: String, val reason: String, @Serializable(with = MoneySerializer::class) val amount: Long = 0,
    val detail: String = "")
@Serializable internal data class AdminSettlementDetailDto(val id: String, val storeId: String, val settlementCode: String? = null,
    val periodStartsAt: String = "", val periodEndsAt: String = "", val status: String,
    @Serializable(with = MoneySerializer::class) val totalAmount: Long = 0, @Serializable(with = MoneySerializer::class) val payableAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val verifiedPaidAmount: Long = 0,
    @Serializable(with = MoneySerializer::class) val remainingPayableAmount: Long = 0, val confirmedAt: String? = null,
    val snapshotTakenAt: String? = null, val lines: List<SettlementLineDto> = emptyList(), val heldItems: List<HeldItemDto> = emptyList(),
    val unresolvedExceptions: List<HeldItemDto> = emptyList(), val payouts: List<PayoutDto> = emptyList())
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
