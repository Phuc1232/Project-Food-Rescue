package com.foodrescue.app.feature.store.domain

/** Owner projection of reviewed name/address/location changes; only PENDING requests may be cancelled. */
internal enum class StoreChangeStatus { PENDING, APPROVED, REJECTED, CANCELLED, UNKNOWN }
internal data class StoreChangeValues(val name: String? = null, val address: String? = null,
    val latitude: Double? = null, val longitude: Double? = null)
internal data class StoreProfileChange(val id: String, val status: StoreChangeStatus, val current: StoreChangeValues,
    val proposed: StoreChangeValues, val requestedAtMillis: Long, val resolvedAtMillis: Long?, val reason: String?)
internal class PendingStoreProfileChange : IllegalStateException()
