package com.foodrescue.app.feature.staff.presentation.component

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.feature.staff.domain.EmployeePermission
import com.foodrescue.app.feature.staff.domain.StaffInvitation
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Pending invitations with accept / decline; nothing is shown when there is no invitation and no error. */
@Composable
internal fun StaffInvitationsCard(invitations: List<StaffInvitation>, answering: String?, error: String?,
    onAnswer: (id: String, accept: Boolean) -> Unit, modifier: Modifier = Modifier) {
    if (invitations.isEmpty() && error == null) return
    var declining by remember { mutableStateOf<StaffInvitation?>(null) }
    FoodRescueCard(modifier) {
        Text("Lời mời làm nhân viên", style = MaterialTheme.typography.titleMedium)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        invitations.forEachIndexed { index, invitation ->
            if (index > 0) HorizontalDivider()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(invitation.storeName, style = MaterialTheme.typography.titleSmall)
                if (invitation.invitedAtMillis > 0) Text("Mời lúc " + FORMAT.format(Instant.ofEpochMilli(invitation.invitedAtMillis)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Quyền: " + invitation.permissions.sortedBy { it.ordinal }.joinToString(", ") { it.invitationLabel }
                    .ifBlank { "chưa được cấp quyền thao tác" }, style = MaterialTheme.typography.bodyMedium)
                if (!invitation.storeActive) Text("Cửa hàng đang tạm khóa; bạn chỉ làm việc được khi cửa hàng mở lại.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ onAnswer(invitation.id, true) }, Modifier.weight(1f), enabled = answering == null) {
                        Text(if (answering == invitation.id) "Đang gửi…" else "Nhận lời")
                    }
                    OutlinedButton({ declining = invitation }, Modifier.weight(1f), enabled = answering == null) { Text("Từ chối") }
                }
            }
        }
    }
    declining?.let { invitation ->
        AlertDialog(onDismissRequest = { declining = null }, title = { Text("Từ chối lời mời?") },
            text = { Text("Bạn sẽ không làm nhân viên tại ${invitation.storeName}. Cửa hàng cần gửi lời mời mới nếu bạn đổi ý.") },
            confirmButton = { TextButton({ declining = null; onAnswer(invitation.id, false) }) { Text("Từ chối") } },
            dismissButton = { TextButton({ declining = null }) { Text("Quay lại") } })
    }
}

private val EmployeePermission.invitationLabel get() = when (this) {
    EmployeePermission.VIEW_ORDERS -> "xem đơn"
    EmployeePermission.PREPARE_BOXES -> "đóng gói hộp"
    EmployeePermission.HAND_OVER -> "bàn giao hộp"
    EmployeePermission.OPERATE_SALES -> "vận hành đợt bán"
}

private val FORMAT = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
