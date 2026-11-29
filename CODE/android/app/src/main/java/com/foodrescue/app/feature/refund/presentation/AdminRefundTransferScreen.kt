package com.foodrescue.app.feature.refund.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.refund.domain.RefundTransferAction

/** D3: after approving, the admin transfers by hand and records the bank transaction + evidence, or reports a failure. */
@Composable
internal fun AdminRefundTransferScreen(state: AdminRefundsState, onBack: () -> Unit, onBankTransactionId: (String) -> Unit,
    onTransferredAt: (String) -> Unit, onEvidence: (String, String?) -> Unit, onNote: (String) -> Unit,
    onReview: () -> Unit, onConfirm: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val row = state.selected ?: return
    val action = state.transferAction ?: return
    val confirm = action == RefundTransferAction.CONFIRM
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onEvidence(it.toString(), it.lastPathSegment) }
    }
    FoodRescuePage(if (confirm) "Xác nhận đã chuyển khoản" else "Chuyển khoản thất bại", onBack, modifier, footer = {
        FoodRescueButton("Xem lại", onReview, Modifier.fillMaxWidth().testTag("refund-transfer-review"), enabled = !state.busy)
    }) {
        Text(row.reference, style = MaterialTheme.typography.titleLarge)
        row.server?.customerName?.takeIf { it.isNotBlank() }?.let { Text("Khách hàng: $it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        FoodRescueCard {
            Text("Số tiền đã duyệt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(money(row.amount), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            Text(if (confirm) "Chỉ ghi nhận sau khi tiền đã rời tài khoản nền tảng. Mỗi mã giao dịch chỉ dùng được một lần."
                else "Khoản hoàn vẫn ở trạng thái đã duyệt; bạn có thể chuyển lại và xác nhận sau.")
        }
        if (confirm) {
            OutlinedTextField(state.bankTransactionId, onBankTransactionId, Modifier.fillMaxWidth().testTag("refund-bank-id"),
                enabled = !state.busy, singleLine = true, label = { Text("Mã giao dịch ngân hàng") },
                isError = state.bankTransactionError != null, supportingText = { state.bankTransactionError?.let { Text(it) } })
            OutlinedTextField(state.transferredAt, onTransferredAt, Modifier.fillMaxWidth().testTag("refund-transferred-at"),
                enabled = !state.busy, singleLine = true, label = { Text("Thời điểm chuyển (HH:mm dd/MM/yyyy)") },
                isError = state.transferTimeError != null, supportingText = { state.transferTimeError?.let { Text(it) } })
            FoodRescueCard {
                Text("Chứng từ chuyển khoản", style = MaterialTheme.typography.titleMedium)
                Text(state.evidenceName ?: "Ảnh chụp hoặc PDF sao kê (tối đa 10 MB).",
                    color = if (state.evidenceError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                state.evidenceError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                OutlinedButton({ picker.launch(arrayOf("image/jpeg", "image/png", "image/webp", "application/pdf")) },
                    enabled = !state.busy) { Text(if (state.evidenceUri == null) "Chọn tệp chứng từ" else "Chọn tệp khác") }
            }
        }
        OutlinedTextField(state.note, onNote, Modifier.fillMaxWidth().testTag("refund-transfer-note"), enabled = !state.busy,
            minLines = 3, maxLines = 6, label = { Text(if (confirm) "Ghi chú (không bắt buộc)" else "Lý do thất bại") },
            isError = state.transferNoteError != null, supportingText = { Text(state.transferNoteError ?: "${state.note.length}/500") })
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (state.confirming) AlertDialog(onDismissRequest = onDismiss,
        title = { Text(if (confirm) "Ghi nhận đã hoàn tiền?" else "Ghi nhận chuyển khoản thất bại?") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.reference, style = MaterialTheme.typography.titleSmall)
                Text(money(row.amount), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                if (confirm) {
                    Text("Mã giao dịch: ${state.bankTransactionId}")
                    Text("Thời điểm: ${state.transferredAt}")
                    Text("Chứng từ: ${state.evidenceName.orEmpty()}")
                }
                if (state.note.isNotBlank()) Text(state.note)
                Text(if (confirm) "Đơn của khách sẽ chuyển sang đã hoàn tiền; thao tác không hoàn tác được."
                    else "Kết quả được lưu vào lịch sử xử lý.", style = MaterialTheme.typography.bodySmall)
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }, confirmButton = { TextButton(onConfirm, enabled = !state.busy) { Text(if (confirm) "Xác nhận đã hoàn" else "Xác nhận thất bại") } },
        dismissButton = { TextButton(onDismiss, enabled = !state.busy) { Text("Xem lại") } })
}
