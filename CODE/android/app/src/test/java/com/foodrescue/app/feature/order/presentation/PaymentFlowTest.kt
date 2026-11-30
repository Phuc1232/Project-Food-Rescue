package com.foodrescue.app.feature.order.presentation

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.discovery.domain.CatalogRepository
import com.foodrescue.app.feature.payment.domain.*
import org.junit.Assert.*
import org.junit.Test

class PaymentFlowTest {
    private var now = 1794301200000L
    private var boxes = LocalCatalogRepository().getBoxes()
    private var result = PaymentResult.CONFIRMED
    private var calls = 0
    private val catalog = object : CatalogRepository { override fun getBoxes() = boxes }
    private val payments = PaymentRepository { payment ->
        assertEquals(78000L, payment.amount)
        calls++
        result
    }
    private fun model(saved: SavedStateHandle = SavedStateHandle()) = BookingViewModel(saved, catalog, payments) { now }
    private fun reserve(vm: BookingViewModel): String {
        vm.prepare(1); vm.changeQuantity(1); vm.acceptPolicy(true)
        return vm.confirm()!!
    }
    private fun finish(vm: BookingViewModel) { now += 2500; vm.refreshTime() }

    @Test fun paymentUsesFullPriceSnapshotAndReopeningKeepsSameReference() {
        val vm = model(); val id = reserve(vm)
        boxes = boxes.map { it.copy(price = 90000) }
        assertTrue(vm.openPayment(id))
        val payment = vm.state.reservations.single().payment!!
        assertEquals(78000L, payment.amount)
        assertEquals(PaymentStatus.READY, payment.status)
        now += 10000
        assertTrue(vm.openPayment(id))
        assertEquals(payment, vm.state.reservations.single().payment)
    }

    @Test fun duplicateChecksDoNotRestartProcessingOrCreateAnotherPayment() {
        val vm = model(); val id = reserve(vm); vm.openPayment(id)
        vm.checkPayment(id)
        val started = vm.state.reservations.single().payment!!
        now += 1000; vm.checkPayment(id)
        assertEquals(started, vm.state.reservations.single().payment)
        vm.release(id)
        assertEquals(1, vm.state.reservations.size)
        finish(vm)
        assertTrue(vm.state.reservations.single().isPaid)
        assertEquals(1, calls)
        vm.checkPayment(id); vm.refreshTime()
        assertEquals(1, calls)
    }

    @Test fun failedCheckCanRetryWithoutChangingAmountReferenceOrDeadline() {
        val vm = model(); val id = reserve(vm); vm.openPayment(id)
        val before = vm.state.reservations.single()
        result = PaymentResult.UNAVAILABLE
        vm.checkPayment(id); finish(vm)
        assertEquals(PaymentStatus.FAILED, vm.state.reservations.single().payment!!.status)
        result = PaymentResult.CONFIRMED
        vm.checkPayment(id); finish(vm)
        val after = vm.state.reservations.single()
        assertTrue(after.isPaid)
        assertEquals(before.expiresAtMillis, after.expiresAtMillis)
        assertEquals(before.payment!!.reference, after.payment!!.reference)
        assertEquals(78000L, after.payment!!.amount)
        vm.release(id)
        assertEquals(1, vm.state.reservations.size)
    }

    @Test fun exactExpiryWinsOverPendingCheckAndCannotRestartPayment() {
        val vm = model(); val id = reserve(vm); vm.openPayment(id); vm.checkPayment(id)
        now = vm.state.reservations.single().expiresAtMillis
        vm.refreshTime()
        assertEquals(PaymentStatus.EXPIRED, vm.state.reservations.single().payment!!.status)
        vm.checkPayment(id)
        assertEquals(0, calls)
        vm.prepare(1, reset = true)
        assertFalse(vm.state.draft!!.accepted)
        assertEquals(4, vm.state.available)
    }

    @Test fun paidReservationStaysPaidAfterHoldDeadlineAndStillUsesStock() {
        val vm = model(); val id = reserve(vm); vm.openPayment(id); vm.checkPayment(id); finish(vm)
        now = vm.state.reservations.single().expiresAtMillis + 1000
        vm.refreshTime()
        assertTrue(vm.state.reservations.single().isPaid)
        assertNull(vm.prepare(1, reset = true))
        assertEquals(2, vm.state.available)
    }

    @Test fun processingAndPaidStateSurviveRecreationWithoutDuplicatingVerification() {
        val saved = SavedStateHandle(); val first = model(saved); val id = reserve(first)
        first.openPayment(id); first.checkPayment(id)
        val restored = model(saved)
        assertEquals(PaymentStatus.PROCESSING, restored.state.reservations.single().payment!!.status)
        finish(restored)
        val paid = model(saved)
        assertTrue(paid.state.reservations.single().isPaid)
        assertEquals(78000L, paid.state.reservations.single().total)
        paid.refreshTime()
        assertEquals(1, calls)
        paid.clear()
        assertTrue(model(saved).state.reservations.isEmpty())
    }

    @Test fun bookingOnlySavedRecordsUpgradeWithoutLosingTheExistingHold() {
        val saved = SavedStateHandle()
        saved["booking.holds.v1"] = arrayListOf("old-hold|1|2|${now + 3600000}|${now + 7200000}|$now|${now + 600000}")
        val vm = model(saved)
        assertTrue(vm.openPayment("old-hold"))
        assertEquals(78000L, vm.state.reservations.single().payment!!.amount)
        assertEquals(now + 600000, vm.state.reservations.single().expiresAtMillis)
    }

    @Test fun unknownOrReleasedHoldCannotStartAPayment() {
        val vm = model()
        assertFalse(vm.openPayment("missing"))
        vm.checkPayment("missing")
        val id = reserve(vm); vm.release(id)
        assertFalse(vm.openPayment(id))
        assertEquals(0, calls)
    }
}
