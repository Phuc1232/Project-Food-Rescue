package com.foodrescue.app.feature.store.domain

internal interface OwnerStoreDrafts {
    suspend fun load(): OwnerStore
    suspend fun saveDraft(profile: OwnerStoreProfile): OwnerStore
}

internal interface OwnerStoreRepository : OwnerStoreDrafts {
    val documentDraft: ApplicationDocumentDraft? get() = null
    /** [documents]: required application documents by type (BUSINESS_REGISTRATION, FOOD_SAFETY) → chosen file URI. */
    suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String> = emptyMap()): OwnerStore
    suspend fun updateProfile(profile: OwnerStoreProfile): OwnerStore
    suspend fun updatePayout(payout: StorePayoutAccount): OwnerStore
    suspend fun cancelProfileChange(id: String): OwnerStore = error("No remote profile change request")
}
