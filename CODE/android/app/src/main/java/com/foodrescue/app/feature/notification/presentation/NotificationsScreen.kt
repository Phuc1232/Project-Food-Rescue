package com.foodrescue.app.feature.notification.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.vietnamTimestamp
import com.foodrescue.app.feature.notification.domain.AppNotification

@Composable
internal fun NotificationsScreen(state: NotificationsState, onBack: () -> Unit, onOpen: (AppNotification) -> Unit,
    onLoadMore: () -> Unit, onReadAll: () -> Unit, onReload: () -> Unit, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { onReload() }
    FoodRescuePage("Thông báo", onBack, modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.unread > 0) "${state.unread} chưa đọc" else "Đã đọc hết", Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onReadAll, enabled = state.unread > 0 || state.items.any { it.unread }) { Text("Đánh dấu đã đọc tất cả") }
        }
        state.error?.let { FoodRescueCard { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onReload) { Text("Tải lại") } } }
        if (!state.loading && state.error == null && state.items.isEmpty()) FoodRescueCard {
            FoodRescueGlyph(FoodRescueIcon.BELL, tint = MaterialTheme.colorScheme.primary)
            Text("Chưa có thông báo", style = MaterialTheme.typography.titleMedium)
            Text("Cập nhật về đơn hàng, hoàn tiền và khiếu nại sẽ xuất hiện tại đây.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        state.items.forEach { item ->
            Surface({ onOpen(item) }, Modifier.fillMaxWidth().testTag("notification-${item.id}"), shape = RoundedCornerShape(18.dp),
                color = if (item.unread) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f) else MaterialTheme.colorScheme.surface) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.headline, style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (item.unread) FontWeight.Bold else FontWeight.Normal)
                        item.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                        Text(vietnamTimestamp(item.createdAtMillis), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.target != null) FoodRescueGlyph(FoodRescueIcon.CHEVRON, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (state.hasMore && state.items.isNotEmpty()) OutlinedButton(onLoadMore, Modifier.fillMaxWidth()) { Text("Xem thêm") }
    }
}
