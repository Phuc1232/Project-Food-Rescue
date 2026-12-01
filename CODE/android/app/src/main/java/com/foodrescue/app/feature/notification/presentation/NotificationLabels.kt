package com.foodrescue.app.feature.notification.presentation

import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.notification.domain.AppNotification

/** Vietnamese text for server event codes; unknown codes fall back to the server title. */
internal val AppNotification.headline: String get() = when (code) {
    "ORDER_CREATED" -> "Đã giữ hộp cho bạn"
    "PAYMENT_VERIFIED" -> "Thanh toán thành công"
    "PAYMENT_ASSIGNED", "PAYMENT_REQUIRES_REVIEW" -> "Thanh toán đang được kiểm tra"
    "ORDER_CANCELLED" -> "Đơn hàng đã hủy"
    "CANCELLATION_REQUESTED" -> "Cửa hàng đề nghị hủy đơn"
    "CANCELLATION_SUPPLEMENTED" -> "Yêu cầu hủy được bổ sung"
    "CANCELLATION_WITHDRAWN" -> "Đề nghị hủy đã được rút"
    "HANDOVER_STARTED" -> "Đang bàn giao đơn"
    "HANDOVER_INCIDENT" -> "Sự cố khi bàn giao"
    "ORDER_COMPLETED" -> "Đã nhận hàng"
    "ORDER_PENDING_NO_SHOW" -> "Quá giờ nhận hàng"
    "NO_SHOW_COMPENSATION_ELIGIBLE" -> "Bồi thường do khách không đến"
    "REFUND_APPROVED" -> "Khoản hoàn tiền đã được duyệt"
    "REFUND_RECIPIENT_NEEDED" -> "Bổ sung tài khoản nhận hoàn trong hồ sơ khiếu nại"
    "REFUND_RECIPIENT_CORRECTION" -> "Cần sửa thông tin tài khoản nhận hoàn"
    "REFUND_RECIPIENT_VERIFIED" -> "Đã xác nhận tài khoản nhận hoàn"
    "REFUND_SUCCEEDED" -> "Đã hoàn tiền"
    "REFUND_FAILED" -> "Chuyển khoản hoàn tiền chưa thành công"
    "COMPLAINT_SUBMITTED" -> "Khiếu nại mới"
    "COMPLAINT_RECEIVED" -> "Khiếu nại đã được tiếp nhận"
    "COMPLAINT_SUPPLEMENTED" -> "Khiếu nại được bổ sung"
    "COMPLAINT_INFO_REQUESTED" -> "Cần bổ sung thông tin khiếu nại"
    "COMPLAINT_DECIDED" -> "Đã có kết quả khiếu nại"
    "COMPLAINT_CLOSED" -> "Khiếu nại đã đóng"
    "SETTLEMENT_CONFIRMED" -> "Bảng đối soát đã chốt"
    "STORE_PAYOUT_VERIFIED" -> "Đã chi trả cho cửa hàng"
    "PAYOUT_ACCOUNT_VERIFIED" -> "Tài khoản nhận tiền đã được xác minh"
    else -> title
}

internal val AppNotification.detail: String? get() = amount?.takeIf { it > 0 }?.let { money(it) }
