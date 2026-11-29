package com.foodrescue.app.feature.store.data.remote

import com.foodrescue.app.core.network.apiCall
import com.foodrescue.app.core.network.formatInstant
import com.foodrescue.app.core.network.parseInstantMillisOrNull
import com.foodrescue.app.feature.finance.domain.*

/** UC-48: GET /stores/{id}/finance/entitlements for the owner's store (all pages, newest first). */
internal class RemoteStoreEntitlementRepository(private val api: OwnerApi, private val context: OwnerContext) : StoreEntitlementRepository {
    override suspend fun load(status: EntitlementStatus, fromMillis: Long?): StoreEntitlements {
        val store = context.requireStore()
        val from = fromMillis?.let(::formatInstant)
        val first = apiCall { api.entitlements(store, status.name, from) }
        val items = first.items.content.toMutableList()
        var page = 1
        while (page < first.items.totalPages && page < MAX_PAGES) { items += apiCall { api.entitlements(store, status.name, from, page) }.items.content; page++ }
        val s = first.summary
        return StoreEntitlements(EntitlementSummary(s.salesPayableEligibleAmount, s.noShowCompensationEligibleAmount, s.totalEligibleToSettleAmount,
            s.heldNoShowAmount, s.heldDisputedSalesAmount, s.totalHeldAmount, s.forfeitedNoShowAmount),
            items.distinctBy { it.ledgerEntryId }.map { EntitlementItem(it.ledgerEntryId, it.orderCode, it.type, it.grossAmount, it.adjustmentAmount,
                it.netAmount, it.eligibilityStatus, it.holdReason, parseInstantMillisOrNull(it.occurredAt) ?: 0L) }.sortedByDescending { it.atMillis })
    }
    private companion object { const val MAX_PAGES = 20 }
}
