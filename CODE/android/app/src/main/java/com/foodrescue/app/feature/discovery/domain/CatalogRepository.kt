package com.foodrescue.app.feature.discovery.domain

import com.foodrescue.app.feature.surprisebox.domain.CatalogBox

internal interface CatalogRepository {
    val supportsServerSearch: Boolean get() = false
    val supportsRemoteMap: Boolean get() = false
    /** Last known catalogue (offline: computed; remote: cache filled by [refresh]). */
    suspend fun search(criteria: CatalogSearch) { refresh(force = true) }
    suspend fun mapStores(bounds: StoreMapBounds): List<com.foodrescue.app.feature.store.domain.PublicStore> = emptyList()
    fun getBoxes(): List<CatalogBox>
    /** Remote catalogues reload from the server (throttled unless [force]); offline ones do nothing. */
    suspend fun refresh(force: Boolean = false) {}
    /** Area preselected in discovery: offline fixtures live in "Quận 1", server results cover the whole city. */
    val defaultDistrict: String get() = "Quận 1"
    /** Box with its full details (remote: GET /surprise-boxes/{batchId}); offline catalogues are already complete. */
    suspend fun detail(boxId: Int): CatalogBox? = getBoxes().firstOrNull { it.id == boxId }
}

internal data class CatalogSearch(val query: String = "", val point: com.foodrescue.app.core.common.GeoPoint? = null,
    val filters: DiscoveryFilters = DiscoveryFilters(), val radiusKm: Double = DISCOVERY_RADIUS_KM.toDouble(), val districtCode: String? = null)
internal const val DISCOVERY_RADIUS_KM = 5
internal data class StoreMapBounds(val minLat: Double, val maxLat: Double, val minLng: Double, val maxLng: Double, val districtCode: String? = null)
