package com.foodrescue.app.feature.order.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.order.domain.*

/** Remote cancel page callbacks: server-reviewed cancellation requests (T7.3). */
internal class CancellationReviewActions(val busy: Boolean, val onRetry: () -> Unit, val onRequest: () -> Unit,
    val onSupplement: () -> Unit, val onWithdraw: () -> Unit,
    val onEvidence: (List<String>) -> Unit = {}, val onRemoveEvidence: (String) -> Unit = {})

internal val CancellationRequestStatus.label: String get() = when (this) {
    CancellationRequestStatus.SUBMITTED -> "Đang chờ xét duyệt"
    CancellationRequestStatus.NEEDS_INFO -> "Cần bổ sung thông tin"
    CancellationRequestStatus.APPROVED -> "Đã chấp thuận"
    CancellationRequestStatus.REJECTED -> "Bị từ chối"
    CancellationRequestStatus.WITHDRAWN -> "Đã rút"
    CancellationRequestStatus.UNKNOWN -> "Không xác định"
}

private fun blockedMessage(orderStatus: String, code: String?) = if (orderStatus == "CANCELLED") "Đơn hàng đã được hủy." else when (code) {
    "ORDER_ALREADY_COMPLETED" -> "Đơn đã nhận hộp nên không thể hủy. Bạn có thể gửi khiếu nại nếu cần hỗ trợ."
    "HANDOVER_IN_PROGRESS" -> "Cửa hàng đang bàn giao đơn này. Vui lòng trao đổi trực tiếp với nhân viên hoặc gửi khiếu nại sau đó."
    else -> "Đơn ở trạng thái hiện tại không thể hủy. Bạn có thể gửi khiếu nại nếu cần hỗ trợ."
}

