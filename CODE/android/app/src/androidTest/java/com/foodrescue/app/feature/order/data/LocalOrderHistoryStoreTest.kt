package com.foodrescue.app.feature.order.data

import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import com.foodrescue.app.feature.refund.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class LocalOrderHistoryStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun historyRoundTripsAllStatesAndUsesTheSameNormalizedAccount() {
        val email = "qa-${UUID.randomUUID()}@example.com"
        val store = LocalOrderHistoryStore(context, email)
        try {
            val base = BoxReservation("base", 1, 2, PickupWindow(10_000, 20_000), 1_000, 5_000, 39_000)
            val paid = base.copy(id = "paid", payment = QrPayment("FR123456789ABC", 78_000, PaymentStatus.SUCCEEDED, 3_000))
            val orders = listOf(base, paid, paid.copy(id = "collected", collectedAtMillis = 12_000),
                base.copy(id = "cancelled", cancelledAtMillis = 2_000),
                base.copy(id = "expired", payment = QrPayment("FREXPIRED", 78_000, PaymentStatus.EXPIRED, 5_000)))
            store.save(orders)
            val restored = LocalOrderHistoryStore(context, "  ${email.uppercase()}  ").load()
            assertEquals(orders, restored)
            assertEquals("FR123456789ABC", restored[1].pickupCode(4_000))
            assertNull(restored[2].pickupCode(13_000))
        } finally { store.save(emptyList()) }
    }

    @Test fun accountsCannotReadOrOverwriteEachOthersHistory() {
        val first = LocalOrderHistoryStore(context, "first-${UUID.randomUUID()}@example.com")
        val second = LocalOrderHistoryStore(context, "second-${UUID.randomUUID()}@example.com")
        try {
            val order = BoxReservation("isolated", 1, 1, PickupWindow(10_000, 20_000), 1_000, 5_000, 39_000)
            first.save(listOf(order))
            assertTrue(second.load().isEmpty())
            second.save(listOf(order.copy(id = "other")))
            assertEquals(listOf(order), first.load())
        } finally { first.save(emptyList()); second.save(emptyList()) }
    }

    @Test fun paidCancellationKeepsPaymentAndRefundSeparateAfterRecreation() {
        val email = "cancel-${UUID.randomUUID()}@example.com"
        val store = LocalOrderHistoryStore(context, email)
        try {
            val paid = BoxReservation("cancelled-paid", 1, 2, PickupWindow(10_000, 20_000), 1_000, 5_000, 39_000,
                QrPayment("FR123456789ABC", 78_000, PaymentStatus.SUCCEEDED, 2_000), cancelledAtMillis = 3_000,
                cancellationReason = CancellationReason.OTHER, cancellationNote = "Ghi chú | tiếng Việt\nxuống dòng",
                refund = OrderRefund(78_000, RefundStatus.FAILED, 3_000, 5_000))
            store.save(listOf(paid))
            val restored = LocalOrderHistoryStore(context, email).load().single()
            assertEquals(paid, restored)
            assertTrue(restored.isPaid)
            assertNull(restored.pickupCode(6_000))
            assertFalse(restored.occupiesStock(6_000))
        } finally { store.save(emptyList()) }
    }
}
