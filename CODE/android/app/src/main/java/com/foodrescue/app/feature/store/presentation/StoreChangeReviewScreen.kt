package com.foodrescue.app.feature.store.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.component.*

internal val StoreChangeStatus.reviewLabel get() = when (this) {
    StoreChangeStatus.PENDING -> "Chờ duyệt"; StoreChangeStatus.APPROVED -> "Đã duyệt"; StoreChangeStatus.REJECTED -> "Đã từ chối"
    StoreChangeStatus.CANCELLED -> "Chủ cửa hàng đã hủy"; StoreChangeStatus.UNKNOWN -> "Không xác định"
}

/** List + detail + decision of store change requests; handles its own back navigation while a request is open. */
@Composable
internal fun StoreChangeReviewScreen(state: StoreChangeReviewUiState, onPendingOnly: (Boolean) -> Unit, onOpen: (String) -> Unit,
    onBack: () -> Unit, onPrepare: (Boolean) -> Unit, onReason: (String) -> Unit, onSubmit: () -> Unit, onRefresh: () -> Unit,
    modifier: Modifier = Modifier) {
    val selected = state.selected
    if (selected != null) {
        BackHandler(onBack = onBack)
        StoreChangeReviewDetail(state, selected, onBack, onPrepare, onReason, onSubmit, modifier)
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Đổi thông tin cửa hàng", style = MaterialTheme.typography.titleLarge)
                Text("${state.pendingCount} yêu cầu chờ duyệt", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onRefresh, enabled = !state.loading && !state.busy) { Text("Làm mới") }
        } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(state.pendingOnly, { onPendingOnly(true) }, label = { Text("Chờ duyệt") })
            FilterChip(!state.pendingOnly, { onPendingOnly(false) }, label = { Text("Tất cả") })
        } }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { item { StoreErrorMessage(it) } }
        if (!state.loading && state.visible.isEmpty()) item {
            Text(if (state.pendingOnly) "Không có yêu cầu nào đang chờ duyệt." else "Chưa có yêu cầu thay đổi nào.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.visible, key = { it.change.id }) { review ->
            Surface({ onOpen(review.change.id) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface, enabled = !state.busy) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(review.storeName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(review.change.status.reviewLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Text(changedFields(review.change).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    Text("${review.requestedBy} · ${reviewDate(review.change.requestedAtMillis)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun changedFields(change: StoreProfileChange) = buildList {
    if (change.proposed.name != null) add("Tên")
    if (change.proposed.address != null) add("Địa chỉ")
    if (change.proposed.latitude != null || change.proposed.longitude != null) add("Vị trí bản đồ")
}.ifEmpty { listOf("Thông tin cửa hàng") }

private fun position(values: StoreChangeValues) = if (values.latitude != null && values.longitude != null)
    "%.6f, %.6f".format(values.latitude, values.longitude) else ""

@Composable
private fun StoreChangeReviewDetail(state: StoreChangeReviewUiState, review: StoreChangeReview, onBack: () -> Unit,
    onPrepare: (Boolean) -> Unit, onReason: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier) {
    val change = review.change
    val pending = change.status == StoreChangeStatus.PENDING
    FoodRescuePage("Yêu cầu đổi thông tin", onBack, modifier, footer = if (pending && state.approve != null) ({
        FoodRescueButton(if (state.busy) "Đang gửi…" else if (state.approve == true) "Xác nhận duyệt" else "Xác nhận từ chối",
            onSubmit, Modifier.fillMaxWidth(), enabled = state.canSubmit)
    }) else null) {
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        FoodRescueCard {
            Text(review.storeName, style = MaterialTheme.typography.titleMedium)
            StoreValue("Trạng thái", change.status.reviewLabel)
            StoreValue("Người gửi", listOf(review.requestedBy, review.requestedByEmail).filter(String::isNotBlank).joinToString(" · "))
            StoreValue("Gửi lúc", reviewDate(change.requestedAtMillis))
            review.note?.takeIf(String::isNotBlank)?.let { StoreValue("Ghi chú của chủ cửa hàng", it) }
        }
        FoodRescueCard {
            Text("Thay đổi đề nghị", style = MaterialTheme.typography.titleMedium)
            if (change.proposed.name != null) Comparison("Tên cửa hàng", change.current.name.orEmpty(), change.proposed.name)
            if (change.proposed.address != null) Comparison("Địa chỉ", change.current.address.orEmpty(), change.proposed.address)
            if (change.proposed.latitude != null || change.proposed.longitude != null)
                Comparison("Vị trí (vĩ độ, kinh độ)", position(change.current), position(change.proposed))
        }
        if (!pending) FoodRescueCard {
            Text("Kết quả xử lý", style = MaterialTheme.typography.titleMedium)
            change.resolvedAtMillis?.let { StoreValue("Thời gian", reviewDate(it)) }
            review.resolvedBy?.let { StoreValue("Người xử lý", it) }
            change.reason?.takeIf(String::isNotBlank)?.let { StoreValue("Lý do / ghi chú", it) }
        }
        StoreErrorMessage(state.error)
        if (pending) {
            if (state.approve == null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ onPrepare(true) }, Modifier.weight(1f), enabled = !state.busy) { Text("Duyệt") }
                OutlinedButton({ onPrepare(false) }, Modifier.weight(1f), enabled = !state.busy) { Text("Từ chối") }
            } else {
                Text(if (state.approve == true) "Duyệt sẽ cập nhật ngay tên/địa chỉ/vị trí hiển thị cho khách."
                    else "Chủ cửa hàng sẽ thấy lý do từ chối.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(state.reason, onReason, Modifier.fillMaxWidth(), enabled = !state.busy, minLines = 3,
                    label = { Text(if (state.approve == true) "Ghi chú (không bắt buộc)" else "Lý do từ chối (bắt buộc)") },
                    supportingText = { Text("${state.reason.length}/2000 ký tự") }, shape = RoundedCornerShape(14.dp))
                TextButton(onBack, enabled = !state.busy) { Text("Chọn lại") }
            }
        }
    }
}

@Composable
private fun Comparison(label: String, before: String, after: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text("Hiện tại: " + before.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Đề nghị: " + after.ifBlank { "—" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}
