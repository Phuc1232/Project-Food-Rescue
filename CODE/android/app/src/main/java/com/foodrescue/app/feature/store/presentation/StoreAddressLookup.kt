package com.foodrescue.app.feature.store.presentation

import com.foodrescue.app.core.common.AddressMatch
import com.foodrescue.app.core.common.LocationSource
import com.foodrescue.app.core.common.StoreDistricts
import com.foodrescue.app.core.util.searchKey
import com.foodrescue.geography.HcmWards
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

private const val CITY = "Thành phố Hồ Chí Minh, Việt Nam"
private val wardPrefix = Regex("""^(?:phuong|xa|thi tran|dac khu|[px])(?=[.\s\d])[.\s]*""")
private val districtPrefix = Regex("""^(?:quan|huyen|thanh pho|thi xa|tp|[qh])(?=[.\s\d])[.\s]*""")
private val roadPrefix = Regex("""^(?:duong\s+|d\.\s*)""")
private fun wardKey(name: String) = name.trim().searchKey().replaceFirst(wardPrefix, "").trimStart('0')
private fun districtKey(name: String) = name.trim().searchKey().replaceFirst(districtPrefix, "").trimStart('0')
private fun roadKey(name: String) = name.trim().searchKey().replaceFirst(roadPrefix, "").trim()
private fun AddressMatch.parts() = label.split(',', ';').map(String::trim)

internal fun AddressMatch.reportedWard(): String? {
    val components = parts()
    return components.firstOrNull { wardPrefix.containsMatchIn(it.searchKey()) }
        ?: ward?.takeIf(String::isNotBlank)
        ?: components.drop(1).firstNotNullOfOrNull { part ->
            if (part in HcmWards.districts) null
            else HcmWards.entries.firstOrNull { wardKey(it.name) == part.searchKey() }?.name
        }
}

internal fun AddressMatch.sameWard(expected: String): Boolean {
    if (expected.isBlank()) return true
    val reported = reportedWard()
    if (reported != null) return wardKey(reported) == wardKey(expected)
    return parts().any { it.searchKey() == wardKey(expected) }
}

private fun AddressMatch.districtRank(expected: String): Int {
    if (expected.isBlank()) return 0
    val reported = parts().firstOrNull { StoreDistricts.component(it) != null || it in HcmWards.districts }
        ?: district?.takeIf(String::isNotBlank) ?: return 0
    return if (districtKey(reported) == districtKey(expected)) 1 else -1
}

private fun AddressMatch.sameRoad(input: String): Boolean {
    val road = street?.let(::roadKey)?.takeIf(String::isNotEmpty) ?: return false
    val name = roadKey(input.trim().substringAfter(' ', input))
    return name == road || roadKey(input) == road
}

private fun AddressMatch.sameHouse(input: String): Boolean {
    val number = houseNumber?.trim()?.takeIf(String::isNotEmpty) ?: return false
    return input.trim().substringBefore(' ').equals(number, ignoreCase = true) && sameRoad(input)
}

internal fun matchesHouse(street: String, ward: String, match: AddressMatch, district: String = "") =
    match.sameHouse(street) && match.sameWard(ward) && match.districtRank(district) >= 0

internal data class StoreAddressResults(val matches: List<AddressMatch>, val areaOnly: Boolean = false)

internal suspend fun findStoreAddresses(source: LocationSource, street: String, ward: String, district: String): StoreAddressResults {
    fun query(vararg parts: String) = parts.filter(String::isNotBlank).joinToString(", ")
    if (street.isNotBlank()) {
        val first = source.findAddress(query(street, ward, district, CITY))
        val districtConfirmed = first.any { matchesHouse(street, ward, it, district) && it.districtRank(district) == 1 }
        val alternatives = if (districtConfirmed || district.isBlank() || ward.isBlank()) emptyList()
            else coroutineScope {
                // Providers may index the same street under either modern wards or legacy districts.
                listOf(query(street, ward, CITY), query(street, district, CITY))
                    .map { async { source.findAddress(it) } }.awaitAll().flatten()
            }
        val ranked = (first + alternatives).sortedWith(
            compareByDescending<AddressMatch> { matchesHouse(street, ward, it, district) }
                .thenByDescending { it.sameHouse(street) }
                .thenByDescending { it.sameRoad(street) }
                .thenByDescending { it.districtRank(district) }
                .thenByDescending { it.sameWard(ward) }
        ).distinctBy { it.point }
        val streetMatches = ranked.filter { match ->
            match.sameRoad(street) || roadKey(match.label.substringBefore(',')) == roadKey(street)
        }
        if (streetMatches.isNotEmpty()) return StoreAddressResults(streetMatches)
    }
    val area = if (ward.isNotBlank()) source.findAddress(query(ward, CITY))
        else if (district.isNotBlank()) source.findAddress(query(district, CITY)) else emptyList()
    return StoreAddressResults(area.sortedByDescending { it.districtRank(district) }, areaOnly = true)
}
