package com.foodrescue.app.feature.store.domain

/** T3.3 admin queue of sensitive store profile changes (name, address, map position). */
internal data class StoreChangeReview(val change: StoreProfileChange, val storeId: String, val storeName: String,
    val requestedBy: String, val requestedByEmail: String, val note: String?, val resolvedBy: String?)

internal interface StoreChangeReviewRepository {
    suspend fun detail(id: String): StoreChangeReview = list().first { it.change.id == id }
    suspend fun list(): List<StoreChangeReview>
    /** Approving applies the proposed values to the store; a 409 means another admin or the owner acted first. */
    suspend fun decide(id: String, approve: Boolean, reason: String): StoreChangeReview
}

internal class StaleStoreChangeReview : IllegalStateException()
