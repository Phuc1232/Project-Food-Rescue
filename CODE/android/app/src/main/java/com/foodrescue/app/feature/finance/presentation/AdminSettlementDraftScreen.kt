package com.foodrescue.app.feature.finance.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*

/** Pick a store and a period; the server snapshots eligible order lines and lists the orders it holds back. */
@Composable
internal fun AdminSettlementDraftScreen(state: AdminFinanceState, onBack: () -> Unit, onStore: (String) -> Unit,
    onStart: (String) -> Unit, onEnd: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier = Modifier) {
    val form = state.draft ?: return
    FoodRescuePage("Lập bảng đối soát", onBack, modifier, footer = {
        FoodRescueButton("Lập bảng đối soát", onSubmit, Modifier.fillMaxWidth().testTag("settlement-draft-submit"), enabled = !state.busy)
    }) {
        Text("Hệ thống gom các đơn đã giao trong kỳ chưa được đối soát. Đơn đang khiếu nại hoặc chờ xử lý được giữ lại và hiện riêng.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FoodRescueCard {
            Text("Cửa hàng", style = MaterialTheme.typography.titleMedium)
            if (form.stores.isEmpty()) Text("Chưa có cửa hàng đang hoạt động.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            form.stores.forEach { store ->
                Row(Modifier.fillMaxWidth().selectable(store.storeId == form.storeId, enabled = !state.busy, role = Role.RadioButton) { onStore(store.storeId) }
                    .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(store.storeId == form.storeId, null, enabled = !state.busy)
                    Spacer(Modifier.width(8.dp)); Text(store.name)
                }
            }
            form.storeError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        OutlinedTextField(form.start, onStart, Modifier.fillMaxWidth().testTag("settlement-draft-start"), enabled = !state.busy, singleLine = true,
            label = { Text("Từ ngày (dd/MM/yyyy)") }, isError = form.periodError != null)
        OutlinedTextField(form.end, onEnd, Modifier.fillMaxWidth().testTag("settlement-draft-end"), enabled = !state.busy, singleLine = true,
            label = { Text("Đến hết ngày (dd/MM/yyyy)") }, isError = form.periodError != null,
            supportingText = { Text(form.periodError ?: "Kỳ mới phải bắt đầu sau kỳ đã xác nhận gần nhất của cửa hàng.") })
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
