package com.foodrescue.app.feature.store.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.finance.data.remote.toDomain
import com.foodrescue.app.feature.finance.domain.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal class RemoteOwnerFinanceDetailsRepository(private val api: OwnerApi, private val context: OwnerContext) : OwnerFinanceDetailsRepository {
    override suspend fun index(): OwnerFinanceIndex = coroutineScope {
        val store = context.requireStore()
        val orders = async { allPages(key = { it: com.foodrescue.app.feature.order.data.remote.OrderSummaryDto -> it.id }) { api.orders(store, page = it) } }
        val settlements = async { allPages(key = SettlementSummaryDto::id) { api.settlements(store, page = it) } }
        OwnerFinanceIndex(orders.await().map { FinanceOrderOption(it.id, it.orderCode) },
            settlements.await().map { OwnerSettlementOption(it.id, it.settlementCode.ifBlank { "Đối soát ${it.id.takeLast(8)}" }, it.status, it.payableAmount) })
    }
    override suspend fun ledger(orderId: String): OrderLedger = apiCall { api.orderLedger(context.requireStore(), orderId) }.toDomain()
    override suspend fun settlement(id: String): OwnerSettlementDetail {
        val d = apiCall { api.settlementDetail(context.requireStore(), id) }
        return OwnerSettlementDetail(d.id, d.settlementCode ?: "Đối soát ${d.id.takeLast(8)}", d.status, parseInstantMillis(d.periodStartsAt), parseInstantMillis(d.periodEndsAt),
            listOf("Tổng phát sinh" to d.totalAmount, "Được chi trả" to d.payableAmount, "Thu hồi" to d.recoveryAmount,
                "Thu hồi chuyển tiếp" to d.carriedOverRecoveryAmount, "Đã chi xác minh" to d.verifiedPaidAmount,
                "Lệnh chi đang chờ" to d.pendingPayoutAmount, "Còn phải chi" to d.remainingPayableAmount).map { FinanceAmount(it.first, it.second) },
            d.lines.map { FinanceOrderOption(it.orderId, it.orderCode.ifBlank { "Đơn ${it.orderId.takeLast(8)}" }) }.distinctBy { it.id },
            d.lines.map { FinanceAmount("${it.orderCode} · ${com.foodrescue.app.feature.account.data.remote.RemoteAdminSettlementRepository.entryLabel(it.entryType)}", it.amount) },
            (d.heldItems + d.unresolvedExceptions).distinct().map { "${com.foodrescue.app.feature.account.data.remote.RemoteAdminSettlementRepository.holdLabel(it.reason)} · ${it.detail} · ${it.amount} đ" },
            d.payouts.map { "${it.transferReference} · ${it.status} · ${it.amount} đ" + (it.failureReason?.let { reason -> " · $reason" } ?: "") })
    }
    override suspend fun history(): List<OwnerHistoryEvent> = allPages(key = { it: OwnerHistoryDto -> "${it.occurredAt}:${it.action}:${it.after}" }) {
        api.history(context.requireStore(), page = it)
    }.map { row ->
        val before = row.before as? JsonObject
        val after = row.after as? JsonObject
        val fields = mapOf("name" to "Tên cửa hàng", "address" to "Địa chỉ", "description" to "Giới thiệu", "status" to "Trạng thái",
            "contactPhone" to "Điện thoại", "latitude" to "Vĩ độ", "longitude" to "Kinh độ", "reason" to "Lý do")
        val changes = fields.mapNotNull { (key, label) ->
            val old = before?.get(key); val next = after?.get(key)
            if (old == next || next == null) null else "$label: ${(old as? JsonPrimitive)?.contentOrNull.orEmpty()} → ${(next as? JsonPrimitive)?.contentOrNull.orEmpty()}"
        }
        OwnerHistoryEvent(row.action, parseInstantMillis(row.occurredAt), row.actorRole, changes)
    }.sortedByDescending { it.atMillis }
}
