package com.foodrescue.app.feature.order.presentation

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import com.foodrescue.app.feature.refund.domain.*
import org.junit.Assert.*
import org.junit.Test

class CancellationFlowTest {
    private var now = 1794301200000L
    private var outcome = RefundResult.COMPLETED
    private var refundCalls = 0
    private val refunds = RefundRepository { refundCalls++; outcome }
    private fun model(saved: SavedStateHandle = SavedStateHandle()) = BookingViewModel(
        saved, LocalCatalogRepository(), PaymentRepository { PaymentResult.CONFIRMED }, refunds = refunds, clock = { now })
    private fun paid(vm: BookingViewModel): String {
        vm.prepare(1); vm.changeQuantity(1); vm.acceptPolicy(true)
        val id = vm.confirm()!!; vm.openPayment(id); vm.checkPayment(id)
        now += 2_000; vm.refreshTime()
        vm.prepareCancellation(id); vm.chooseCancellationReason(CancellationReason.CHANGED_PLANS)
        return id
    }

    @Test fun cancellationCreatesOneRefundAndPreservesOriginalSuccessfulPayment() {
        val vm = model(); val id = paid(vm); val original = vm.state.reservations.single().payment
        assertTrue(vm.cancelPaidOrder(id))
        assertFalse(vm.cancelPaidOrder(id))
        val cancelled = vm.state.reservations.single()
        assertEquals(original, cancelled.payment)
        assertEquals(RefundStatus.PROCESSING, cancelled.refund!!.status)
        assertEquals(78_000L, cancelled.refund.amount)
        assertNull(cancelled.pickupCode(now))
        assertFalse(cancelled.occupiesStock(now))
        now += 2_000; vm.refreshTime(); vm.refreshTime()
        assertEquals(RefundStatus.COMPLETED, vm.state.reservations.single().refund!!.status)
        assertEquals(1, refundCalls)
    }

    @Test fun failedRefundCanRetryWithoutChangingAmountOrRequestIdentity() {
        val vm = model(); val id = paid(vm); vm.cancelPaidOrder(id)
        val requested = vm.state.reservations.single().refund!!
        outcome = RefundResult.UNAVAILABLE; now += 2_000; vm.refreshTime()
        assertEquals(RefundStatus.FAILED, vm.state.reservations.single().refund!!.status)
        outcome = RefundResult.COMPLETED; vm.retryRefund(id); vm.retryRefund(id)
        now += 2_000; vm.refreshTime()
        val completed = vm.state.reservations.single().refund!!
        assertEquals(RefundStatus.COMPLETED, completed.status)
        assertEquals(requested.amount, completed.amount)
        assertEquals(requested.requestedAtMillis, completed.requestedAtMillis)
        assertEquals(2, refundCalls)
    }

    @Test fun confirmationRechecksTheDeadlineAndRequiresAReason() {
        val vm = model(); val id = paid(vm)
        vm.chooseCancellationReason(null)
        assertFalse(vm.cancelPaidOrder(id))
        assertEquals(CancellationIssue.REASON_REQUIRED, vm.state.cancellationIssue)
        vm.chooseCancellationReason(CancellationReason.CANNOT_PICKUP)
        now = vm.state.reservations.single().pickup.startMillis
        assertFalse(vm.cancelPaidOrder(id))
        assertEquals(CancellationIssue.PICKUP_STARTED, vm.state.cancellationIssue)
        assertNull(vm.state.reservations.single().refund)
    }

    @Test fun refundAndNotesSurviveSavedStateWithPipesAndNewlines() {
        val saved = SavedStateHandle(); val vm = model(saved); val id = paid(vm)
        vm.changeCancellationNote("Đổi lịch | bận\nXin hủy hộp")
        vm.cancelPaidOrder(id)
        val restored = model(saved)
        assertEquals(vm.state.reservations, restored.state.reservations)
        now += 2_000; restored.refreshTime()
        assertEquals(RefundStatus.COMPLETED, model(saved).state.reservations.single().refund!!.status)
    }
}
