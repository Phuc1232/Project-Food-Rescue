package com.foodrescue.app.feature.order.domain

/** T7.3 cancellation requests that need an administrator (pickup already started or handover in progress). */
internal enum class CancellationRequestStatus { SUBMITTED, NEEDS_INFO, APPROVED, REJECTED, WITHDRAWN, UNKNOWN;
    val open: Boolean get() = this == SUBMITTED || this == NEEDS_INFO }

internal data class CancellationRequest(
    val id: String, val orderId: String, val status: CancellationRequestStatus, val reason: String,
    val requestedAtMillis: Long, val reviewNote: String? = null, val reviewedAtMillis: Long? = null,
    val approvedRefundAmount: Long? = null, val storeFault: Boolean = false, val initiator: String = "CUSTOMER",
)

/**
 * Server view of how the customer may cancel one order: immediately (before pickup), through a reviewed request,
 * or not at all ([blockedReason]); [requests] are newest first.
 */
internal data class CancellationOutlook(
    val orderId: String, val orderStatus: String, val cancellableNow: Boolean, val requiresReview: Boolean,
    val blockedReason: String?, val requests: List<CancellationRequest> = emptyList(),
) {
    val open: CancellationRequest? get() = requests.firstOrNull { it.status.open }
    val latest: CancellationRequest? get() = requests.firstOrNull()
    /** A new request may be sent when review is required and no request is still open. */
    val canRequest: Boolean get() = requiresReview && open == null
}

/** Reason text the server accepts (1..1000 characters, not blank). */
internal fun validCancellationRequestReason(text: String) = text.trim().length in 10..1000

internal enum class CancellationDecision { APPROVE, REJECT, REQUEST_INFO }

internal data class AdminCancellationItem(val id: String, val orderCode: String, val customerName: String,
    val status: CancellationRequestStatus, val reason: String, val requestedAtMillis: Long)

internal data class AdminCancellationCase(
    val request: CancellationRequest, val orderCode: String, val orderStatus: String, val customerName: String,
    val storeName: String, val quantity: Int, val total: Long, val verifiedPaid: Long, val refunded: Long,
    val pickupStartMillis: Long, val pickupEndMillis: Long, val incidents: List<String>,
)

/**
 * Checks an approval the way the server does: whole VND between 0 and the verified paid amount; a store fault
 * must refund everything that was verified as paid. Returns the amount, or null when invalid.
 */
internal fun approvedCancellationRefund(case: AdminCancellationCase, text: String, storeFault: Boolean): Long? {
    val amount = text.trim().replace(".", "").replace(",", "").toLongOrNull() ?: return null
    if (amount < 0 || amount > case.verifiedPaid) return null
    if (storeFault && amount != case.verifiedPaid) return null
    return amount
}

internal interface AdminCancellationRepository {
    suspend fun list(): List<AdminCancellationItem>
    suspend fun detail(id: String): AdminCancellationCase
    /** [key] makes a retried decision safe (Idempotency-Key); [refundAmount] is required to approve. */
    suspend fun decide(id: String, decision: CancellationDecision, reason: String, refundAmount: Long?, storeFault: Boolean,
        key: String): AdminCancellationCase
}
