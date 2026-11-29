package com.foodrescue.app.feature.payment.domain

internal enum class PaymentStatus { READY, PROCESSING, SUCCEEDED, FAILED, EXPIRED }

internal data class QrPayment(
    val reference: String,
    val amount: Long,
    val status: PaymentStatus,
    val updatedAtMillis: Long,
    /** Remote: VietQR payload to draw as the QR image, and the payOS checkout page. */
    val qrPayload: String? = null,
    val checkoutUrl: String? = null,
    val transferDescription: String? = null,
) {
    init { require(reference.isNotBlank() && amount > 0 && updatedAtMillis >= 0) }
}
