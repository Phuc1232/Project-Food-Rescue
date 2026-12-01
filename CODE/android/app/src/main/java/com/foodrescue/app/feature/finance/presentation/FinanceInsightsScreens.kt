package com.foodrescue.app.feature.finance.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.store.presentation.component.*

private val ORDER_STATUS = mapOf("PENDING_PAYMENT" to "Chờ thanh toán", "CONFIRMED" to "Đã xác nhận", "HANDOVER_IN_PROGRESS" to "Đang bàn giao",
    "COMPLETED" to "Hoàn tất", "CANCELLED" to "Đã hủy", "EXPIRED" to "Hết hạn giữ", "PENDING_NO_SHOW" to "Chờ xác nhận no-show", "NO_SHOW" to "Khách không đến")

@Composable
private fun StatTile(label: String, amount: Long, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(money(amount), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun StatGrid(values: List<Pair<String, Long>>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        values.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, amount) -> StatTile(label, amount, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** UC-79: period and store filters, money tiles, orders by status, per-store table. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FinanceStatisticsScreen(state: FinanceStatisticsUiState, onPeriod: (StatsPeriod) -> Unit, onStore: (String?) -> Unit,
    onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    var chooseStore by remember { mutableStateOf(false) }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Thống kê tài chính", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onRefresh, enabled = !state.loading) { Text("Làm mới") }
        } }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsPeriod.entries.forEach { FilterChip(state.period == it, { onPeriod(it) }, label = { Text(it.label) }) }
        } }
        item { OutlinedButton({ chooseStore = true }, Modifier.fillMaxWidth()) {
            Text("Cửa hàng: " + (state.stores.firstOrNull { it.storeId == state.storeId }?.name ?: "Tất cả"))
        } }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { item { FinanceError(it, onRefresh, !state.loading) } }
        val stats = state.statistics
        if (stats != null) {
            item { FoodRescueCard {
                StoreSectionTitle("${stats.totalOrders} đơn hàng")
                if (stats.ordersByStatus.isEmpty()) Text("Không có đơn trong khoảng này.")
                stats.ordersByStatus.entries.sortedByDescending { it.value }.forEach { (status, count) ->
                    Row { Text(ORDER_STATUS[status] ?: status, Modifier.weight(1f)); Text("$count") }
                }
            } }
            item { StoreSectionTitle("Dòng tiền") }
            item { StatGrid(listOf("Tiền đã thu (xác minh)" to stats.totals.collected, "Đã hoàn cho khách" to stats.totals.refunded,
                "Dòng tiền ròng" to stats.totals.netCash, "Doanh thu đơn hoàn tất" to stats.totals.completedRevenue,
                "Hoa hồng nền tảng" to stats.totals.netCommission, "Cửa hàng được hưởng" to stats.totals.storeEntitlement)) }
            item { StoreSectionTitle("Đối soát và chi trả") }
            item { StatGrid(listOf("Đang giữ lại" to stats.totals.held, "Còn phải chi (đã chốt)" to stats.totals.remainingPayable,
                "Lệnh chi đang chờ" to stats.totals.pendingPayout, "Đã chi (xác minh)" to stats.totals.paidOut,
                "Ước tính tổng phải chi" to stats.totals.estimatedPayable)) }
            if (state.storeId == null && stats.byStore.isNotEmpty()) {
                item { StoreSectionTitle("Theo cửa hàng") }
                items(stats.byStore, key = { it.storeId }) { store -> FoodRescueCard {
                    Text(store.name, style = MaterialTheme.typography.titleSmall)
                    Text("${store.orders} đơn · doanh thu ${money(store.totals.completedRevenue)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Hoa hồng ${money(store.totals.netCommission)} · còn phải chi ${money(store.totals.estimatedPayable)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } }
            }
        }
    }
    if (chooseStore) AlertDialog(onDismissRequest = { chooseStore = false }, title = { Text("Chọn cửa hàng") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            item { TextButton({ chooseStore = false; onStore(null) }) { Text("Tất cả cửa hàng") } }
            items(state.stores, key = { it.storeId }) { store -> TextButton({ chooseStore = false; onStore(store.storeId) }) { Text(store.name) } }
        }
    }, confirmButton = { TextButton({ chooseStore = false }) { Text("Đóng") } })
}

private fun bucketLabel(code: String) = when (code) {
    "UNASSIGNED" -> "Chưa khớp đơn"; "RECEIVED" -> "Đã nhận, chờ kiểm tra"; "REFUND_PENDING" -> "Đang hoàn"
    "REFUNDED" -> "Đã hoàn"; "APPLIED" -> "Đã áp dụng cho đơn"; else -> code
}

