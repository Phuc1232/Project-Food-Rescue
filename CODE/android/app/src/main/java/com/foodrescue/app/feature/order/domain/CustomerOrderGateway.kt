package com.foodrescue.app.feature.order.domain

import com.foodrescue.app.feature.surprisebox.domain.CatalogBox

/**
 * Server-authoritative customer orders (remote mode). Everything returned is already mapped to the app models;
 * the server decides stock, holds, payment confirmation and refunds.
 */
internal interface CustomerOrderGateway {
    suspend fun orders(): List<BoxReservation>
    /** POST /orders with the server policy version the customer accepted; [key] is reused for retries of one intent. */
    suspend fun place(box: CatalogBox, quantity: Int, acceptedPolicyVersion: Long, key: String): BoxReservation
    /** Gets or creates the payment request (QR/checkout) of an unpaid order. */
    suspend fun requestPayment(orderId: String): BoxReservation
    /** Current order, payment, money and pickup code. */
    suspend fun refresh(orderId: String): BoxReservation
    /** Cancel an unpaid hold or a paid order before pickup (refund obligation is created by the server). */
    suspend fun cancel(orderId: String, reason: String, key: String): BoxReservation
}
