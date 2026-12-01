// AC-01..06 (T6.2): PaymentRequestService responsibility.
package com.foodrescue.backend.payment.service

import com.foodrescue.backend.common.exception.ApiException
import com.foodrescue.backend.order.repository.CustomerOrderRepository
import com.foodrescue.backend.payment.dto.PaymentRequestView
import com.foodrescue.backend.payment.gateway.*
import com.foodrescue.backend.payment.gateway.PaymentGatewayException.Kind
import com.foodrescue.backend.payment.repository.PaymentRequestRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

data class LinkCreationClaim(val until: Instant, val retry: Boolean)
data class PaymentRequestResult(val view: PaymentRequestView, val created: Boolean)

/**
 * UC-14 steps 1-3 / UC-15. Not transactional on purpose: DB steps run in [PaymentRequestStore], the provider is called between them.
 * After an unclear failure the existing code is looked up at the provider before anything is created again (UC-15 E1).
 */
@Service
class PaymentRequestService(
    private val store: PaymentRequestStore,
    private val gateway: PaymentGateway,
    private val payos: PayOsProperties,
    private val requests: PaymentRequestRepository,
    private val orders: CustomerOrderRepository
) {
    private val log = LoggerFactory.getLogger(PaymentRequestService::class.java)

    fun getOrCreate(customerId: UUID, orderId: UUID): PaymentRequestResult {
        val r = store.reserve(customerId, orderId, gateway.provider)
        val id = r.id!!
        val claim = store.claim(id) ?: return PaymentRequestResult(view(id), false)
        val lease = claim.until
        val code = r.providerOrderCode!!
        val expected = r.expectedAmount.longValueExact()
        try {
            if (claim.retry) {
                val existing = lookupBeforeRetry(code)
                if (existing != null) {
                    store.conflict(id, existing.amountPaid, lease)
                    return PaymentRequestResult(view(id), false)
                }
            }
            val link = gateway.createLink(PaymentLinkRequest(code, expected, description(code), payos.returnUrl, payos.cancelUrl, r.expiresAt))
            if (link.orderCode != code || link.amount != expected || link.status != PaymentLinkStatus.PENDING || link.paymentLinkId.isBlank()) {
                store.conflict(id, null, lease)
                return PaymentRequestResult(view(id), false)
            }
            store.complete(id, link, lease)
            return PaymentRequestResult(view(id), true)
        } catch (failure: PaymentGatewayException) {
            val info = if (failure.providerCode == PaymentGatewayException.PAYOS_LINK_EXISTS) {
                try { gateway.getLink(code) } catch (_: PaymentGatewayException) { null }
            } else lookupBeforeRetry(code)
            if (info != null || failure.providerCode == PaymentGatewayException.PAYOS_LINK_EXISTS) {
                // An unbound request has no proof an existing link was issued to this order.
                store.conflict(id, info?.amountPaid, lease)
                return PaymentRequestResult(view(id), false)
            }
            if (failure.kind == Kind.REJECTED) {
                store.fail(id, lease)
                throw ApiException(502, "PAYMENT_PROVIDER_REJECTED", "Payment link creation was refused")
            }
            log.warn("Unconfirmed payment link for request {}: {}", id, failure.kind)
            throw ApiException(503, "PAYMENT_PROVIDER_UNAVAILABLE", "Payment link creation has not been confirmed")
        } finally {
            store.releaseClaim(id, lease)
        }
    }

    private fun lookupBeforeRetry(code: Long): PaymentLinkInfo? = try {
        gateway.getLink(code)
    } catch (failure: PaymentGatewayException) {
        if (failure.isMissingLink) null
        else throw ApiException(503, "PAYMENT_PROVIDER_UNAVAILABLE", "Payment link status has not been confirmed")
    }

    @Transactional(readOnly = true)
    fun current(customerId: UUID, orderId: UUID): PaymentRequestView {
        val order = orders.findById(orderId).orElse(null)?.takeIf { it.customer.id == customerId } ?: notFound()
        val r = requests.findFirstByOrderIdAndLinkReviewTrueAndReviewResolvedFalseOrderByCreatedAtDesc(orderId)
            ?: requests.findFirstByOrderIdOrderByCreatedAtDesc(order.id!!) ?: notFound()
        return PaymentRequestStore.toView(r)
    }


    /** Built by the store inside its own transaction (self-invocation would bypass @Transactional here). */
    private fun view(id: UUID): PaymentRequestView = store.view(id)

    private fun notFound(): Nothing = throw ApiException(404, "NOT_FOUND", "Resource not found")

    companion object {
        const val CHECKOUT = "https://pay.payos.vn/web/"
        /** payOS: at most 9 characters for bank accounts not linked through payOS. */
        const val MAX_DESCRIPTION = 9

        /**
         * "FR" + code while it fits (codes up to 9 999 999); after that "FR" + upper-case base-36 code, which fits up to 36^7 - 1. Only for
         * people reading the bank statement: matching always uses the numeric orderCode, never this text.
         */
        fun description(code: Long): String = "FR$code".takeIf { it.length <= MAX_DESCRIPTION } ?: "FR" + code.toString(36).uppercase()
    }
}
