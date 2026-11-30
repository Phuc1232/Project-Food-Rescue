package com.foodrescue.app.feature.finance.data.remote

import com.foodrescue.app.core.network.MoneySerializer
import com.foodrescue.app.core.network.parseInstantMillis
import com.foodrescue.app.feature.finance.domain.*
import kotlinx.serialization.Serializable

@Serializable internal data class LedgerEntryDto(val id: String, val type: String,
    @Serializable(with = MoneySerializer::class) val amount: Long, val occurredAt: String, val originalEntryId: String? = null)
@Serializable internal data class OrderLedgerDto(val orderId: String, val orderCode: String, val balanced: Boolean,
    @Serializable(with = MoneySerializer::class) val collectedVerified: Long,
    @Serializable(with = MoneySerializer::class) val refundedVerified: Long,
    @Serializable(with = MoneySerializer::class) val netCollected: Long,
    @Serializable(with = MoneySerializer::class) val grossCommission: Long,
    @Serializable(with = MoneySerializer::class) val commissionAdjustment: Long,
    @Serializable(with = MoneySerializer::class) val netCommission: Long,
    @Serializable(with = MoneySerializer::class) val grossStorePayable: Long,
    @Serializable(with = MoneySerializer::class) val storeAdjustment: Long,
    @Serializable(with = MoneySerializer::class) val netStorePayable: Long,
    @Serializable(with = MoneySerializer::class) val grossNoShowCompensation: Long,
    @Serializable(with = MoneySerializer::class) val noShowAdjustment: Long,
    @Serializable(with = MoneySerializer::class) val netNoShowCompensation: Long,
    @Serializable(with = MoneySerializer::class) val netAllocated: Long, val entries: List<LedgerEntryDto>)
internal fun OrderLedgerDto.toDomain() = OrderLedger(orderId, orderCode, balanced,
    listOf("Đã thu xác minh" to collectedVerified, "Đã hoàn xác minh" to refundedVerified, "Thu ròng" to netCollected,
        "Hoa hồng gốc" to grossCommission, "Điều chỉnh hoa hồng" to commissionAdjustment, "Hoa hồng ròng" to netCommission,
        "Cửa hàng hưởng gốc" to grossStorePayable, "Điều chỉnh cửa hàng" to storeAdjustment, "Cửa hàng hưởng ròng" to netStorePayable,
        "Bồi thường No-show gốc" to grossNoShowCompensation, "Điều chỉnh No-show" to noShowAdjustment,
        "Bồi thường No-show ròng" to netNoShowCompensation, "Tổng phân bổ" to netAllocated).map { FinanceAmount(it.first, it.second) },
    entries.map { FinanceLedgerEntry(it.id, it.type, it.amount, parseInstantMillis(it.occurredAt), it.originalEntryId) })
@Serializable internal data class LedgerReconcileDto(val eventsScanned: Int, val entriesCreated: Int, val entriesSkippedAlreadyPosted: Int)
@Serializable internal data class AdminOrderMoneyDto(val orderId: String, val orderCode: String, val orderStatus: String,
    @Serializable(with = MoneySerializer::class) val totalAmount: Long,
    @Serializable(with = MoneySerializer::class) val received: Long,
    @Serializable(with = MoneySerializer::class) val applied: Long,
    @Serializable(with = MoneySerializer::class) val refundPending: Long,
    @Serializable(with = MoneySerializer::class) val refunded: Long, val payments: List<com.foodrescue.app.feature.account.data.remote.AdminPaymentDto> = emptyList())
internal fun AdminOrderMoneyDto.toDomain() = PaymentOrderMoney(orderCode, orderStatus,
    listOf("Giá trị đơn" to totalAmount, "Đã nhận" to received, "Áp dụng cho đơn" to applied,
        "Chờ hoàn" to refundPending, "Đã hoàn" to refunded).map { FinanceAmount(it.first, it.second) },
    payments.map { PaymentReference(it.id, it.providerTransactionId, it.amount, it.status) })
