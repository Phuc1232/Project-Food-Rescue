package com.foodrescue.app.feature.discovery.domain

import com.foodrescue.app.feature.surprisebox.domain.CatalogBox

internal interface CatalogRepository {
    /** Last known catalogue (offline: computed; remote: cache filled by [refresh]). */
    fun getBoxes(): List<CatalogBox>
    /** Remote catalogues reload from the server (throttled unless [force]); offline ones do nothing. */
    suspend fun refresh(force: Boolean = false) {}
    /** Area preselected in discovery: offline fixtures live in "Quận 1", server results cover the whole city. */
    val defaultDistrict: String get() = "Quận 1"
    /** Box with its full details (remote: GET /surprise-boxes/{batchId}); offline catalogues are already complete. */
    suspend fun detail(boxId: Int): CatalogBox? = getBoxes().firstOrNull { it.id == boxId }
}
