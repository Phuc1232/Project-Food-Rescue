// Payment link cleanup: PaymentLinkCanceller responsibility.
package com.foodrescue.backend.payment.service

import com.foodrescue.backend.order.service.UnpaidOrderEnded
import com.foodrescue.backend.payment.gateway.PaymentGateway
import com.foodrescue.backend.payment.gateway.PaymentGatewayException
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionalEventListener
import java.util.UUID
import java.util.concurrent.Executors

/**
 * When an unpaid order ends (customer cancel, hold expiry), closes its live payment request and cancels the provider link right away,
 * so the customer cannot keep paying a dead order for up to one reconciliation interval. Runs after commit on its own thread (the provider
 * call never holds a transaction or slows the caller, CLAUDE.md §5). Best effort: reconciliation still closes anything missed here, and the
 * DB step is the same idempotent [ReconciliationStore.closeIfOrderEnded], so the two never cancel twice.
 */
@Component
class PaymentLinkCanceller(private val store: ReconciliationStore, private val gateway: PaymentGateway) {
    private val log = LoggerFactory.getLogger(PaymentLinkCanceller::class.java)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "payment-link-canceller").apply { isDaemon = true } }

    @TransactionalEventListener
    fun onUnpaidOrderEnded(e: UnpaidOrderEnded) { worker.execute { cancel(e.orderId) } }

    fun cancel(orderId: UUID) {
        try {
            val (requestId, code) = store.liveForOrder(orderId) ?: return
            store.closeIfOrderEnded(requestId)?.let { gateway.cancelBoundLink(code, it) }
        } catch (e: PaymentGatewayException) {
            log.info("Payment link for order {} not cancelled at the provider: {}", orderId, e.kind)   // it expires with the hold anyway
        } catch (e: Exception) {
            log.warn("Payment link cleanup failed for order {}; reconciliation will retry", orderId, e)
        }
    }

    @PreDestroy fun shutdown() { worker.shutdown() }
}

internal fun PaymentGateway.cancelBoundLink(code: Long, boundId: String) {
    val link = getLink(code)
    if (link.orderCode == code && link.paymentLinkId == boundId && link.amountPaid == 0L &&
        link.status == com.foodrescue.backend.payment.gateway.PaymentLinkStatus.PENDING) cancelLink(code, "Order ended")
}
