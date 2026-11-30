package com.foodrescue.app.feature.order.domain

import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.QrPayment
import org.junit.Assert.*
import org.junit.Test

class CancellationTest {
    private val hold = BoxReservation("order", 1, 2, PickupWindow(10_000, 20_000), 1_000, 5_000, 39_000)
    private val paid = hold.copy(payment = QrPayment("FR123456789ABC", 78_000, PaymentStatus.SUCCEEDED, 2_000))

    @Test fun fullRefundUsesPaidSnapshotUntilJustBeforePickup() {
        val quote = cancellationQuote(paid, 9_999)
        assertTrue(quote.canCancel)
        assertEquals(78_000L, quote.amount)
        assertEquals(10_000L, quote.deadlineMillis)
    }

    @Test fun exactPickupStartRequiresReviewInsteadOfAutomaticCancellation() {
        assertEquals(CancellationIssue.PICKUP_STARTED, cancellationQuote(paid, 10_000).issue)
        assertFalse(cancellationQuote(paid, 10_000).canCancel)
    }

    @Test fun unpaidCollectedAndAlreadyCancelledOrdersAreNotEligible() {
        assertEquals(CancellationIssue.NOT_PAID, cancellationQuote(hold, 3_000).issue)
        assertEquals(CancellationIssue.COLLECTED, cancellationQuote(paid.copy(collectedAtMillis = 2_500), 3_000).issue)
        assertEquals(CancellationIssue.ALREADY_CANCELLED, cancellationQuote(paid.copy(cancelledAtMillis = 2_500), 3_000).issue)
    }
}
