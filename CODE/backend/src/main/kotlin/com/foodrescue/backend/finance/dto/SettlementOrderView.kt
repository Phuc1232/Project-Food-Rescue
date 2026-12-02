package com.foodrescue.backend.finance.dto

import java.math.BigDecimal
import java.util.UUID

/** Amounts attributed to this order in this settlement, including signed ledger adjustments. */
data class SettlementOrderView(
    val orderId: UUID,
    val orderCode: String,
    val quantity: Int,
    val includesSale: Boolean,
    val grossAmount: BigDecimal,
    val commissionBps: Int,
    val commissionAmount: BigDecimal,
    val refundedAmount: BigDecimal,
    val noShowAmount: BigDecimal,
    val storeAdjustmentAmount: BigDecimal,
    val storeAmount: BigDecimal
)
