package com.foodrescue.app.feature.complaint.presentation.component

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.network.ApiImage
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.complaint.domain.ComplaintServerFacts

/** Protected server attachments and money facts, shared by customer and admin detail screens. */
@Composable
internal fun ComplaintServerDetails(facts: ComplaintServerFacts) {
    facts.attachmentFileIds.distinct().forEach { id ->
        SubcomposeAsyncImage(
            model = ApiImage("api/v1/files/$id/content"),
            contentDescription = "Bằng chứng khiếu nại",
            modifier = Modifier.fillMaxWidth().height(180.dp),
            contentScale = ContentScale.Fit,
            error = { Text("Không tải được ảnh bằng chứng.", color = MaterialTheme.colorScheme.error) },
        )
    }
    if (facts.approvedRefundAmount > 0) FoodRescueCard {
        Text("Hoàn tiền theo kết quả xử lý", style = MaterialTheme.typography.titleMedium)
        Text("Số tiền được chấp thuận: ${money(facts.approvedRefundAmount)}")
        Text(if (facts.refundedAmount >= facts.approvedRefundAmount) "Admin đã ghi nhận chuyển khoản: ${money(facts.refundedAmount)}"
            else "Đã hoàn: ${money(facts.refundedAmount)} · đang chờ xử lý phần còn lại")
    }
}
