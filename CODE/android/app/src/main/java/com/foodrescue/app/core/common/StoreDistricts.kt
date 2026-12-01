package com.foodrescue.app.core.common

import com.foodrescue.app.core.util.searchKey

/** Familiar pickup areas exposed by Discovery and the owner form. */
internal object StoreDistricts {
    const val CITY = "TP. Hồ Chí Minh"
    val labels = listOf("Quận 1", "Quận 3", "Quận 4", "Quận 5", "Quận 6", "Quận 7", "Quận 8", "Quận 10", "Quận 11", "Quận 12",
        "Bình Thạnh", "Bình Tân", "Gò Vấp", "Phú Nhuận", "Tân Bình", "Tân Phú", "Thủ Đức", "Bình Chánh", "Cần Giờ", "Củ Chi", "Hóc Môn", "Nhà Bè")
    private val byCode = labels.associateBy { label ->
        label.searchKey().replace("quan ", "q").replace(' ', '_').uppercase(java.util.Locale.ROOT)
    }
    private val numbered = Regex("""(?:quan|q)[.\s]*0*([1-9][0-9]?)""")
    private val prefix = Regex("""^(?:quan|huyen|thanh pho|tp|q|h)[.\s]+""")
    fun label(code: String?) = byCode[code]
    fun code(label: String) = byCode.entries.firstOrNull { it.value == label }?.key

    fun component(value: String): String? {
        val key = value.trim().searchKey()
        val number = numbered.matchEntire(key)?.groupValues?.get(1)
        val code = if (number != null) "Q$number" else key.replace(prefix, "").trim().replace(Regex("""\s+"""), "_").uppercase(java.util.Locale.ROOT)
        return byCode[code]
    }

    fun fromAddress(address: String) = address.split(',', ';').mapNotNull(::component).distinct().singleOrNull()
}
