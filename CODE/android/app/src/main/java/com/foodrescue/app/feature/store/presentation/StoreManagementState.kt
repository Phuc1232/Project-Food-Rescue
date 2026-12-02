package com.foodrescue.app.feature.store.presentation

import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.geography.HcmWard
import com.foodrescue.geography.WardPinResult
import com.foodrescue.geography.WardPinStatus

internal data class WardPinCheck(val ward: HcmWard, val point: GeoPoint, val result: WardPinResult? = null) {
    val message get() = when (result?.status) {
        null -> "Đang kiểm tra phạm vi phường…"
        WardPinStatus.MATCH -> "Vị trí thuộc ${ward.name.replaceFirstChar { it.lowercase() }}."
        WardPinStatus.MISMATCH -> "Ghim đang ở ${result.actualWard}. Hồ sơ đang chọn ${ward.name}."
        WardPinStatus.UNKNOWN -> "Chưa kiểm tra được phạm vi phường."
    }
}

internal enum class StoreSaved { DRAFT, APPLICATION, PROFILE, PAYOUT, CHANGE_CANCELLED }
internal data class StoreManagementState(
    val store: OwnerStore? = null,
    val draft: OwnerStoreProfile = OwnerStoreProfile(),
    val payoutDraft: StorePayoutAccount = StorePayoutAccount(),
    val step: Int = 0,
    val errors: Set<StoreField> = emptySet(),
    val payoutErrors: Set<PayoutField> = emptySet(),
    val accepted: Boolean = false,
    val pinCheck: WardPinCheck? = null,
    val pinConfirmed: Boolean = false,
    val acceptanceError: Boolean = false,
    val busy: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
    val saved: StoreSaved? = null,
    val banks: List<PayoutBank> = emptyList(),
    /** Remote mode: the partner application needs business registration and food safety documents. */
    val requiresDocuments: Boolean = false,
    val uploaded: Set<String> = emptySet(),
    val documentErrors: Set<String> = emptySet(),
    val documents: Map<String, String> = emptyMap(),
) {
    val payoutChanged: Boolean get() {
        val initial = store?.payout.editableDraft()
        val bankChanged = payoutDraft.bank != initial.bank && banks.findBank(initial.bank)?.matches(payoutDraft.bank) != true
        return bankChanged || payoutDraft.holder != initial.holder || payoutDraft.number.isNotEmpty()
    }
}

internal fun StorePayoutAccount?.editableDraft() = this?.copy(number = "") ?: StorePayoutAccount()

internal val requiredStoreDocuments = linkedMapOf("BUSINESS_REGISTRATION" to "Giấy đăng ký kinh doanh", "FOOD_SAFETY" to "Giấy chứng nhận an toàn thực phẩm")

internal val StoreField.label: String get() = when (this) {
    StoreField.NAME -> "Tên cửa hàng"
    StoreField.CATEGORY -> "Loại hình kinh doanh"
    StoreField.CONTACT -> "Người đại diện"
    StoreField.PHONE -> "Số điện thoại"
    StoreField.ADDRESS -> "Số nhà, tên đường"
    StoreField.DISTRICT -> "Quận / huyện"
    StoreField.AREA -> "Phường / xã"
    StoreField.DESCRIPTION -> "Giới thiệu cửa hàng"
    StoreField.OPEN -> "Giờ mở cửa"
    StoreField.CLOSE -> "Giờ đóng cửa"
    StoreField.LOCATION -> "Vị trí trên bản đồ"
    StoreField.EMAIL -> "Email liên hệ cửa hàng (không bắt buộc)"
}

internal val StoreField.errorText: String get() = when (this) {
    StoreField.NAME -> "Nhập tên cửa hàng từ 2 đến 100 ký tự."
    StoreField.CATEGORY -> "Chọn loại hình kinh doanh."
    StoreField.CONTACT -> "Nhập tên người đại diện từ 2 đến 100 ký tự."
    StoreField.PHONE -> "Nhập số di động bắt đầu bằng 03, 05, 07, 08, 09 hoặc dùng mã +84."
    StoreField.ADDRESS -> "Nhập địa chỉ từ 5 đến 180 ký tự."
    StoreField.DISTRICT -> "Chọn khu vực của cửa hàng."
    StoreField.AREA -> "Chọn phường / xã thuộc khu vực cửa hàng."
    StoreField.DESCRIPTION -> "Giới thiệu tối đa 500 ký tự."
    StoreField.OPEN -> "Nhập giờ theo dạng HH:mm, ví dụ 07:00."
    StoreField.CLOSE -> "Nhập giờ hợp lệ và khác giờ mở cửa."
    StoreField.LOCATION -> "Chọn vị trí cửa hàng trên bản đồ."
    StoreField.EMAIL -> "Nhập địa chỉ email liên hệ hợp lệ."
}
