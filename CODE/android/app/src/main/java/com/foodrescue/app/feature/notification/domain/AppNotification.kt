package com.foodrescue.app.feature.notification.domain

internal enum class NotificationKind { ORDER, PAYMENT, REFUND, COMPLAINT, NO_SHOW, STORE, SETTLEMENT, OTHER }

/** Inbox entry (T8.2). [code] is the server event code (REFUND_SUCCEEDED…); [amount] comes from the payload when present. */
internal data class AppNotification(val id: String, val kind: NotificationKind, val code: String, val title: String,
    val createdAtMillis: Long, val readAtMillis: Long? = null, val orderId: String? = null, val complaintId: String? = null,
    val amount: Long? = null) {
    val unread: Boolean get() = readAtMillis == null
    val target: NotificationTarget? get() = when {
        complaintId != null -> NotificationTarget.Complaint(complaintId, orderId)
        orderId != null -> NotificationTarget.Order(orderId)
        else -> null
    }
}

/** Where tapping a notification leads; each role decides which screen shows it. */
internal sealed interface NotificationTarget {
    data class Order(val orderId: String) : NotificationTarget
    data class Complaint(val complaintId: String, val orderId: String?) : NotificationTarget
}

internal data class NotificationPage(val items: List<AppNotification>, val page: Int, val hasMore: Boolean)

internal interface NotificationRepository {
    suspend fun unreadCount(): Long
    suspend fun page(page: Int, size: Int = PAGE_SIZE): NotificationPage
    suspend fun markRead(id: String): AppNotification
    suspend fun markAllRead(): Int
    companion object { const val PAGE_SIZE = 20 }
}
