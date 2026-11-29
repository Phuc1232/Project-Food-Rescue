package com.foodrescue.app.feature.order.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.store.presentation.component.*

internal val CancellationDecision.label get() = when (this) {
    CancellationDecision.APPROVE -> "Chấp thuận hủy"
    CancellationDecision.REJECT -> "Từ chối"
    CancellationDecision.REQUEST_INFO -> "Yêu cầu bổ sung"
}

/** Admin list + detail + decision of cancellation requests; handles its own back navigation while one is open. */
@Composable
internal fun AdminCancellationsScreen(vm: AdminCancellationsViewModel, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val state = vm.state
    if (state.selectedId != null) {
        BackHandler(onBack = vm::back)
        AdminCancellationDetail(state, vm, modifier)
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Yêu cầu hủy đơn", style = MaterialTheme.typography.titleLarge)
                Text("${state.openCount} yêu cầu cần xử lý", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onRefresh, enabled = !state.loading && !state.busy) { Text("Làm mới") }
        } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(state.openOnly, { vm.openOnly(true) }, label = { Text("Cần xử lý") })
            FilterChip(!state.openOnly, { vm.openOnly(false) }, label = { Text("Tất cả") })
        } }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { item { StoreErrorMessage(it) } }
        if (!state.loading && state.visible.isEmpty()) item {
            Text(if (state.openOnly) "Không có yêu cầu hủy nào cần xử lý." else "Chưa có yêu cầu hủy nào.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.visible, key = { it.id }) { item ->
            Surface({ vm.open(item.id) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface, enabled = !state.busy) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.orderCode.ifBlank { "Đơn hàng" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(item.status.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(item.reason, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    Text("${item.customerName.ifBlank { "Khách hàng" }} · ${reviewDate(item.requestedAtMillis)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AdminCancellationDetail(state: AdminCancellationsUiState, vm: AdminCancellationsViewModel, modifier: Modifier) {
    val case = state.selected
    val decision = state.decision
    FoodRescuePage("Yêu cầu hủy đơn", vm::back, modifier, footer = if (case != null && decision != null) ({
        FoodRescueButton(if (state.busy) "Đang gửi…" else "Xác nhận: " + decision.label, vm::submit, Modifier.fillMaxWidth(),
            enabled = state.canSubmit)
    }) else null) {
        if (case == null) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            StoreErrorMessage(state.error)
            if (!state.busy) FoodRescueButton("Thử lại", vm::reload)
            return@FoodRescuePage
        }
        val request = case.request
        FoodRescueCard {
            Text(case.orderCode, style = MaterialTheme.typography.titleMedium)
            StoreValue("Trạng thái yêu cầu", request.status.label)
            StoreValue("Khách hàng", state.selectedItem?.customerName.orEmpty())
            StoreValue("Cửa hàng", case.storeName)
            StoreValue("Đơn hàng", "${case.quantity} hộp · ${money(case.total)} · trạng thái ${case.orderStatus}")
            StoreValue("Giờ nhận", "${reviewDate(case.pickupStartMillis)} → ${reviewDate(case.pickupEndMillis)}")
            StoreValue("Đã thanh toán (đã xác minh)", money(case.verifiedPaid))
            if (case.refunded > 0) StoreValue("Đã hoàn trước đó", money(case.refunded))
        }
        FoodRescueCard {
            Text("Lý do của khách", style = MaterialTheme.typography.titleMedium)
            Text(request.reason, style = MaterialTheme.typography.bodyMedium)
            Text("Gửi lúc " + reviewDate(request.requestedAtMillis), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            request.reviewNote?.takeIf(String::isNotBlank)?.let { StoreValue("Ghi chú xử lý", it) }
            request.approvedRefundAmount?.let { StoreValue("Số tiền hoàn đã duyệt", money(it)) }
        }
        if (case.incidents.isNotEmpty()) FoodRescueCard {
            Text("Sự cố khi bàn giao", style = MaterialTheme.typography.titleMedium)
            case.incidents.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
        }
        StoreErrorMessage(state.error)
        if (!request.status.open) return@FoodRescuePage
        if (decision == null) {
            Text("Quyết định", style = MaterialTheme.typography.titleMedium)
            CancellationDecision.entries.forEach { option ->
                OutlinedButton({ vm.prepare(option) }, Modifier.fillMaxWidth(), enabled = !state.busy) { Text(option.label) }
            }
        } else {
            Text(when (decision) {
                CancellationDecision.APPROVE -> "Đơn sẽ bị hủy và tạo nghĩa vụ hoàn tiền theo số tiền dưới đây."
                CancellationDecision.REJECT -> "Đơn giữ nguyên; khách nhận được lý do từ chối."
                CancellationDecision.REQUEST_INFO -> "Khách sẽ được yêu cầu bổ sung thông tin cho yêu cầu này."
            }, style = MaterialTheme.typography.bodyMedium)
            if (decision == CancellationDecision.APPROVE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(state.storeFault, vm::storeFault, enabled = !state.busy)
                    Text("Lỗi do cửa hàng (hoàn toàn bộ khoản đã thanh toán)", style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(state.refund, vm::refund, Modifier.fillMaxWidth(), enabled = !state.busy && !state.storeFault,
                    label = { Text("Số tiền hoàn (VND)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = state.approvedAmount == null,
                    supportingText = { Text("Tối đa ${money(case.verifiedPaid)}") }, shape = RoundedCornerShape(14.dp))
            }
            OutlinedTextField(state.reason, vm::reason, Modifier.fillMaxWidth(), enabled = !state.busy, minLines = 3,
                label = { Text(if (decision == CancellationDecision.REQUEST_INFO) "Thông tin cần khách bổ sung" else "Lý do quyết định") },
                supportingText = { Text("${state.reason.length}/1000 ký tự") }, shape = RoundedCornerShape(14.dp))
            TextButton(vm::back, enabled = !state.busy) { Text("Chọn lại") }
        }
    }
}
