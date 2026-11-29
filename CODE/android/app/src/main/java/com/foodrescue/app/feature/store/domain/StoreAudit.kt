package com.foodrescue.app.feature.store.domain

/** UC-76: administrator view of a store's recorded business events (server audit log). */
internal data class StoreAuditEntry(val id: String, val atMillis: Long, val action: String, val entityType: String,
    val actorName: String, val actorRole: String)

/** Object filter of UC-76; [entityType] is the server entity type (null = all). */
internal enum class AuditObject(val label: String, val entityType: String?) {
    ALL("Tất cả", null), MENU("Món & giá", "MENU_ITEM"), DOCUMENT("Tài liệu giá", "PRICE_DOCUMENT"), BATCH("Đợt bán", "SALE_BATCH"),
    BOX("Hộp", "PHYSICAL_BOX"), ORDER("Đơn hàng", "CUSTOMER_ORDER"), PAYMENT("Thanh toán", "PAYMENT"), REFUND("Hoàn tiền", "REFUND_REQUEST"),
    COMPLAINT("Khiếu nại", "COMPLAINT"), STORE("Cửa hàng", "STORE"), STAFF("Nhân viên", "STAFF_ASSIGNMENT"),
}
internal enum class AuditPeriod(val label: String, val days: Long?) { DAYS_7("7 ngày", 7), DAYS_30("30 ngày", 30), ALL("Tất cả", null) }

internal data class AuditFilter(val target: AuditObject = AuditObject.ALL, val period: AuditPeriod = AuditPeriod.DAYS_30, val actor: String = "")

/** UC-75: listed price history and the prices kept in packed boxes, for one menu item. */
internal data class MenuPriceChange(val previous: Long, val next: Long, val atMillis: Long, val by: String, val reason: String)
internal data class PackedPrice(val unitPrice: Long, val boxCount: Long, val quantity: Long, val lastPackedAtMillis: Long,
    val differsFromListed: Boolean, val delta: Long)
internal data class MenuPriceAudit(val itemId: String, val history: List<MenuPriceChange>, val packed: List<PackedPrice>, val mismatch: Boolean)
