package com.foodrescue.app.feature.store.domain

import com.foodrescue.geography.HcmWards
import com.foodrescue.app.core.common.StoreDistricts
import com.foodrescue.app.core.util.searchKey
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.common.PickupLocation

internal enum class StoreReviewStatus { DRAFT, PENDING, APPROVED, CHANGES_REQUIRED }
internal enum class StoreField { NAME, CATEGORY, CONTACT, PHONE, ADDRESS, AREA, DESCRIPTION, OPEN, CLOSE, LOCATION, EMAIL, DISTRICT }
internal enum class PayoutField { BANK, HOLDER, NUMBER }

internal data class OwnerStoreProfile(
    val name: String = "",
    val category: String = "Tiệm bánh",
    val contactName: String = "",
    val phone: String = "",
    val address: String = "",
    val area: String = "",
    val description: String = "",
    val opensAt: String = "07:00",
    val closesAt: String = "21:00",
    val location: GeoPoint? = null,
    val contactEmail: String = "",
    val district: String = "",
) {
    val fullAddress: String get() = listOf(address, area, district, "TP. Hồ Chí Minh").filter { it.isNotBlank() }.distinct().joinToString(", ")
    val pickupLocation: PickupLocation? get() = location?.let { PickupLocation(it.latitude, it.longitude, fullAddress) }
    fun normalized() = copy(name = name.trim(), contactName = contactName.trim(), phone = phone.trim(),
        address = address.trim(), area = area.trim(), description = description.trim(),
        opensAt = opensAt.trim(), closesAt = closesAt.trim(), contactEmail = contactEmail.trim())
}

/** The API's address includes the ward (if known), familiar district and city. */
internal data class StoreAddressFields(val street: String, val ward: String, val district: String) {
    companion object {
        fun from(address: String): StoreAddressFields {
            val district = address.split(',').map(String::trim).lastOrNull { it in HcmWards.districts }
                ?: StoreDistricts.fromAddress(address).orEmpty()
            val parts = address.split(',').map(String::trim).filter { part ->
                part.isNotBlank() && (district.isEmpty() || (part != district && StoreDistricts.component(part) != district)) &&
                    part.searchKey().replace(Regex("[. ]"), "") !in setOf("tphcm", "tphochiminh", "thanhphohochiminh", "hochiminh")
            }
            val ward = if (parts.size > 1) parts.last() else ""
            val street = if (parts.size > 1) parts.dropLast(1) else parts
            return StoreAddressFields(street.joinToString(", "), ward, district)
        }
    }
}

internal data class StorePayoutAccount(val bank: String = "", val holder: String = "", val number: String = "",
    /** Remote: false while the administrator has not verified this version (payouts wait); null when unknown (offline). */
    val verified: Boolean? = null) {
    val maskedNumber: String get() = if (number.length > 4) "•••• " + number.takeLast(4) else "••••"
    fun normalized() = copy(bank = bank.trim(), holder = holder.trim().uppercase(java.util.Locale.ROOT), number = number.trim())
}

internal data class OwnerStore(
    val profile: OwnerStoreProfile = OwnerStoreProfile(),
    val status: StoreReviewStatus = StoreReviewStatus.DRAFT,
    val submittedAtMillis: Long? = null,
    val reviewNote: String = "",
    val payout: StorePayoutAccount? = null,
    val revision: Long = 0,
    val reviewHistory: List<StoreReviewEvent> = emptyList(),
    val governance: StoreGovernance = StoreGovernance(),
    val profileChanges: List<StoreProfileChange> = emptyList(),
    val applicationStatus: String? = null,
)

internal val storeCategories = listOf("Tiệm bánh", "Nhà hàng", "Quán ăn", "Cà phê & đồ uống", "Thực phẩm & tạp hóa")
