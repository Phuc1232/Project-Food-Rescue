package com.foodrescue.app.feature.order.presentation

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import com.foodrescue.app.feature.refund.domain.*
import com.foodrescue.app.feature.refund.presentation.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CancellationScreenTest {
    @get:Rule val compose = createComposeRule()
    private val now = 1_794_301_200_000L
    private val paid = BoxReservation("paid", 1, 2, PickupWindow(now + 60_000, now + 180_000), now - 60_000,
        now + 30_000, 39_000, QrPayment("FR123456789ABC", 78_000, PaymentStatus.SUCCEEDED, now - 30_000))
    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "cancellation-$name.png").outputStream().use {
            compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun reasonAndExplicitConfirmationAreRequiredBeforeCancellation() {
        var draft by mutableStateOf(CancellationDraft(paid.id))
        var confirmed = 0
        compose.setContent { FoodRescueTheme {
            CancelOrderScreen(BookingUiState(LocalCatalogRepository().getBoxes(), now, reservations = listOf(paid), cancellationDraft = draft),
                paid.id, {}, { draft = draft.copy(reason = it) }, { draft = draft.copy(note = it) }, { confirmed++ }, {})
        } }
        compose.onNodeWithText("Xác nhận hủy đơn").assertIsNotEnabled()
        compose.onNodeWithText("Thay đổi kế hoạch").performScrollTo().performClick()
        compose.onNodeWithText("Xác nhận hủy đơn").performClick()
        compose.onNodeWithText("Hủy đơn này?").assertIsDisplayed()
        assertEquals(0, confirmed)
        capture("confirmation")
        compose.onNodeWithText("Hủy đơn").performClick()
        assertEquals(1, confirmed)
    }

    @Test fun pickupDeadlineRoutesToSupportWithoutCancellationButton() {
        var support = 0
        compose.setContent { FoodRescueTheme { CancelOrderScreen(BookingUiState(LocalCatalogRepository().getBoxes(),
            paid.pickup.startMillis, reservations = listOf(paid)), paid.id, {}, {}, {}, {}, { support++ }) } }
        compose.onNodeWithText("Xác nhận hủy đơn").assertDoesNotExist()
        compose.onNodeWithText("Gửi khiếu nại").performClick()
        assertEquals(1, support)
        capture("ineligible")
    }

    @Test fun failedRefundCanRetryAndNeverShowsPickupCode() {
        var refund by mutableStateOf(OrderRefund(78_000, RefundStatus.FAILED, now, now + 2_000))
        compose.setContent { FoodRescueTheme { RefundScreen(RefundUiState(refund, paid.reference, "Tiệm bánh Ban Mai", 2,
            78_000, "10:00 · 10/11/2026", "10:01 · 10/11/2026", "Thay đổi kế hoạch"), {},
            { refund = refund.copy(status = RefundStatus.PROCESSING) }, {}, {}) } }
        compose.onNodeWithText("Thử hoàn tiền lại").assertIsDisplayed()
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        capture("refund-failed")
        compose.onNodeWithText("Thử hoàn tiền lại").performClick()
        compose.onNodeWithText("Đang hoàn tiền").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Thử hoàn tiền lại").assertDoesNotExist()
        compose.runOnIdle { refund = refund.copy(status = RefundStatus.COMPLETED) }
        compose.onNodeWithText("Đã hoàn tiền").performScrollTo().assertIsDisplayed()
        capture("refund-completed")
    }
}
