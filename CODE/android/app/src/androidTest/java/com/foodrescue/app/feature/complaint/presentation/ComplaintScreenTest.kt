package com.foodrescue.app.feature.complaint.presentation

import android.graphics.Bitmap
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.complaint.domain.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ComplaintScreenTest {
    @get:Rule val compose = createComposeRule()
    private val order = ComplaintOrder("order", "FR123456789ABC", "Tiệm bánh Ban Mai", "Hộp bánh bất ngờ", 2, 78_000, 1_794_301_200_000)
    private val pending = CustomerComplaint("KN123456789ABC", order, ComplaintReason.FOOD_QUALITY,
        "Thực phẩm trong hộp có dấu hiệu hư hỏng.", emptyList(), ComplaintStatus.PENDING, order.createdAtMillis, order.createdAtMillis)
    private fun capture(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), "complaint-$name.png").outputStream().use {
            compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun formValidatesThenRequiresConfirmationAndKeepsFailedDraft() {
        val repository = object : ComplaintRepository {
            var draft: ComplaintDraft? = null
            override fun load() = emptyList<CustomerComplaint>()
            override fun loadDraft() = draft
            override fun saveDraft(draft: ComplaintDraft?) { this.draft = draft }
            override fun submit(complaint: CustomerComplaint) = false
        }
        val evidence = object : ComplaintEvidenceStore {
            override suspend fun import(sourceUri: String) = EvidenceImportResult.Failed(EvidenceIssue.UNREADABLE)
            override suspend fun remove(evidence: ComplaintEvidence) = Unit
            override fun isAvailable(evidence: ComplaintEvidence) = true
        }
        val vm = ComplaintViewModel(repository, evidence)
        vm.prepare(order.id)
        var submits = 0
        compose.setContent { FoodRescueTheme {
            ComplaintFormScreen(vm.state, listOf(order), {}, {}, vm::requestOrderChange, vm::chooseReason,
                vm::changeDescription, {}, vm::removeEvidence, { submits++; vm.submit(listOf(order)) }, {},
                vm::confirmOrderChange, vm::dismissOrderChange)
        } }
        compose.onAllNodesWithText("Gửi khiếu nại").onLast().performClick()
        compose.onNodeWithText("Vui lòng chọn lý do khiếu nại.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Chất lượng thực phẩm").performScrollTo().performClick()
        compose.onNodeWithText("Nội dung khiếu nại").performScrollTo().performTextInput(pending.description)
        compose.onAllNodesWithText("Gửi khiếu nại").onLast().performClick()
        compose.onNodeWithText("Gửi khiếu nại này?").assertIsDisplayed()
        assertEquals(1, submits)
        compose.onNodeWithText("Xác nhận gửi").performClick()
        compose.onNodeWithText(ComplaintIssue.NETWORK_UNAVAILABLE.message).performScrollTo().assertIsDisplayed()
        assertEquals(pending.description, vm.state.draft.description)
        assertEquals(2, submits)
        capture("send-failed")
    }

    @Test fun pendingHasNoFabricatedResultAndLinksToItsOrder() {
        var opened = ""
        compose.setContent { FoodRescueTheme { ComplaintDetailScreen(pending, {}, { opened = it }) } }
        compose.onAllNodesWithText("Chờ xử lý").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Kết quả xử lý").assertDoesNotExist()
        capture("pending")
        compose.onNodeWithText("Chưa có phản hồi.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Xem đơn hàng").performClick()
        assertEquals(order.id, opened)
    }

    @Test fun suppliedRejectionRendersItsResponseWithoutChangingOrder() {
        val response = "Đã kiểm tra thông tin và chưa đủ căn cứ chấp nhận yêu cầu."
        compose.setContent { FoodRescueTheme { ComplaintDetailScreen(pending.copy(status = ComplaintStatus.REJECTED,
            updatedAtMillis = pending.createdAtMillis + 60_000, response = response), {}, {}) } }
        compose.onAllNodesWithText("Không được chấp nhận").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Kết quả xử lý").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(response).performScrollTo().assertIsDisplayed()
        capture("result")
    }

    @Test fun filtersSeparateOpenAndClosedAndRetainDraftEntry() {
        var filter by mutableStateOf(ComplaintFilter.ALL)
        val resolved = pending.copy(id = "KNRESOLVED", status = ComplaintStatus.RESOLVED, response = "Đã giải quyết yêu cầu hỗ trợ.")
        var selected = ""
        compose.setContent { FoodRescueTheme { CustomerComplaintsScreen(ComplaintUiState(listOf(pending, resolved),
            ComplaintDraft("draft", description = "Nội dung đang soạn"), filter), {}, {}, { selected = it }, { filter = it }) } }
        compose.onNodeWithText("Tiếp tục bản nháp").assertIsDisplayed()
        compose.onNodeWithText("Đang xử lý").performScrollTo().performClick()
        compose.onNodeWithText("Đã giải quyết").assertDoesNotExist()
        compose.onNodeWithText("Xem chi tiết khiếu nại").performScrollTo().performClick()
        assertEquals(pending.id, selected)
        capture("list")
    }
}
