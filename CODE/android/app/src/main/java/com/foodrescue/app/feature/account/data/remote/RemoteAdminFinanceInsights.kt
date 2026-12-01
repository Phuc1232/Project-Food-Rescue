package com.foodrescue.app.feature.account.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.finance.data.remote.toDomain
import kotlinx.coroutines.*
import com.foodrescue.app.feature.finance.domain.*

/** UC-79: GET /admin/finance/statistics. */
internal class RemoteFinanceStatisticsRepository(private val api: AdminApi) : FinanceStatisticsRepository {
    override suspend fun statistics(storeId: String?, fromMillis: Long?): FinanceStatistics {
        val d = apiCall { api.financeStatistics(storeId, fromMillis?.let(::formatInstant)) }
        return FinanceStatistics(d.totalOrderCount, d.orderCountsByStatus, totals(d.ledger, d.settlementAndHold),
            d.byStore.map { StoreFinanceStats(it.storeId, it.storeName, it.storeStatus, it.totalOrderCount, totals(it.ledger, it.settlementAndHold)) }
                .sortedByDescending { it.totals.completedRevenue })
    }

    override suspend fun stores(): List<SettlementStoreOption> =
        allPages(key = AdminStoreSummaryDto::id) { api.stores(page = it) }.map { SettlementStoreOption(it.id, it.name) }.sortedBy { it.name }

    private fun totals(l: LedgerStatsDto, s: SettlementStatsDto) = FinanceTotals(l.verifiedCollectedAmount, l.verifiedRefundedAmount,
        l.netCashFlowAmount, l.completedOrderGrossRevenue, l.netCommissionAmount, l.totalStoreEntitlementNetAmount, s.heldAmount,
        s.confirmedRemainingPayableAmount, s.pendingPayoutAmount, s.paidOutVerifiedAmount, s.totalEstimatedPayableAmount)
}

/** BR-30: GET /admin/payments, POST …/{id}/assign, POST /admin/payment-reconciliation/run. */
internal class RemoteAdminPaymentRepository(private val api: AdminApi) : AdminPaymentRepository {
    override val supportsLedgerReconciliation: Boolean get() = true
    override suspend fun linkReviews(): List<PaymentLinkReview> = try {
        allPages(key = LinkReviewDto::id) { api.linkReviews(it) }.map {
            PaymentLinkReview(it.id, it.orderCode, it.providerOrderCode, it.expectedAmount, it.observedPaid)
        }
    } catch (failure: ApiException) {
        if (failure.error is ApiError.NotFound) emptyList() else throw failure
    }
    override suspend fun resolveForeignLink(id: String, note: String) = apiCallNoContent { api.resolveForeignLink(id, LinkReviewNoteDto(note)) }
    override suspend fun inspect(id: String): PaymentInspection = coroutineScope {
        val payment = map(apiCall { api.paymentDetail(id) })
        val order = payment.orderId
        if (order == null) return@coroutineScope PaymentInspection(payment)
        val money = async { apiCall { api.orderMoney(order) }.toDomain() }
        val ledger = async { apiCall { api.orderLedger(order) }.toDomain() }
        PaymentInspection(payment, money.await(), ledger.await())
    }
    override suspend fun reconcileLedger(): LedgerReconciliation = apiCall { api.reconcileLedger() }.let {
        LedgerReconciliation(it.eventsScanned, it.entriesCreated, it.entriesSkippedAlreadyPosted)
    }
    override suspend fun list(bucket: PaymentBucket): List<AdminPayment> {
        val codes = if (bucket == PaymentBucket.NEEDS_ACTION) listOf("UNASSIGNED", "RECEIVED") else listOf(bucket.code)
        return codes.flatMap { code -> allPages(maxPages = 5, key = AdminPaymentDto::id) { api.payments(code, page = it) } }
            .distinctBy { it.id }.map(::map).sortedByDescending { it.receivedAtMillis }
    }

    override suspend fun assign(id: String, orderCode: String, note: String): AdminPayment = try {
        map(apiCall { api.assignPayment(id, PaymentAssignDto(orderCode.trim().take(64), note.trim().take(1000))) })
    } catch (failure: ApiException) { if (failure.error is ApiError.Conflict) throw PaymentAlreadyAssigned() else throw failure }

    override suspend fun reconcile(): ReconciliationSummary = apiCall { api.reconcilePayments() }
        .let { ReconciliationSummary(it.checked, it.expiredRequests, it.ordersReleased, it.missingWebhook, it.providerErrors) }

    private fun map(p: AdminPaymentDto) = AdminPayment(p.id, p.providerTransactionId, p.providerOrderCode, p.orderCode, p.amount, p.status,
        p.bucket, parseInstantMillisOrNull(p.receivedAt) ?: 0L, parseInstantMillisOrNull(p.verifiedAt), p.refundReason, p.orderId)
}
