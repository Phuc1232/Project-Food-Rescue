package com.foodrescue.app.feature.finance

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.finance.presentation.*
import com.foodrescue.app.feature.store.data.LocalPayoutBanks
import com.foodrescue.app.feature.store.domain.StorePayoutAccount
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class RevenueUiTest {
    @get:Rule val compose = createComposeRule()
    private val now = 1_800_000_000_000L
    private val bank = StorePayoutAccount("Vietcombank", "NGUYEN AN", "0123456789")
    private val order = BoxReservation("one", -10, 2, PickupWindow(now - 1000, now + 1000), now - 3000, now - 2000,
        49000, QrPayment("FRONE", 98000, PaymentStatus.SUCCEEDED, now - 2500), collectedAtMillis = now - 500,
        boxSnapshot = CatalogBox(-10, "Tiệm Bánh An Nhiên", BoxCategory.BAKERY, "Hộp bánh cuối ngày", 49000, 120000, 5,
            "17:00 – 19:00", "Bánh tươi", "Sữa", "Bàn Cờ", 0, 17, "AN", storeId = 7, batchId = "batch"))
    private fun snapshot() = buildRevenueSnapshot(7, listOf(order), emptySet(), emptyList(), bank, 2000, now)
    private fun vm(repository: RevenueRepository = RevenueRepository { snapshot() }) =
        RevenueViewModel(SavedStateHandle(), repository) { now }.also { runBlocking { it.refresh() } }
    private fun route(vm: RevenueViewModel, payout: () -> Unit = {}) {
        compose.setContent { FoodRescueTheme { RevenueRoute("Tiệm Bánh An Nhiên", vm, LocalPayoutBanks.all, payout) } }
    }
    private fun shot(name: String) {
        compose.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "owner-revenue-$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
    @Test fun overviewShowsEarnedNetAndPeriodNavigationChangesFigures() {
        val vm = vm(); route(vm)
        compose.onNodeWithText("CỬA HÀNG ĐƯỢC HƯỞNG").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("78.400 đ")[0].assertIsDisplayed()
        shot("overview")
        compose.onNodeWithContentDescription("Kỳ trước").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(0L, vm.state.report!!.net) }
        compose.onNodeWithText("Về kỳ hiện tại").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(78400L, vm.state.report!!.net) }
    }
    @Test fun transactionSearchResetAndDetailsUseTheSelectedOrder() {
        val vm = vm(); vm.transactions(); route(vm)
        compose.onNodeWithContentDescription("Tìm giao dịch").performScrollTo().performTextInput("khongtimthay")
        compose.onNodeWithText("Không có giao dịch phù hợp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Xóa bộ lọc").performScrollTo().performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("FRONE"))
        compose.onNodeWithText("FRONE").performClick()
        compose.onNodeWithText("19.600 đ").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("78.400 đ").performScrollTo().assertIsDisplayed()
        shot("transaction")
        compose.onNodeWithText("Kỳ đối soát của đơn").performScrollTo().performClick()
        compose.onNodeWithText("Chờ đối soát").performScrollTo().assertIsDisplayed()
    }
    @Test fun pendingSettlementOpensBankEditorWithoutClaimingPayment() {
        val vm = vm(); vm.openSettlement(vm.state.snapshot!!.settlements.single().id)
        var opened = 0; route(vm) { opened++ }
        compose.onNodeWithText("Chờ đối soát").assertIsDisplayed()
        compose.onNodeWithText("Đã chi trả").assertDoesNotExist()
        compose.onNodeWithText("Kiểm tra tài khoản nhận tiền").performScrollTo().performClick()
        assertEquals(1, opened)
        shot("pending-bank")
    }
    @Test fun paidStatementKeepsOriginalBankAndTransferReference() {
        val pending = snapshot().settlements.single()
        val paid = pending.copy(id = "DS-001", status = SettlementStatus.PAID,
            destination = SettlementDestination("Vietcombank", "NGUYEN AN", "6789"), updatedAt = now, paidAt = now, transferReference = "VNP-123")
        compose.setContent { FoodRescueTheme { RevenueSettlementScreen(paid,
            StorePayoutAccount("Techcombank", "NGUYEN AN", "9988776611"), LocalPayoutBanks.all, {}, {}, {}) } }
        compose.onNodeWithText("Đã chi trả").assertIsDisplayed()
        compose.onNodeWithText("•••• 6789").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("•••• 6611").assertDoesNotExist()
        shot("paid-bank")
        compose.onNodeWithText("VNP-123").performScrollTo().assertIsDisplayed()
    }
    @Test fun processingAndFailedStatementsNeverDisplayPaidConfirmation() {
        var record by mutableStateOf(snapshot().settlements.single().copy(id = "DS-002", status = SettlementStatus.PROCESSING,
            destination = SettlementDestination("Vietcombank", "NGUYEN AN", "6789"), updatedAt = now))
        compose.setContent { FoodRescueTheme { RevenueSettlementScreen(record, bank, LocalPayoutBanks.all, {}, {}, {}) } }
        compose.onNodeWithText("Đang chuyển tiền").assertIsDisplayed(); compose.onNodeWithText("Đã chi trả").assertDoesNotExist()
        compose.runOnIdle { record = record.copy(status = SettlementStatus.FAILED, failureReason = "Ngân hàng từ chối giao dịch") }
        compose.onNodeWithText("Chuyển tiền thất bại").assertIsDisplayed()
        compose.onNodeWithText("Ngân hàng từ chối giao dịch").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Đã chi trả").assertDoesNotExist()
        shot("failed")
    }
    @Test fun failedReadShowsRetryAndRecoveryDoesNotShowStaleZero() {
        var fail = true
        val vm = vm(RevenueRepository { check(!fail); snapshot() }); route(vm)
        compose.onNodeWithText("Chưa có số liệu").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("CỬA HÀNG ĐƯỢC HƯỞNG").assertDoesNotExist()
        fail = false; compose.onNodeWithText("Thử lại").performScrollTo().performClick()
        compose.waitUntil(5000) { vm.state.snapshot != null }
        compose.onNodeWithText("CỬA HÀNG ĐƯỢC HƯỞNG").performScrollTo().assertIsDisplayed()
    }
    @Test fun emptySettlementsHaveNoFabricatedAmountsOrPaidRecord() {
        val vm = vm(RevenueRepository { RevenueSnapshot(loadedAt = now) }); vm.settlements(); route(vm)
        compose.onNodeWithText("Chưa có kỳ đối soát phù hợp").performScrollTo().assertIsDisplayed()
        assertEquals(0, vm.state.visibleSettlements.size)
    }
}