/** Shown instead of the immediate-cancel page once the server says the order needs a reviewed request (or is blocked). */
@Composable
internal fun CancellationReviewPage(order: BoxReservation, storeName: String, outlook: CancellationOutlook, draft: CancellationDraft?,
    issue: CancellationIssue?, actions: CancellationReviewActions, onBack: () -> Unit, onReason: (CancellationReason) -> Unit,
    onNote: (String) -> Unit, onSupport: () -> Unit, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri -> runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        actions.onEvidence(uris.map { it.toString() })
    }
    val open = outlook.open
    var withdrawOpen by rememberSaveable(order.id) { mutableStateOf(false) }
    var requestOpen by rememberSaveable(order.id) { mutableStateOf(false) }
    FoodRescuePage("Yêu cầu hủy đơn", onBack, modifier, footer = {
        when {
            outlook.canRequest -> FoodRescueButton(if (actions.busy) "Đang gửi…" else "Gửi yêu cầu hủy", { requestOpen = true },
                Modifier.fillMaxWidth(), enabled = !actions.busy && draft?.reason != null)
            open?.status == CancellationRequestStatus.NEEDS_INFO -> FoodRescueButton(if (actions.busy) "Đang gửi…" else "Gửi thông tin bổ sung",
                actions.onSupplement, Modifier.fillMaxWidth(), enabled = !actions.busy && validCancellationRequestReason(draft?.note.orEmpty()))
            open == null && !outlook.requiresReview -> FoodRescueButton("Gửi khiếu nại", onSupport, Modifier.fillMaxWidth())
        }
    }) {
        FoodRescueCard {
            Text(storeName, style = MaterialTheme.typography.titleMedium)
            Text(order.reference, style = MaterialTheme.typography.labelLarge)
            Text("${order.quantity} hộp · " + money(order.total))
            Text("Giờ nhận: " + bookingTimestamp(order.pickup.startMillis), style = MaterialTheme.typography.bodyMedium)
        }
        if (outlook.requiresReview || open != null) FoodRescueCard {
            Text("Cần quản trị viên xét duyệt", style = MaterialTheme.typography.titleMedium)
            Text("Đơn đã tới giờ nhận hộp nên không thể hủy ngay. Yêu cầu của bạn sẽ được xem xét; mã nhận hàng vẫn dùng được cho tới khi có quyết định.",
                style = MaterialTheme.typography.bodyMedium)
            Text("Số tiền hoàn (nếu có) do quản trị viên quyết định, tối đa bằng khoản đã thanh toán.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else FoodRescueCard {
            Text("Không thể hủy đơn", style = MaterialTheme.typography.titleMedium)
            Text(blockedMessage(outlook.orderStatus, outlook.blockedReason), color = MaterialTheme.colorScheme.error)
        }
        outlook.latest?.let { request -> FoodRescueCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Yêu cầu gần nhất", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(request.status.label, style = MaterialTheme.typography.labelLarge,
                    color = if (request.status == CancellationRequestStatus.REJECTED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            Text("Gửi lúc " + bookingTimestamp(request.requestedAtMillis), style = MaterialTheme.typography.bodySmall)
            Text(request.reason, style = MaterialTheme.typography.bodyMedium)
            request.reviewNote?.takeIf(String::isNotBlank)?.let { Text("Phản hồi: $it", style = MaterialTheme.typography.bodyMedium) }
            request.approvedRefundAmount?.let { Text("Số tiền hoàn được duyệt: " + money(it), style = MaterialTheme.typography.bodyMedium) }
            if (open != null) OutlinedButton({ withdrawOpen = true }, Modifier.fillMaxWidth(), enabled = !actions.busy) { Text("Rút yêu cầu") }
        } }
        if (open?.status == CancellationRequestStatus.NEEDS_INFO) {
            OutlinedTextField(draft?.note.orEmpty(), onNote, modifier = Modifier.fillMaxWidth(), minLines = 3,
                label = { Text("Thông tin bổ sung") }, supportingText = { Text("${draft?.note?.length ?: 0}/500 ký tự · tối thiểu 10") },
                shape = RoundedCornerShape(14.dp))
        }
        if (outlook.canRequest) {
            FoodRescueCard {
                Text("Lý do hủy", style = MaterialTheme.typography.titleMedium)
                CancellationReason.entries.forEach { reason ->
                    Row(Modifier.fillMaxWidth().selectable(draft?.reason == reason, role = Role.RadioButton, onClick = { onReason(reason) })
                        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(draft?.reason == reason, onClick = null)
                        Text(reason.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            OutlinedTextField(draft?.note.orEmpty(), onNote, modifier = Modifier.fillMaxWidth(), minLines = 2,
                label = { Text("Mô tả thêm (không bắt buộc)") },
                supportingText = { Text("${draft?.note?.length ?: 0}/500 ký tự") }, shape = RoundedCornerShape(14.dp))
            if (issue == CancellationIssue.REASON_REQUIRED) Text("Vui lòng chọn lý do hủy đơn.", color = MaterialTheme.colorScheme.error)
        }
        if (outlook.canRequest || open?.status == CancellationRequestStatus.NEEDS_INFO) FoodRescueCard {
            Text("Bằng chứng (${draft?.evidenceUris?.size ?: 0}/5)", style = MaterialTheme.typography.titleMedium)
            Text("Ảnh hoặc PDF, tối đa 10 MB mỗi tệp. Tệp sẽ được gửi cùng yêu cầu.")
            draft?.evidenceUris?.forEachIndexed { index, uri ->
                TextButton({ actions.onRemoveEvidence(uri) }, enabled = !actions.busy) { Text("Gỡ bằng chứng ${index + 1}") }
            }
            OutlinedButton({ picker.launch(arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf")) },
                enabled = !actions.busy && (draft?.evidenceUris?.size ?: 0) < 5) { Text("Đính kèm bằng chứng") }
        }
        TextButton(onSupport, Modifier.fillMaxWidth()) { Text("Gửi khiếu nại thay vì hủy") }
    }
    if (requestOpen && outlook.canRequest) AlertDialog(onDismissRequest = { requestOpen = false }, title = { Text("Gửi yêu cầu hủy?") },
        text = { Text("Quản trị viên sẽ xem xét yêu cầu. Bạn có thể rút yêu cầu khi chưa có quyết định.") },
        confirmButton = { TextButton({ requestOpen = false; actions.onRequest() }) { Text("Gửi yêu cầu") } },
        dismissButton = { TextButton({ requestOpen = false }) { Text("Quay lại") } })
    if (withdrawOpen && open != null) AlertDialog(onDismissRequest = { withdrawOpen = false }, title = { Text("Rút yêu cầu hủy?") },
        text = { Text("Đơn hàng sẽ giữ nguyên và bạn vẫn có thể nhận hộp theo lịch.") },
        confirmButton = { TextButton({ withdrawOpen = false; actions.onWithdraw() }) { Text("Rút yêu cầu") } },
        dismissButton = { TextButton({ withdrawOpen = false }) { Text("Giữ yêu cầu") } })
}

/** Remote cancel page while the server answer is loading or could not be read. */
@Composable
internal fun CancellationLoadingPage(error: String?, onRetry: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    FoodRescuePage("Hủy đơn hàng", onBack, modifier) {
        if (error == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Đang kiểm tra điều kiện hủy…") }
        else { Text(error, color = MaterialTheme.colorScheme.error); FoodRescueButton("Thử lại", onRetry) }
    }
}
