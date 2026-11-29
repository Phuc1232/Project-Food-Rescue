package com.foodrescue.app.feature.notification.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.notification.domain.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.http.*
import java.math.BigDecimal

/** T8.2 inbox: newest first, size 1..50; reading is per notification or all at once. */
internal interface NotificationApi {
    @GET("api/v1/notifications") suspend fun list(@Query("page") page: Int, @Query("size") size: Int): PageDto<NotificationDto>
    @GET("api/v1/notifications/unread-count") suspend fun unreadCount(): UnreadCountDto
    @POST("api/v1/notifications/{id}/read") suspend fun read(@Path("id") id: String): NotificationDto
    @POST("api/v1/notifications/read-all") suspend fun readAll(): ReadAllDto
}

@Serializable internal data class NotificationDto(val id: String, val orderId: String? = null, val type: String = "", val eventCode: String? = null,
    val title: String? = null, val payload: JsonElement? = null, val status: String = "", val createdAt: String, val readAt: String? = null)
@Serializable internal data class UnreadCountDto(val unreadCount: Long = 0)
@Serializable internal data class ReadAllDto(val updatedCount: Int = 0)

internal class RemoteNotificationRepository(private val api: NotificationApi) : NotificationRepository {
    override suspend fun unreadCount(): Long = apiCall { api.unreadCount() }.unreadCount

    override suspend fun page(page: Int, size: Int): NotificationPage {
        val result = apiCall { api.list(page, size.coerceIn(1, 50)) }
        return NotificationPage(result.content.map(::map), result.page, !result.isLast)
    }

    override suspend fun markRead(id: String): AppNotification = map(apiCall { api.read(id) })

    override suspend fun markAllRead(): Int = apiCall { api.readAll() }.updatedCount

    internal fun map(n: NotificationDto): AppNotification {
        val payload = n.payload as? JsonObject
        fun text(key: String) = (payload?.get(key) as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content
        val code = n.eventCode ?: n.type
        return AppNotification(n.id, kindOf(n.type), code, n.title ?: code, parseInstantMillisOrNull(n.createdAt) ?: 0,
            parseInstantMillisOrNull(n.readAt), n.orderId ?: text("orderId"), text("complaintId"),
            text("amount")?.let { runCatching { BigDecimal(it).toLong() }.getOrNull() })
    }

    companion object {
        fun kindOf(type: String) = when (type) {
            "ORDER_PLACED", "ORDER_STATUS", "ORDER_CONFIRMED", "ORDER_CANCELLED" -> NotificationKind.ORDER
            "PAYMENT" -> NotificationKind.PAYMENT; "REFUND" -> NotificationKind.REFUND; "COMPLAINT" -> NotificationKind.COMPLAINT
            "NO_SHOW" -> NotificationKind.NO_SHOW; "STORE_REVIEW" -> NotificationKind.STORE; "SETTLEMENT" -> NotificationKind.SETTLEMENT
            else -> NotificationKind.OTHER
        }
    }
}
