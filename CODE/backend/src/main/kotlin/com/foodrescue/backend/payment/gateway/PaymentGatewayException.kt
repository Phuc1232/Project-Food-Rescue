// AC-04,05 (T6.1): PaymentGatewayException responsibility.
package com.foodrescue.backend.payment.gateway

/**
 * Typed provider failure. Messages never contain credentials or signatures (BR-T61-02). [providerCode] is the provider's own result code
 * when it answered (payOS `code`, e.g. "231" = a payment link already exists for this order code); decisions use it, never the message text.
 */
class PaymentGatewayException(val kind: Kind, message: String, cause: Throwable? = null, val providerCode: String? = null) : RuntimeException(message, cause) {
    enum class Kind { NOT_CONFIGURED, TIMEOUT, NETWORK, REJECTED, UNAVAILABLE, INVALID_RESPONSE }

    val isMissingLink: Boolean get() = kind == Kind.REJECTED && providerCode == PAYOS_LINK_NOT_FOUND

    companion object {
        /** payOS: "Đơn thanh toán đã tồn tại". */
        const val PAYOS_LINK_EXISTS = "231"
        const val PAYOS_LINK_NOT_FOUND = "101"
    }
}
