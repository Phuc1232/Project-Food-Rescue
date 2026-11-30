package com.foodrescue.app.feature.finance.domain

internal data class FinanceAmount(val label: String, val amount: Long)
internal data class FinanceLedgerEntry(val id: String, val type: String, val amount: Long, val atMillis: Long,
    val adjustmentOf: String? = null)
internal data class OrderLedger(val orderId: String, val orderCode: String, val balanced: Boolean,
    val amounts: List<FinanceAmount>, val entries: List<FinanceLedgerEntry>)
internal data class PaymentReference(val id: String, val reference: String, val amount: Long, val status: String)
internal data class PaymentOrderMoney(val orderCode: String, val status: String, val amounts: List<FinanceAmount>, val payments: List<PaymentReference> = emptyList())
internal data class PaymentInspection(val payment: AdminPayment, val money: PaymentOrderMoney? = null, val ledger: OrderLedger? = null)
internal data class LedgerReconciliation(val scanned: Int, val created: Int, val skipped: Int)
internal data class FinanceOrderOption(val id: String, val code: String)
internal data class OwnerSettlementOption(val id: String, val code: String, val status: String, val payable: Long)
internal data class OwnerSettlementDetail(val id: String, val code: String, val status: String, val startsAt: Long, val endsAt: Long,
    val amounts: List<FinanceAmount>, val orders: List<FinanceOrderOption>, val lines: List<FinanceAmount>, val holds: List<String>, val payouts: List<String>)
internal data class OwnerFinanceIndex(val orders: List<FinanceOrderOption>, val settlements: List<OwnerSettlementOption>)
internal data class OwnerHistoryEvent(val action: String, val atMillis: Long, val actor: String, val changes: List<String>)
internal interface OwnerFinanceDetailsRepository {
    suspend fun index(): OwnerFinanceIndex
    suspend fun ledger(orderId: String): OrderLedger
    suspend fun settlement(id: String): OwnerSettlementDetail
    suspend fun history(): List<OwnerHistoryEvent>
}
