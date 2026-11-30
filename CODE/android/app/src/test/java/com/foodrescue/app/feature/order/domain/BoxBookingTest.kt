package com.foodrescue.app.feature.order.domain

import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class BoxBookingTest {
    private val box = LocalCatalogRepository().getBoxes().first()
    private fun at(hour: Int, minute: Int = 0): Long = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")).apply {
        clear(); set(2026, Calendar.NOVEMBER, 10, hour, minute)
    }.timeInMillis

    @Test fun quantityPolicyAndPickupMustAllBeValid() {
        val now = at(16)
        val draft = BookingDraft(box.id, 1, pickupWindowFor(box, now), false)
        assertEquals(BookingIssue.POLICY_REQUIRED, bookingIssue(draft, box, emptyList(), now))
        assertNull(bookingIssue(draft.copy(accepted = true), box, emptyList(), now))
        assertEquals(BookingIssue.QUANTITY, bookingIssue(draft.copy(quantity = 0, accepted = true), box, emptyList(), now))
        assertEquals(BookingIssue.QUANTITY, bookingIssue(draft.copy(quantity = 5, accepted = true), box, emptyList(), now))
        assertEquals(BookingIssue.SOLD_OUT, bookingIssue(draft, box.copy(remaining = 0), emptyList(), now))
        assertEquals(BookingIssue.PICKUP_STARTED, bookingIssue(draft, box, emptyList(), at(17)))
    }

    @Test fun holdLastsTenMinutesButNeverPastPickupStart() {
        val pickup = pickupWindowFor(box, at(16))
        assertEquals(at(16, 10), holdDeadline(at(16), pickup))
        assertEquals(at(17), holdDeadline(at(16, 55), pickup))
        val held = BoxReservation("one", box.id, 2, pickup, at(16), at(16, 10))
        assertTrue(held.isActive(at(16, 9)))
        assertFalse(held.isActive(at(16, 10)))
        assertEquals(1L, held.remainingSeconds(at(16, 10) - 1))
        assertEquals(0L, held.remainingSeconds(at(16, 10)))
    }

    @Test fun onlyActiveReservationsForTheSamePickupConsumeStock() {
        val pickup = pickupWindowFor(box, at(16))
        val held = BoxReservation("one", box.id, 3, pickup, at(16), at(16, 10))
        assertEquals(1, availableQuantity(box, pickup, listOf(held), at(16, 5)))
        assertEquals(4, availableQuantity(box, pickup, listOf(held), at(16, 10)))
        val tomorrow = PickupWindow(pickup.startMillis + 86400000, pickup.endMillis + 86400000)
        assertEquals(4, availableQuantity(box, tomorrow, listOf(held), at(16, 5)))
    }

    @Test fun anElapsedPickupMovesToAnExplicitNextDayWindow() {
        val today = pickupWindowFor(box, at(16, 59))
        val tomorrow = pickupWindowFor(box, at(17))
        assertEquals(at(17), today.startMillis)
        assertEquals(at(19), today.endMillis)
        assertEquals(86400000L, tomorrow.startMillis - today.startMillis)
    }

    @Test fun totalsUseLongArithmetic() {
        assertEquals(4294967294L, bookingTotal(Int.MAX_VALUE, 2))
    }
}
