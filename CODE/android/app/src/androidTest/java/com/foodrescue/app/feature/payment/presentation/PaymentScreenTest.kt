package com.foodrescue.app.feature.payment.presentation

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.payment.domain.PaymentStatus
import com.foodrescue.app.feature.payment.domain.QrPayment
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PaymentScreenTest {
    @get:Rule val compose = createComposeRule()
    private var checks = 0
    private var orders = 0
    private var rebooks = 0

    private fun show(status: PaymentStatus, linkCheck: com.foodrescue.app.feature.payment.domain.LinkCheck? = null, remainingSeconds: Long = 567) {
        compose.setContent {
            FoodRescueTheme {
                PaymentScreen(PaymentUiState(QrPayment("FR123456789ABC", 78000, status, 1000, linkCheck = linkCheck),
                    "Tiệm bánh Ban Mai", 2, "Thứ Ba, 10/11/2026\n18:00 – 20:00", "12 Nguyễn Huệ, Quận 1", remainingSeconds,
                    pickupCode = "FR123456789ABC"),
                    onBack = {}, onCheck = { checks++ }, onOrders = { orders++ }, onRebook = { rebooks++ })
            }
        }
    }

    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "payment-$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun readyDisplaysFullAmountAndQrAndCheckAction() {
        show(PaymentStatus.READY)
        compose.onNodeWithContentDescription("Mã QR thanh toán").assertIsDisplayed()
        compose.onNodeWithText("78.000 đ").assertIsDisplayed()
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        capture("ready")
        compose.onNodeWithText("Kiểm tra thanh toán").performClick()
        assertEquals(1, checks)
    }

    @Test fun conflictingCodeShowsStatusCheckWithoutQr() {
        show(PaymentStatus.PROCESSING, com.foodrescue.app.feature.payment.domain.LinkCheck.UNDER_REVIEW)
        compose.onNodeWithText("Đang đối chiếu mã thanh toán").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mã QR thanh toán").assertDoesNotExist()
        compose.onNodeWithText("Kiểm tra trạng thái").performClick()
        assertEquals(1, checks)
    }

    @Test fun processingCannotStartAnotherPayment() {
        show(PaymentStatus.PROCESSING)
        compose.onNodeWithText("Kiểm tra thanh toán").assertDoesNotExist()
        compose.onNodeWithContentDescription("Mã QR thanh toán").assertDoesNotExist()
        capture("processing")
        compose.onNodeWithText("Theo dõi trong Đơn hàng").performClick()
        assertEquals(1, orders)
        assertEquals(0, checks)
    }

    @Test fun expiringHoldHidesStatusCheckAndQr() {
        show(PaymentStatus.PROCESSING, com.foodrescue.app.feature.payment.domain.LinkCheck.UNDER_REVIEW, remainingSeconds = 0)
        compose.onNodeWithContentDescription("Mã QR thanh toán").assertDoesNotExist()
        compose.onNodeWithText("Kiểm tra trạng thái").assertDoesNotExist()
        compose.onNodeWithText("Đã hết hạn thanh toán").assertIsDisplayed()
        compose.onNodeWithText("Đặt lại hộp").performClick()
        assertEquals(1, rebooks)
    }

    @Test fun successOpensOrdersWithoutAnotherPaymentAction() {
        show(PaymentStatus.SUCCEEDED)
        compose.onNodeWithText("Thanh toán thành công").assertIsDisplayed()
        compose.onNodeWithText("Mã nhận hàng").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Sao chép mã").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mã QR thanh toán").assertDoesNotExist()
        capture("success")
        compose.onNodeWithText("Đã thanh toán toàn bộ").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Về Đơn hàng").performClick()
        assertEquals(1, orders)
    }

    @Test fun failureChecksExistingPaymentAgain() {
        show(PaymentStatus.FAILED)
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        compose.onNodeWithText("Chưa thể xác nhận thanh toán").assertIsDisplayed()
        capture("failed")
        compose.onNodeWithText("Kiểm tra lại").performClick()
        assertEquals(1, checks)
        assertEquals(0, rebooks)
    }

    @Test fun expiredPaymentOffersRebookingAndNoOldQr() {
        show(PaymentStatus.EXPIRED)
        compose.onNodeWithText("Mã nhận hàng").assertDoesNotExist()
        compose.onNodeWithContentDescription("Mã QR thanh toán").assertDoesNotExist()
        compose.onNodeWithText("Đã hết hạn thanh toán").assertIsDisplayed()
        capture("expired")
        compose.onNodeWithText("Đặt lại hộp").performClick()
        assertEquals(1, rebooks)
        assertEquals(0, checks)
    }

}
