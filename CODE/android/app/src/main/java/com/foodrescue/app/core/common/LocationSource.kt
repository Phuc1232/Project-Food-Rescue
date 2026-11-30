package com.foodrescue.app.core.common

internal data class AddressMatch(val point: GeoPoint, val label: String, val houseNumber: String?, val street: String?,
    val ward: String? = null, val district: String? = null)

internal interface LocationSource {
    fun isEnabled(): Boolean
    suspend fun currentPoint(): GeoPoint?
    suspend fun findAddress(query: String): List<AddressMatch> = emptyList()
    suspend fun addressAt(point: GeoPoint): AddressMatch? = null
    suspend fun areaName(point: GeoPoint): String? = null
}
