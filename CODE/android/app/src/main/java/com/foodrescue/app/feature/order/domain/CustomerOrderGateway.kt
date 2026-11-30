package com.foodrescue.app.feature.order.domain

import com.foodrescue.app.feature.surprisebox.domain.CatalogBox

/**
 * Server-authoritative customer orders (remote mode). Everything returned is already mapped to the app models;
 * the server decides stock, holds, payment confirmation and refunds.
 */
internal interface CustomerOrderGateway {
    suspend fun preview(box: CatalogBox, quantity: Int): BookingPreview? = null
    suspend fun orders(): List<BoxReservation>
    /** POST /orders with the server policy version the customer accepted; [key] is reused for retries of one intent. */
    suspend fun place(box: CatalogBox, quantity: Int, acceptedPolicyVersion: Long, key: String): BoxReservation
    /** Gets or creates the payment request (QR/checkout) of an unpaid order. */
    suspend fun requestPayment(orderId: String): BoxReservation
    /** Current order, payment, money and pickup code. */
    suspend fun refresh(orderId: String): BoxReservation
    /** Cancel an unpaid hold or a paid order before pickup (refund obligation is created by the server). */
    suspend fun cancel(orderId: String, reason: String, key: String): BoxReservation
    /** Whether the order can be cancelled now, needs a reviewed request, or not at all, with its requests. */
    suspend fun cancellationOutlook(orderId: String): CancellationOutlook = throw UnsupportedOperationException()
    /** Sends a cancellation request for review; [key] is reused when retrying the same intent. */
    suspend fun requestCancellation(orderId: String, reason: String, key: String): CancellationOutlook = throw UnsupportedOperationException()
    /** Answers an administrator's request for information (request status NEEDS_INFO). */
    suspend fun supplementCancellation(orderId: String, requestId: String, reason: String): CancellationOutlook = throw UnsupportedOperationException()
    suspend fun requestCancellationWithEvidence(orderId: String, reason: String, key: String, uris: List<String>): CancellationOutlook =
        requestCancellation(orderId, reason, key)
    suspend fun supplementCancellationWithEvidence(orderId: String, requestId: String, reason: String, uris: List<String>): CancellationOutlook =
        supplementCancellation(orderId, requestId, reason)
    /** Withdraws an open request; the order stays as it is. */
    suspend fun withdrawCancellation(orderId: String, requestId: String): CancellationOutlook = throw UnsupportedOperationException()
}

internal data class BookingPreview(val boxId: Int, val quantity: Int, val available: Int, val unitPrice: Int, val total: Long,
    val minimumValue: Int, val pickup: PickupWindow, val address: String, val safetyWarnings: String,
    val holdMinutes: Long, val terms: com.foodrescue.app.feature.finance.domain.FinancialTerms)
