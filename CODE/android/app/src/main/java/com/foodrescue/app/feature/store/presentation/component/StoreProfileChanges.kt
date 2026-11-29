package com.foodrescue.app.feature.store.presentation.component

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.util.vietnamTimestamp
import com.foodrescue.app.feature.store.domain.*

/** Review outcomes retain their proposed values; cancelling requires an explicit tap and confirmation. */
@Composable
internal fun StoreProfileChanges(changes: List<StoreProfileChange>, busy: Boolean, onCancel: (String) -> Unit) {
    var cancelling by rememberSaveable { mutableStateOf<String?>(null) }
    if (changes.isNotEmpty()) Text("Yêu cầu đổi thông tin", style = MaterialTheme.typography.titleLarge)
    changes.forEach { change -> FoodRescueCard {
        Text(when (change.status) {
            StoreChangeStatus.PENDING -> "Đang chờ duyệt"
            StoreChangeStatus.APPROVED -> "Đã được duyệt"
            StoreChangeStatus.REJECTED -> "Không được duyệt"
            StoreChangeStatus.CANCELLED -> "Đã hủy yêu cầu"
            StoreChangeStatus.UNKNOWN -> "Trạng thái cần tải lại"
        }, style = MaterialTheme.typography.titleMedium)
        change.proposed.name?.let { Text("Tên: ${change.current.name.orEmpty()} → $it") }
        change.proposed.address?.let { Text("Địa chỉ: ${change.current.address.orEmpty()} → $it") }
        change.proposed.latitude?.let { Text("Vị trí đề nghị: $it, ${change.proposed.longitude}") }
        Text("Gửi lúc ${vietnamTimestamp(change.requestedAtMillis)}", style = MaterialTheme.typography.bodySmall)
        change.reason?.takeIf { it.isNotBlank() }?.let { Text("Phản hồi: $it") }
        if (change.status == StoreChangeStatus.PENDING) {
            Text("Thông tin hiện tại tiếp tục được sử dụng trong khi chờ duyệt.")
            OutlinedButton({ cancelling = change.id }, enabled = !busy) { Text("Hủy yêu cầu") }
        }
    } }
    cancelling?.let { id -> AlertDialog(onDismissRequest = { cancelling = null },
        title = { Text("Hủy yêu cầu đổi thông tin?") }, text = { Text("Thông tin cửa hàng hiện tại được giữ nguyên. Bạn có thể gửi một yêu cầu mới sau đó.") },
        confirmButton = { TextButton({ cancelling = null; onCancel(id) }, enabled = !busy) { Text("Hủy yêu cầu") } },
        dismissButton = { TextButton({ cancelling = null }) { Text("Tiếp tục chờ duyệt") } }) }
}
