package com.foodrescue.app.feature.finance.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.finance.presentation.component.*
import com.foodrescue.app.feature.store.presentation.component.reviewDate

@Composable
internal fun OwnerFinanceDetailsScreen(vm: OwnerFinanceDetailsViewModel) {
    val state = vm.state
    LaunchedEffect(vm) { if (state.index == null) vm.refresh() }
    val ledger = state.ledger; val settlement = state.settlement
    if (ledger != null || settlement != null) {
        BackHandler(onBack = vm::back)
        FoodRescuePage(if (ledger != null) "Sổ cái đơn hàng" else "Chi tiết đối soát", vm::back) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (ledger != null) {
                OrderLedgerCard(ledger)
                TextButton({ vm.ledger(ledger.orderId) }, enabled = !state.loading) { Text("Tải lại sổ cái") }
            } else if (settlement != null) {
                FoodRescueCard {
                    Text(settlement.code, style = MaterialTheme.typography.titleMedium)
                    Text("${reviewDate(settlement.startsAt)} – ${reviewDate(settlement.endsAt)}")
                    Text(settlement.status); FinanceAmounts(settlement.amounts)
                }
                FoodRescueCard { Text("Chi tiết phát sinh"); FinanceAmounts(settlement.lines) }
                settlement.holds.forEach { FoodRescueCard { Text("Khoản đang giữ / cần kiểm tra"); Text(it) } }
                settlement.payouts.forEach { FoodRescueCard { Text("Lệnh chi"); Text(it) } }
                settlement.orders.forEach { order -> OutlinedButton({ vm.ledger(order.id) }, enabled = !state.loading) { Text("Sổ cái ${order.code}") } }
                TextButton({ vm.settlement(settlement.id) }, enabled = !state.loading) { Text("Tải lại đối soát") }
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Sổ cái & đối soát", style = MaterialTheme.typography.titleLarge); TextButton(vm::refresh, enabled = !state.loading) { Text("Làm mới") } }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        item { Text("Các kỳ đối soát", style = MaterialTheme.typography.titleMedium) }
        if (state.index?.settlements?.isEmpty() == true) item { Text("Chưa có kỳ đối soát.") }
        items(state.index?.settlements.orEmpty(), key = { "settlement:${it.id}" }) { item ->
            OutlinedButton({ vm.settlement(item.id) }, Modifier.fillMaxWidth(), enabled = !state.loading) { Text("${item.code} · ${item.status} · ${money(item.payable)}") }
        }
        item { Text("Sổ cái từng đơn", style = MaterialTheme.typography.titleMedium) }
        if (state.index?.orders?.isEmpty() == true) item { Text("Chưa có đơn hàng.") }
        items(state.index?.orders.orEmpty(), key = { "order:${it.id}" }) { item ->
            OutlinedButton({ vm.ledger(item.id) }, Modifier.fillMaxWidth(), enabled = !state.loading) { Text(item.code) }
        }
    }
}
@Composable
internal fun OwnerStoreHistoryScreen(vm: OwnerFinanceDetailsViewModel, onBack: () -> Unit) {
    val state = vm.state
    LaunchedEffect(vm) { vm.history() }
    FoodRescuePage("Lịch sử cửa hàng", onBack) {
        TextButton(vm::history, enabled = !state.loading) { Text("Tải lại") }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.history?.isEmpty() == true) Text("Chưa có hoạt động được ghi nhận.")
        state.history?.forEach { event -> FoodRescueCard {
            Text(event.action.replace('_', ' '), style = MaterialTheme.typography.titleSmall)
            Text("${reviewDate(event.atMillis)} · ${event.actor}", style = MaterialTheme.typography.bodySmall)
            event.changes.forEach { Text(it) }
        } }
    }
}
