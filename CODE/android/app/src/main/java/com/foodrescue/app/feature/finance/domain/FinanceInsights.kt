package com.foodrescue.app.feature.finance.domain

/** UC-79 period presets (server filter on order/ledger time). */
internal enum class StatsPeriod(val label: String, val days: Long?) {
    DAYS_7("7 ngày", 7), DAYS_30("30 ngày", 30), THIS_MONTH("Tháng này", null), ALL("Toàn thời gian", null)
}

internal data class FinanceTotals(
    val collected: Long = 0, val refunded: Long = 0, val netCash: Long = 0, val completedRevenue: Long = 0,
    val netCommission: Long = 0, val storeEntitlement: Long = 0, val held: Long = 0, val remainingPayable: Long = 0,
    val pendingPayout: Long = 0, val paidOut: Long = 0, val estimatedPayable: Long = 0,
)
internal data class StoreFinanceStats(val storeId: String, val name: String, val status: String, val orders: Long, val totals: FinanceTotals)
internal data class FinanceStatistics(val totalOrders: Long, val ordersByStatus: Map<String, Long>, val totals: FinanceTotals,
    val byStore: List<StoreFinanceStats>)

/** UC-79: administrator financial statistics (server only). [storeId] null = all stores; [fromMillis] null = no lower bound. */
internal interface FinanceStatisticsRepository {
    suspend fun statistics(storeId: String?, fromMillis: Long?): FinanceStatistics
    suspend fun stores(): List<SettlementStoreOption>
}

/** BR-30 / UC-14 E1–E2: incoming payments, including those that match no order or need a check. */
internal enum class PaymentBucket(val label: String, val code: String?) {
    NEEDS_ACTION("Cần xử lý", null), REFUND_PENDING("Đang hoàn", "REFUND_PENDING"), REFUNDED("Đã hoàn", "REFUNDED"),
    APPLIED("Đã áp dụng", "APPLIED"), ALL("Tất cả", null)
}
internal data class AdminPayment(val id: String, val reference: String, val providerOrderCode: Long?, val orderCode: String?,
    val amount: Long, val status: String, val bucket: String, val receivedAtMillis: Long, val verifiedAtMillis: Long?, val refundReason: String?, val orderId: String? = null) {
    /** Only a payment matching no order and waiting for review can be assigned (server rule). */
    val assignable: Boolean get() = orderCode == null && status == "REQUIRES_REVIEW"
}
internal data class ReconciliationSummary(val checked: Int, val expiredRequests: Int, val ordersReleased: Int, val missingWebhook: Int,
    val providerErrors: Int)

internal data class PaymentLinkReview(val id: String, val orderCode: String, val providerOrderCode: Long,
    val expectedAmount: Long, val observedPaid: Long?)

internal interface AdminPaymentRepository {
    suspend fun linkReviews(): List<PaymentLinkReview> = emptyList()
    suspend fun resolveForeignLink(id: String, note: String): Unit = throw UnsupportedOperationException()
    suspend fun inspect(id: String): PaymentInspection = PaymentInspection(list(PaymentBucket.ALL).first { it.id == id })
    val supportsLedgerReconciliation: Boolean get() = false
    suspend fun reconcileLedger(): LedgerReconciliation = throw UnsupportedOperationException()
    suspend fun list(bucket: PaymentBucket): List<AdminPayment>
    /** Links a payment to the order whose code the administrator checked and opens a refund obligation for it; [note] explains the evidence. */
    suspend fun assign(id: String, orderCode: String, note: String): AdminPayment
    /** Asks payOS for the latest state of open payment requests now (instead of waiting for the scheduled job). */
    suspend fun reconcile(): ReconciliationSummary
}
internal class PaymentAlreadyAssigned : IllegalStateException()

/** UC-48: what the store is entitled to, what is held and why. */
internal data class EntitlementSummary(val salesEligible: Long = 0, val noShowEligible: Long = 0, val totalEligible: Long = 0,
    val heldNoShow: Long = 0, val heldDisputed: Long = 0, val totalHeld: Long = 0, val forfeitedNoShow: Long = 0)
internal data class EntitlementItem(val id: String, val orderCode: String, val type: String, val gross: Long, val adjustment: Long,
    val net: Long, val status: String, val holdReason: String?, val atMillis: Long)
internal data class StoreEntitlements(val summary: EntitlementSummary, val items: List<EntitlementItem>)
internal enum class EntitlementStatus(val label: String) {
    ALL("Tất cả"), ELIGIBLE("Đủ điều kiện"), HELD("Đang giữ"), DISPUTED("Tranh chấp"), SETTLED("Đã đối soát"), FORFEITED("Không được nhận")
}
internal interface StoreEntitlementRepository {
    suspend fun load(status: EntitlementStatus, fromMillis: Long?): StoreEntitlements
}