/** BR-30: payments list + detail with "assign to order" and "reconcile with payOS now". */
@Composable
internal fun AdminPaymentsScreen(vm: AdminPaymentsViewModel, modifier: Modifier = Modifier) {
    val state = vm.state
    val selected = state.selected
    if (selected != null) {
        BackHandler(onBack = vm::back)
        FoodRescuePage("Giao dịch ${selected.reference.takeLast(12)}", vm::back, modifier, footer = if (selected.assignable) ({
            FoodRescueButton(if (state.busy) "Đang gán…" else "Gán cho đơn", vm::assign, Modifier.fillMaxWidth(), enabled = state.canAssign)
        }) else null) {
            FoodRescueCard {
                Text(money(selected.amount), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                StoreValue("Trạng thái", bucketLabel(selected.bucket) + " · " + selected.status)
                StoreValue("Mã giao dịch ngân hàng", selected.reference)
                selected.providerOrderCode?.let { StoreValue("Mã đơn payOS", it.toString()) }
                StoreValue("Đơn hàng", selected.orderCode ?: "Chưa khớp đơn nào")
                StoreValue("Nhận lúc", reviewDate(selected.receivedAtMillis))
                selected.verifiedAtMillis?.let { StoreValue("Xác minh lúc", reviewDate(it)) }
                selected.refundReason?.let { StoreValue("Lý do hoàn", it) }
            }
            if (state.detailLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            StoreErrorMessage(state.error)
            TextButton({ vm.open(selected.id) }, enabled = !state.detailLoading && !state.busy) { Text("Tải lại chi tiết giao dịch") }
            state.money?.let { moneySummary -> FoodRescueCard {
                Text("Dòng tiền đơn ${moneySummary.orderCode}", style = MaterialTheme.typography.titleMedium)
                com.foodrescue.app.feature.finance.presentation.component.FinanceAmounts(moneySummary.amounts)
                moneySummary.payments.forEach { payment -> Text("${payment.reference} · ${money(payment.amount)} · ${payment.status}", style = MaterialTheme.typography.bodySmall) }
            } }
            state.ledger?.let { com.foodrescue.app.feature.finance.presentation.component.OrderLedgerCard(it) }
            if (selected.assignable) {
                Text("Chỉ gán khi đã đối chiếu nội dung chuyển khoản, số tiền và thời điểm với đơn. Tiền không tự xác nhận đơn: sau khi gán, " +
                    "khoản này vào hàng chờ hoàn tiền (Tài chính → Hoàn tiền) để chuyển trả khách.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(state.orderCode, vm::orderCode, Modifier.fillMaxWidth(), enabled = !state.busy, singleLine = true,
                    label = { Text("Mã đơn (FR…)") })
                OutlinedTextField(state.note, vm::note, Modifier.fillMaxWidth(), enabled = !state.busy, minLines = 3,
                    label = { Text("Căn cứ đối chiếu (10–1000 ký tự)") })
            } else Text("Giao dịch này không cần gán thủ công.", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Giao dịch thanh toán", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(vm::refresh, enabled = !state.loading && !state.busy) { Text("Làm mới") }
        } }
        item { FoodRescueCard {
            Text("Đối soát thanh toán payOS", style = MaterialTheme.typography.titleMedium)
            Text("Kiểm tra một lượt các yêu cầu thanh toán đang mở trên toàn hệ thống. Nếu liên kết đã hủy hoặc hết hạn, hệ thống có thể cho đơn đang chờ thanh toán hết hạn và trả hộp về kho. Khoản payOS báo đã thu nhưng thiếu thông báo thanh toán sẽ được đánh dấu để kiểm tra.")
            OutlinedButton(vm::reconcile, Modifier.fillMaxWidth(), enabled = !state.busy) { Text("Đối soát với payOS") }
        } }
        if (vm.supportsLedgerReconciliation) item { FoodRescueCard {
            Text("Đối chiếu sổ cái nội bộ", style = MaterialTheme.typography.titleMedium)
            Text("Quét một lượt sự kiện trên toàn hệ thống và ghi bù bút toán còn thiếu cho đơn hoàn tất, khách không đến nhận hoặc khiếu nại đã đóng. Thao tác này chỉ cập nhật sổ nội bộ.")
            OutlinedButton(vm::reconcileLedger, Modifier.fillMaxWidth(), enabled = !state.busy) { Text("Kiểm tra và ghi bù bút toán") }
        } }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PaymentBucket.entries.forEach { FilterChip(state.bucket == it, { vm.bucket(it) }, label = { Text(it.label) }) }
        } }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { item { StoreErrorMessage(it) } }
        if (state.bucket in setOf(PaymentBucket.ALL, PaymentBucket.NEEDS_ACTION)) items(state.linkReviews, key = { "link:${it.id}" }) { review ->
            var editing by remember(review.id) { mutableStateOf(false) }
            var basis by remember(review.id) { mutableStateOf("") }
            FoodRescueCard {
                Text("Cần kiểm tra mã payOS · ${review.providerOrderCode}", style = MaterialTheme.typography.titleMedium)
                StoreValue("Đơn hàng", review.orderCode)
                StoreValue("Số tiền cần thu", money(review.expectedAmount))
                StoreValue("payOS báo đã nhận", review.observedPaid?.let { money(it) } ?: "Chưa xác định")
                Text(if (review.observedPaid != null && review.observedPaid != review.expectedAmount)
                    "Mã đã tồn tại, số tiền không khớp." else "Chưa xác định được liên kết thuộc đơn này.")
                TextButton({ editing = true }, enabled = !state.busy) { Text("Ghi kết quả đối chiếu") }
            }
            if (editing) AlertDialog(onDismissRequest = { editing = false }, title = { Text("Xác nhận mã thuộc đơn khác?") },
                text = { Column {
                    Text("Chỉ xác nhận sau khi đã tra giao dịch gốc. Khách có thể tạo QR mới nếu đơn còn hạn giữ hộp.")
                    OutlinedTextField(basis, { basis = it.take(1000) }, label = { Text("Căn cứ đối chiếu") })
                } }, confirmButton = { TextButton({ editing = false; vm.resolveForeignLink(review.id, basis) },
                    enabled = !state.busy && basis.trim().length >= 10) { Text("Xác nhận thuộc đơn khác") } },
                dismissButton = { TextButton({ editing = false }) { Text("Để sau") } })
        }
        if (state.loaded && !state.loading && state.payments.isEmpty() && state.linkReviews.isEmpty()) item {
            Text(if (state.bucket == PaymentBucket.NEEDS_ACTION) "Không có giao dịch cần xử lý." else "Không có giao dịch.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(state.payments, key = { it.id }) { payment ->
            Surface({ vm.open(payment.id) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { Text(money(payment.amount), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Text(bucketLabel(payment.bucket), style = MaterialTheme.typography.labelMedium,
                            color = if (payment.assignable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                    Text((payment.orderCode ?: "Chưa khớp đơn") + " · " + payment.reference, style = MaterialTheme.typography.bodySmall)
                    Text(reviewDate(payment.receivedAtMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun entitlementStatusLabel(code: String) = EntitlementStatus.entries.firstOrNull { it.name == code }?.label ?: when (code) {
    "PENDING" -> "Chờ hết hạn phản ánh"; else -> code
}
private fun holdReasonLabel(code: String) = when (code) {
    "OPEN_COMPLAINT" -> "Đơn đang có khiếu nại"; "AWAITING_NOTIFICATION_RECEIPT" -> "Chờ khách nhận thông báo no-show"
    "WITHIN_DISPUTE_WINDOW" -> "Trong thời hạn khách phản ánh no-show"; else -> code.lowercase().replace('_', ' ')
}
private fun entryTypeLabel(code: String) = when (code) {
    "STORE_PAYABLE" -> "Doanh thu đơn đã giao"; "NO_SHOW_COMPENSATION" -> "Bù đắp khách không đến"; else -> code
}

/** UC-48: entitlement summary and items for the owner's store. */
@Composable
internal fun StoreEntitlementsScreen(state: StoreEntitlementsUiState, onStatus: (EntitlementStatus) -> Unit, onPeriod: (StatsPeriod) -> Unit,
    onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Khoản cửa hàng được nhận", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onRefresh, enabled = !state.loading) { Text("Làm mới") }
        } }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatsPeriod.entries.forEach { FilterChip(state.period == it, { onPeriod(it) }, label = { Text(it.label) }) }
        } }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EntitlementStatus.entries.forEach { FilterChip(state.status == it, { onStatus(it) }, label = { Text(it.label) }) }
        } }
        if (state.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        state.error?.let { item { FinanceError(it, onRefresh, !state.loading) } }
        val data = state.data
        if (data != null) {
            item { StatGrid(listOf("Đủ điều kiện đối soát" to data.summary.totalEligible, "Từ bán hàng" to data.summary.salesEligible,
                "Bù đắp no-show" to data.summary.noShowEligible, "Đang giữ" to data.summary.totalHeld,
                "Giữ do no-show" to data.summary.heldNoShow, "Giữ do tranh chấp" to data.summary.heldDisputed,
                "Không được nhận" to data.summary.forfeitedNoShow)) }
            item { Text("Khoản đang giữ sẽ được đối soát khi hết thời hạn phản ánh hoặc khiếu nại được giải quyết.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (data.items.isEmpty()) item { Text("Không có khoản nào trong khoảng này.") }
            items(data.items, key = { it.id }) { entry -> FoodRescueCard {
                Row { Text(entry.orderCode.ifBlank { "Đơn" }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(money(entry.net), style = MaterialTheme.typography.titleSmall) }
                Text("${entryTypeLabel(entry.type)} · ${entitlementStatusLabel(entry.status)}", style = MaterialTheme.typography.bodyMedium)
                if (entry.adjustment != 0L) Text("Gốc ${money(entry.gross)} · điều chỉnh ${money(entry.adjustment)}", style = MaterialTheme.typography.bodySmall)
                entry.holdReason?.let { Text("Lý do giữ: ${holdReasonLabel(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Text(reviewDate(entry.atMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } }
        }
    }
}
