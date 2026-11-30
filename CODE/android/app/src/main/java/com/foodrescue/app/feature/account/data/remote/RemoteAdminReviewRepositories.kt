package com.foodrescue.app.feature.account.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.order.data.remote.toCancellationRequest
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.store.domain.*

/** T7.3 admin queue of customer cancellation requests that need review (pickup already started). */
internal class RemoteAdminCancellationRepository(private val api: AdminApi) : AdminCancellationRepository {
    override suspend fun list(): List<AdminCancellationItem> =
        allPages(key = AdminCancellationSummaryDto::id) { api.cancellations(page = it) }.map { s ->
            AdminCancellationItem(s.id, s.orderCode, s.customerName,
                CancellationRequestStatus.entries.firstOrNull { it.name == s.status } ?: CancellationRequestStatus.UNKNOWN,
                s.reason, parseInstantMillisOrNull(s.requestedAt) ?: 0L)
        }.sortedWith(compareByDescending<AdminCancellationItem> { it.status.open }.thenByDescending { it.requestedAtMillis })

    override suspend fun detail(id: String): AdminCancellationCase = map(apiCall { api.cancellation(id) })

    override suspend fun decide(id: String, decision: CancellationDecision, reason: String, refundAmount: Long?, storeFault: Boolean,
                                key: String): AdminCancellationCase =
        map(apiCall { api.decideCancellation(id, key, CancellationDecisionDto(decision.name, reason.trim().take(1000),
            refundAmount.takeIf { decision == CancellationDecision.APPROVE }, storeFault && decision == CancellationDecision.APPROVE)) })

    private fun map(d: AdminCancellationDetailDto) = AdminCancellationCase(d.request.toCancellationRequest(), d.order.orderCode,
        d.order.status, "", d.order.storeName, d.order.quantity, d.order.totalAmount, d.money.verifiedPaid, d.money.refunded,
        parseInstantMillisOrNull(d.order.pickupStartsAt) ?: 0L, parseInstantMillisOrNull(d.order.pickupEndsAt) ?: 0L,
        d.incidents.map { it.reason + if (it.customerArrived) " (khách đã tới)" else "" })
}

/** T3.3 admin queue of store name/address/location changes. */
internal class RemoteStoreChangeReviewRepository(private val api: AdminApi) : StoreChangeReviewRepository {
    override suspend fun detail(id: String): StoreChangeReview = map(apiCall { api.storeChangeDetail(id) })
    override suspend fun list(): List<StoreChangeReview> =
        allPages(key = { it: AdminStoreChangeDto -> it.request.id }) { api.storeChanges(page = it) }.map(::map)
            .sortedWith(compareByDescending<StoreChangeReview> { it.change.status == StoreChangeStatus.PENDING }
                .thenByDescending { it.change.requestedAtMillis })

    override suspend fun decide(id: String, approve: Boolean, reason: String): StoreChangeReview = try {
        map(apiCall { api.decideStoreChange(id, StoreChangeDecisionDto(if (approve) "APPROVE" else "REJECT",
            reason.trim().take(2000).ifBlank { null })) })
    } catch (failure: ApiException) { if (failure.error is ApiError.Conflict) throw StaleStoreChangeReview() else throw failure }

    private fun map(d: AdminStoreChangeDto): StoreChangeReview {
        val r = d.request
        fun com.foodrescue.app.feature.store.data.remote.StoreChangeValuesDto.values() = StoreChangeValues(name, address, latitude, longitude)
        return StoreChangeReview(StoreProfileChange(r.id, StoreChangeStatus.entries.find { it.name == r.status } ?: StoreChangeStatus.UNKNOWN,
            r.current.values(), r.proposed.values(), parseInstantMillis(r.requestedAt), parseInstantMillisOrNull(r.resolvedAt), r.resolutionReason),
            d.store.id, d.store.name, d.requestedBy.displayName, d.requestedBy.email.orEmpty(), r.note, d.resolvedBy?.displayName)
    }
}
