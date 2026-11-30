package com.foodrescue.app.feature.order.presentation

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import org.junit.Assert.*
import org.junit.Test

class OrderHistoryTest {
    private var now = 1794301200000L
    private class MemoryHistory : OrderHistoryStore {
        var orders = emptyList<BoxReservation>()
        var writes = 0
        override fun load() = orders
        override fun save(orders: List<BoxReservation>) { this.orders = orders; writes++ }
    }
    private fun model(history: OrderHistoryStore, saved: SavedStateHandle = SavedStateHandle()) =
        BookingViewModel(saved, LocalCatalogRepository(), PaymentRepository { PaymentResult.CONFIRMED }, history) { now }
    private fun reserve(vm: BookingViewModel): String {
        vm.prepare(1); vm.acceptPolicy(true)
        return vm.confirm()!!
    }

    @Test fun paidCodeAndPriceSurviveFreshSessionAndLogout() {
        val store = MemoryHistory(); val first = model(store); val id = reserve(first)
        first.openPayment(id); first.checkPayment(id); now += 2_000; first.refreshTime()
        val paid = first.state.reservations.single()
        first.clear()
        assertTrue(first.state.reservations.isEmpty())
        val restarted = model(store).state.reservations.single()
        assertEquals(paid, restarted)
        assertEquals(paid.payment!!.reference, restarted.pickupCode(now))
        first.restoreHistory()
        assertEquals(paid, first.state.reservations.single())
    }

    @Test fun cancellingKeepsHistoryAndDoesNotReopenItsQr() {
        val store = MemoryHistory(); val vm = model(store); val id = reserve(vm)
        vm.openPayment(id); vm.release(id)
        assertEquals(OrderStatus.CANCELLED, vm.state.reservations.single().statusAt(now))
        assertFalse(vm.openPayment(id))
        vm.checkPayment(id); now += 3_000; vm.refreshTime()
        assertFalse(vm.state.reservations.single().isPaid)
        assertEquals(OrderStatus.CANCELLED, model(store).state.reservations.single().statusAt(now))
        assertNotEquals(id, reserve(vm))
    }

    @Test fun expiredHoldCannotBecomeCancelledAndOtherAccountsHaveNoOrders() {
        val store = MemoryHistory(); val vm = model(store); val id = reserve(vm)
        now = vm.state.reservations.single().expiresAtMillis
        vm.release(id)
        assertEquals(OrderStatus.EXPIRED, vm.state.reservations.single().statusAt(now))
        assertTrue(model(MemoryHistory()).state.reservations.isEmpty())
    }

    @Test fun timerAndFilterDoNotRewriteHistoryAndFilterSurvivesRecreation() {
        val store = MemoryHistory(); val saved = SavedStateHandle(); val vm = model(store, saved)
        reserve(vm); val writes = store.writes
        repeat(5) { now += 1_000; vm.refreshTime() }
        vm.selectFilter(OrderFilter.READY_FOR_PICKUP)
        assertEquals(writes, store.writes)
        assertTrue(vm.state.visibleOrders.isEmpty())
        assertEquals(OrderFilter.READY_FOR_PICKUP, model(store, saved).state.orderFilter)
    }

    @Test fun legacyPaymentRecordMigratesWithTheSameReferenceAndPrice() {
        val saved = SavedStateHandle(); val store = MemoryHistory()
        saved["booking.holds.v1"] = arrayListOf(
            "legacy|1|2|${now + 3_600_000}|${now + 7_200_000}|${now - 3_000}|${now + 600_000}|35000|FRLEGACY12345|70000|SUCCEEDED|${now - 1_000}")
        val restored = model(store, saved).state.reservations.single()
        assertEquals("FRLEGACY12345", restored.pickupCode(now))
        assertEquals(70_000L, restored.total)
        assertEquals(restored, model(store).state.reservations.single())
    }

    @Test fun foregroundReloadAcceptsCollectionWithoutReturningPaidStock() {
        val store = MemoryHistory(); val vm = model(store); val id = reserve(vm)
        vm.openPayment(id); vm.checkPayment(id); now += 2_000; vm.refreshTime()
        val paid = vm.state.reservations.single()
        now = paid.pickup.startMillis + 1_000
        store.save(listOf(paid.copy(collectedAtMillis = now)))
        vm.restoreHistory()
        val collected = vm.state.reservations.single()
        assertEquals(OrderStatus.COLLECTED, collected.statusAt(now))
        assertNull(collected.pickupCode(now))
        assertTrue(collected.occupiesStock(now))
    }
}
