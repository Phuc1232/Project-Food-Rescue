package com.foodrescue.app.feature.order.domain

import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.QrPayment
import org.junit.Assert.*
import org.junit.Test

class OrderTrackingTest {
    private val hold = BoxReservation("12345678-abcd-0000", 1, 2, PickupWindow(10_000, 20_000), 1_000, 5_000, 39_000)
    private val paid = hold.copy(payment = QrPayment("FR12345678ABCD", 78_000, PaymentStatus.SUCCEEDED, 3_000))

    @Test fun paymentReferenceIsThePickupCodeOnlyWhileAwaitingCollection() {
        assertEquals("FR12345678ABCD", hold.reference)
        assertNull(hold.pickupCode(2_000))
        assertEquals(paid.payment!!.reference, paid.pickupCode(3_000))
        assertEquals(paid.payment.reference, paid.pickupCode(19_999))
        assertNull(paid.pickupCode(20_000))
        assertNull(paid.copy(collectedAtMillis = 11_000).pickupCode(12_000))
        assertNull(hold.copy(cancelledAtMillis = 2_000).pickupCode(3_000))
    }

    @Test fun exactHoldDeadlineExpiresUnpaidButNeverMarksPaidAsCollected() {
        assertEquals(OrderStatus.WAITING_PAYMENT, hold.statusAt(4_999))
        assertEquals(OrderStatus.EXPIRED, hold.statusAt(5_000))
        assertEquals(OrderStatus.WAITING_PICKUP, paid.statusAt(5_000))
        assertEquals(OrderStatus.WAITING_PICKUP, paid.statusAt(20_000))
        assertTrue(paid.occupiesStock(20_000))
        assertEquals(OrderStatus.COLLECTED, paid.copy(collectedAtMillis = 11_000).statusAt(12_000))
    }

    @Test fun cancelledOrdersReleaseStockAndCannotResumePayment() {
        val cancelled = hold.copy(cancelledAtMillis = 2_000)
        assertEquals(OrderStatus.CANCELLED, cancelled.statusAt(3_000))
        assertFalse(cancelled.isActive(3_000))
        assertFalse(cancelled.occupiesStock(3_000))
    }

    @Test fun filtersGroupProcessingWithUnpaidAndSortNewestFirst() {
        val processing = hold.copy(id = "processing", createdAtMillis = 2_000,
            payment = QrPayment("FRPROCESSING", 78_000, PaymentStatus.PROCESSING, 2_500))
        val cancelled = hold.copy(id = "cancelled", cancelledAtMillis = 2_000)
        val collected = paid.copy(id = "collected", collectedAtMillis = 2_900)
        val orders = listOf(hold, processing, paid, cancelled, collected)
        assertEquals(listOf(processing, hold), OrderFilter.UNPAID.select(orders, 3_000))
        assertEquals(listOf(paid), OrderFilter.READY_FOR_PICKUP.select(orders, 3_000))
        assertEquals(listOf(collected), OrderFilter.COLLECTED.select(orders, 3_000))
        assertEquals(listOf(cancelled), OrderFilter.CANCELLED.select(orders, 3_000))
        assertEquals(2, OrderFilter.EXPIRED.select(orders, 5_000).size)
    }
}
