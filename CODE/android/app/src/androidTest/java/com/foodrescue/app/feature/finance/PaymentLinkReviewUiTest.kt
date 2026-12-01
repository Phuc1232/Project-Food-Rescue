package com.foodrescue.app.feature.finance

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.finance.presentation.AdminPaymentsScreen
import com.foodrescue.app.feature.finance.presentation.AdminPaymentsViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PaymentLinkReviewUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun adminChecksForeignLinkWithEvidence() {
        var evidence = ""
        val repo = object : AdminPaymentRepository {
            override suspend fun list(bucket: PaymentBucket) = emptyList<AdminPayment>()
            override suspend fun linkReviews() = if (evidence.isEmpty()) listOf(
                PaymentLinkReview("fixture", "FR-FIXTURE", 100006, 10000, 2000)) else emptyList()
            override suspend fun resolveForeignLink(id: String, note: String) { evidence = note }
            override suspend fun assign(id: String, orderCode: String, note: String): AdminPayment = error("unexpected")
            override suspend fun reconcile(): ReconciliationSummary = error("unexpected")
        }
        val vm = AdminPaymentsViewModel(repo)
        compose.setContent { FoodRescueTheme { AdminPaymentsScreen(vm) } }
        compose.runOnIdle { vm.refresh() }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Ghi kết quả đối chiếu"))
        compose.onNodeWithText("Ghi kết quả đối chiếu").performClick()
        compose.onNodeWithText("Xác nhận thuộc đơn khác").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("Da doi chieu giao dich goc")
        compose.onNodeWithText("Xác nhận thuộc đơn khác").performClick()
        compose.runOnIdle { assertEquals("Da doi chieu giao dich goc", evidence) }
    }
}
