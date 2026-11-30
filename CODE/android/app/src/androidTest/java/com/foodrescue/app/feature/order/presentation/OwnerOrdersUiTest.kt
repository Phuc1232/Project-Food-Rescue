package com.foodrescue.app.feature.order.presentation

import android.graphics.Bitmap
import android.view.View
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.refund.domain.OrderRefund
import com.foodrescue.app.feature.refund.domain.RefundStatus
import com.foodrescue.app.feature.payment.domain.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class OwnerOrdersUiTest {
    @get:Rule val compose = createComposeRule()
    private var host: View? = null
    private val now = 1_800_000_000_000L
    private val box = CatalogBox(-10, "Tiệm Bánh An Nhiên", BoxCategory.BAKERY, "Hộp bánh cuối ngày", 49000, 120000, 5,
        "17:00 – 19:00", "Bánh tươi", "Sữa", "Bàn Cờ", 0, 17, "AN", storeId = -10000, batchId = "batch")
    private fun order(id: String = "order-a", paid: Boolean = true) = BoxReservation(id, box.id, 2,
        PickupWindow(now + 600000, now + 7200000), now - 1000, now + 500000, 49000,
        if (paid) QrPayment("FR" + id, 98000, PaymentStatus.SUCCEEDED, now) else null, boxSnapshot = box)
    private class MemoryOrders(var orders: List<BoxReservation>) : OwnerOrderRepository {
        var failLoad = false; var failSubmit = false; var calls = 0
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun load(): List<BoxReservation> { check(!failLoad); return orders }
        override suspend fun requestCancellation(draft: OwnerCancellationDraft): List<BoxReservation> {
            calls++; gate?.await(); check(!failSubmit)
            orders = orders.map { order ->
                if (order.id != draft.orderId) order else {
                    val at = order.createdAtMillis + 1000
                    order.copy(cancelledAtMillis = at, refund = OrderRefund(order.total, RefundStatus.PROCESSING, at, at))
                }
            }
            return orders
        }
    }
    private fun open(repo: MemoryOrders, saved: SavedStateHandle = SavedStateHandle()): OwnerOrdersViewModel {
        val vm = OwnerOrdersViewModel(saved, repo) { now }
        compose.runOnIdle { runBlocking { vm.refresh() } }
        compose.setContent {
            val view = LocalView.current
            SideEffect { host = view }
            FoodRescueTheme { OwnerOrdersRoute("Tiệm Bánh An Nhiên", vm) }
        }
        return vm
    }
    private fun shot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        File(instrumentation.targetContext.getExternalFilesDir(null), "owner-orders-$name.png").outputStream().use {
            val frame = compose.onRoot().captureToImage().asAndroidBitmap()
            (if (name == "keyboard") instrumentation.uiAutomation.takeScreenshot() else frame).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    @Test fun listSearchAndFiltersAreStateDriven() {
        val repo = MemoryOrders(listOf(order(), order("unpaid", false)))
        val vm = open(repo)
        compose.onNodeWithContentDescription("Tìm đơn hàng").performScrollTo().performTextInput("khongtimthay")
        compose.onNodeWithText("Không có đơn phù hợp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Xóa bộ lọc").performScrollTo().performClick()
        compose.runOnIdle { vm.filter(OwnerOrderFilter.UNPAID) }
        compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .performScrollToNode(hasText(order("unpaid", false).reference))
        compose.onNodeWithText(order("unpaid", false).reference).assertIsDisplayed()
        compose.onNodeWithText("FRorder-a").assertDoesNotExist()
    }
    @Test fun publicStoreShowsItsPublishedBoxAndOpensItsDetail() {
        val store = com.foodrescue.app.feature.store.domain.PublicStore(box.storeId, box.store, "Tiệm bánh", "", "0901234567",
            "Bàn Cờ", "07:00", "21:00", com.foodrescue.app.core.common.PickupLocation(10.77, 106.69, "47 Nguyễn Thượng Hiền"))
        var selected: Int? = null
        compose.setContent { FoodRescueTheme {
            com.foodrescue.app.feature.store.presentation.PublicStoreDetailScreen(store, {}, {}, listOf(box)) { selected = it }
        } }
        compose.onNodeWithText(box.name).performScrollTo().performClick()
        assertEquals(box.id, selected)
        compose.onNodeWithText("Chưa có đợt bán").assertDoesNotExist()
    }
    @Test fun storeCancellationRequiresConfirmationThenShowsCancelledOrder() {
        val repo = MemoryOrders(listOf(order()))
        val vm = open(repo)
        compose.runOnIdle { vm.open("order-a") }
        compose.onNodeWithText("Yêu cầu hủy đơn").performClick()
        compose.onNodeWithText("Xem lại yêu cầu").performClick()
        compose.onNodeWithText("Chọn lý do không thể cung cấp hàng.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Không đủ thực phẩm").performScrollTo().performClick()
        compose.onNodeWithText("Xem lại yêu cầu").performClick()
        compose.onNodeWithText("Xác nhận hủy đơn ngay?").assertIsDisplayed()
        assertEquals(0, repo.calls)
        compose.onNodeWithText("Gửi yêu cầu").performClick()
        compose.waitUntil(5000) { !vm.state.busy && vm.state.page == OwnerOrderPage.DETAIL }
        compose.onAllNodesWithText("Đã hủy").onFirst().assertIsDisplayed()
        assertNotNull(vm.state.selected!!.cancelledAtMillis)
        assertEquals(1, repo.calls)
        assertEquals(vm.state.selected!!.total, vm.state.selected!!.refund!!.amount)
        compose.onNodeWithText("Yêu cầu hủy đơn").assertDoesNotExist()
    }
    @Test fun draftAndFiltersSurviveRecreationButClearOnAccountExit() {
        val saved = SavedStateHandle(); val repo = MemoryOrders(listOf(order()))
        val vm = open(repo, saved)
        compose.runOnIdle {
            vm.search("banh"); vm.filter(OwnerOrderFilter.AWAITING_PICKUP); vm.open("order-a"); vm.beginCancellation()
            vm.reason(OwnerCancellationReason.OTHER); vm.note("Cửa hàng đóng cửa đột xuất")
            val restored = OwnerOrdersViewModel(saved, repo) { now }
            assertEquals(vm.state.draft, restored.state.draft)
            assertEquals("banh", restored.state.query)
            assertEquals(OwnerOrderPage.CANCELLATION, restored.state.page)
            vm.clear()
            assertNull(OwnerOrdersViewModel(saved, repo).state.draft)
        }
    }
    @Test fun busyGuardBlocksDoubleSubmitAndFailedRequestRetainsDraft() {
        val repo = MemoryOrders(listOf(order())).apply { gate = CompletableDeferred(); failSubmit = true }
        val vm = open(repo)
        compose.runOnIdle {
            vm.open("order-a"); vm.beginCancellation(); vm.reason(OwnerCancellationReason.OUT_OF_STOCK)
            vm.review(); vm.submit(); vm.submit()
        }
        compose.waitUntil(5000) { repo.calls == 1 }
        compose.runOnIdle { repo.gate!!.complete(Unit) }
        compose.waitUntil(5000) { !vm.state.busy }
        assertNotNull(vm.state.draft)
        assertNull(vm.state.selected!!.ownerCancellation)
        compose.onNodeWithText("Chưa gửi được yêu cầu. Vui lòng thử lại.").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { runBlocking { vm.refresh() } }
        compose.onNodeWithText("Chưa gửi được yêu cầu. Vui lòng thử lại.").assertIsDisplayed()
    }
    @Test fun loadErrorCanRetryAndEmptyStateIsHonest() {
        val repo = MemoryOrders(emptyList()).apply { failLoad = true }
        val vm = open(repo)
        compose.onNodeWithText("Thử lại").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { repo.failLoad = false; vm.reload() }
        compose.waitUntil(5000) { vm.state.loadError == null }
        compose.onNodeWithText("Chưa có đơn hàng").performScrollTo().assertIsDisplayed()
    }
    @Test fun cancellationFooterStaysVisibleAboveKeyboardAndCaptureLayout() {
        val vm = open(MemoryOrders(listOf(order(), order("second"))))
        shot("list")
        compose.runOnIdle { vm.open("order-a") }
        compose.onNodeWithText("Chi tiết đơn hàng").assertIsDisplayed()
        shot("detail")
        compose.onNodeWithText("Yêu cầu hủy đơn").performClick()
        compose.onNodeWithText("Lý do khác").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Mô tả lý do (bắt buộc)").performScrollTo().performClick()
        compose.waitUntil(5000) {
            var imeHeight = 0
            compose.runOnIdle { imeHeight = host?.let { ViewCompat.getRootWindowInsets(it)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom } ?: 0 }
            imeHeight > 300
        }
        compose.onNodeWithContentDescription("Mô tả lý do (bắt buộc)").performTextInput("Cua hang dong cua dot xuat")
        compose.onNodeWithText("Xem lại yêu cầu").assertIsDisplayed()
        shot("keyboard")
    }
}
