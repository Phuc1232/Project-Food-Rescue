package com.foodrescue.app.feature.order.presentation

import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class OrderScreenTest {
    @get:Rule val compose = createComposeRule()
    private val now = 1794301200000L
    private val boxes = LocalCatalogRepository().getBoxes()
    private val hold = BoxReservation("unpaid", 1, 2, PickupWindow(now + 60_000, now + 180_000), now - 60_000, now + 30_000, 39_000)
    private val paid = hold.copy(id = "paid", payment = QrPayment("FR123456789ABC", 78_000, PaymentStatus.SUCCEEDED, now - 30_000))
    private var payments = 0
    private var releases = 0
    private var rebooks = 0

    private fun detail(order: BoxReservation, time: Long = now) {
        compose.setContent { FoodRescueTheme {
            ReservationScreen(order, boxes.first(), time, {}, {}, { releases++ }, { rebooks++ }, { payments++ })
        } }
    }

    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "order-$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun paidDetailShowsAndCopiesExactlyThePaymentReference() {
        detail(paid)
        compose.onNodeWithText("Mã nhận hàng").assertIsDisplayed()
        compose.onAllNodesWithText("FR123456789ABC")[0].assertIsDisplayed()
        compose.onNodeWithText("Sao chép mã").performClick()
        compose.onNodeWithText("Đã sao chép").assertIsDisplayed()
        compose.runOnIdle {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            assertEquals(paid.payment!!.reference,
                context.getSystemService(ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString())
        }
        capture("pickup-code")
        compose.onNodeWithText("Chỉ đường đến cửa hàng").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Xem thanh toán").performClick()
        assertEquals(1, payments)
    }

    @Test fun unpaidHoldHasNoPickupCodeAndStillRequiresCancellationConfirmation() {
        detail(hold)
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        compose.onNodeWithText("Thanh toán bằng QR payOS").assertIsDisplayed()
        compose.onNodeWithText("Thôi giữ hộp").performScrollTo().performClick()
        compose.onNodeWithText("Thôi giữ hộp?").assertIsDisplayed()
        assertEquals(0, releases)
        compose.onAllNodesWithText("Thôi giữ hộp").onLast().performClick()
        assertEquals(1, releases)
    }

    @Test fun cancelledDetailOffersRebookingWithoutAnOldPaymentOrCode() {
        detail(hold.copy(cancelledAtMillis = now - 10_000))
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        compose.onNodeWithText("Thanh toán bằng QR payOS").assertDoesNotExist()
        capture("cancelled")
        compose.onNodeWithText("Đặt lại hộp này").performClick()
        assertEquals(1, rebooks)
    }

    @Test fun expiredDetailDoesNotExposeCodeOrReleaseAction() {
        detail(hold, hold.expiresAtMillis)
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        compose.onNodeWithText("Thôi giữ hộp").assertDoesNotExist()
        compose.onNodeWithText("Đặt lại hộp này").assertIsDisplayed()
        capture("expired")
    }

    @Test fun collectedDetailHasNoReusablePickupCode() {
        detail(paid.copy(collectedAtMillis = now + 70_000), now + 80_000)
        compose.onAllNodesWithText("Đã nhận hộp")[0].assertIsDisplayed()
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        capture("collected")
    }

    @Test fun overduePaidOrderKeepsItsPaymentButDisablesPickupCode() {
        detail(paid, paid.pickup.endMillis)
        compose.onNodeWithText("Đã qua giờ nhận hộp").assertIsDisplayed()
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        compose.onNodeWithText("Xem thanh toán").assertIsDisplayed()
        capture("overdue")
    }

    @Test fun filtersShowOnlyMatchingOrdersAndEmptyFilterCanReturnToAll() {
        var selected by mutableStateOf(OrderFilter.ALL)
        var opened: String? = null
        compose.setContent { FoodRescueTheme {
            CustomerOrdersScreen(BookingUiState(boxes, now, reservations = listOf(hold, paid), orderFilter = selected),
                { opened = it }, {}, { selected = it })
        } }
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .performScrollToKey(OrderFilter.READY_FOR_PICKUP.name)
        compose.onNodeWithText("Chờ nhận (1)").performClick()
        compose.onNodeWithText("FRUNPAID").assertDoesNotExist()
        compose.onNodeWithText("FR123456789ABC", useUnmergedTree = true).assertIsDisplayed()
        capture("list")
        compose.onNodeWithText("Xem chi tiết đơn", useUnmergedTree = true).performClick()
        assertEquals("paid", opened)
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .performScrollToKey(OrderFilter.COLLECTED.name)
        compose.onNodeWithText("Đã nhận (0)").performClick()
        compose.onNodeWithText("Chưa có đơn trong mục này").assertIsDisplayed()
        compose.onNodeWithText("Xem tất cả đơn").performClick()
        assertEquals(OrderFilter.ALL, selected)
    }
}
