package com.foodrescue.app.feature.store.presentation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.menu.presentation.component.MenuAssetPreview
import com.foodrescue.app.feature.menu.presentation.component.MenuItemCard
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.component.*
import com.foodrescue.app.feature.surprisebox.domain.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoreSupervisionDetailScreen(state: StoreSupervisionState, onBack: () -> Unit,
    onSection: (SupervisionSection) -> Unit, onDecide: (StoreRestrictionAction, String?) -> Unit,
    onBox: (String) -> Unit, onMenu: (String) -> Unit, onRefresh: () -> Unit, modifier: Modifier = Modifier,
    onAuditFilter: (AuditFilter) -> Unit = {}, onAuditReload: () -> Unit = {}) {
    val detail = state.detail
    var assetId by rememberSaveable(state.selectedKey) { mutableStateOf<String?>(null) }
    Scaffold(modifier, containerColor = MaterialTheme.colorScheme.background, topBar = {
        Column {
            TopAppBar(title = { Text(detail?.entry?.reference ?: "Giám sát cửa hàng", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = { IconButton(onBack, enabled = !state.busy) { FoodRescueGlyph(FoodRescueIcon.BACK, description = "Quay lại") } },
                actions = { TextButton(onRefresh, enabled = !state.busy) { Text("Làm mới") } })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SupervisionSection.entries.forEach { FilterChip(state.section == it, { onSection(it) }, label = { Text(it.label) }) }
            }
        }
    }) { padding ->
        key(state.selectedKey, state.section) {
            LazyColumn(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { item { StoreErrorMessage(it) } }
                if (detail != null) {
                    val store = detail.entry.store
                    item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(store.profile.name, style = MaterialTheme.typography.headlineSmall)
                        StoreOperatingBadge(store.governance)
                    } }
                    when (state.section) {
                        SupervisionSection.OVERVIEW -> {
                            item { FoodRescueCard {
                                StoreSectionTitle("Đơn đang cần phục vụ")
                                Text("${detail.paidOrders} đơn đã thanh toán", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                                Text("${detail.activeHolds} đơn đang giữ hộp", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Hạn chế quyền bán không hủy đơn đã trả tiền. Các lượt giữ hộp đã xác nhận được tiếp tục thanh toán đến khi hết thời gian giữ.", style = MaterialTheme.typography.bodySmall)
                            } }
                            item { FoodRescueCard {
                                StoreSectionTitle("Thông tin cửa hàng")
                                StoreValue("Địa chỉ", store.profile.fullAddress)
                                StoreValue("Giờ hoạt động", "${store.profile.opensAt} – ${store.profile.closesAt}")
                                StoreValue("Người đại diện", store.profile.contactName)
                                StoreValue("Liên hệ", listOf(store.profile.phone, store.profile.contactEmail).filter(String::isNotBlank).joinToString("\n"))
                            } }
                            item { FoodRescueCard {
                                StoreSectionTitle("Quyền bán trên FoodRescue")
                                store.governance.suspension?.let { Text(it.note, color = MaterialTheme.colorScheme.error); Text(reviewDate(it.atMillis), style = MaterialTheme.typography.bodySmall) }
                                Text(if (store.governance.suspension != null) "Cửa hàng đang bị ẩn khỏi khách hàng." else "Cửa hàng được phép nhận đơn mới ở các đợt bán đủ điều kiện.")
                                val action = if (store.governance.suspension == null) StoreRestrictionAction.SUSPEND_STORE else StoreRestrictionAction.RESTORE_STORE
                                OutlinedButton({ onDecide(action, null) }, Modifier.fillMaxWidth(), enabled = !state.busy && state.error == null) { Text(action.label) }
                            } }
                        }
                        SupervisionSection.MENU -> {
                            item { Text("${detail.menu.items.size} món · Giá niêm yết hiện tại", style = MaterialTheme.typography.titleSmall) }
                            if (detail.menu.items.isEmpty()) item { Text("Cửa hàng chưa cập nhật menu.") }
                            val mismatched = detail.priceAudits.values.count { it.mismatch }
                            if (mismatched > 0) item { StoreErrorMessage("$mismatched món có giá trong hộp đã đóng gói khác giá niêm yết hiện tại. Mở món để đối chiếu.") }
                            items(detail.menu.items, key = { "menu:${it.id}" }) { item ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    MenuItemCard(item, { onMenu(item.id) })
                                    if (detail.priceAudits[item.id]?.mismatch == true) Text("Lệch giá với hộp đã đóng gói",
                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            item { StoreSectionTitle("Bảng giá và tài liệu tham chiếu") }
                            if (detail.menu.documents.isEmpty()) item { Text("Chưa có tài liệu tham chiếu.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            items(detail.menu.documents, key = { "document:${it.id}" }) { asset ->
                                StoreMenuRow(asset.name, "${asset.pageCount} trang · Xem tài liệu", FoodRescueIcon.RECEIPT, { assetId = asset.id })
                            }
                        }
                        SupervisionSection.BATCHES -> {
                            item { Text("${detail.catalog.batches.size} đợt bán", style = MaterialTheme.typography.titleSmall) }
                            if (detail.catalog.batches.isEmpty()) item { Text("Chưa tạo đợt bán.") }
                            items(detail.catalog.batches.sortedByDescending { it.salesStart }, key = { "batch:${it.id}" }) { batch ->
                                SupervisedBatchCard(batch, store.governance, !state.busy && state.error == null) { action -> onDecide(action, batch.id) }
                            }
                        }
                        SupervisionSection.BOXES -> {
                            item { Text("${detail.boxes.size} hộp · Mới đóng gói trước", style = MaterialTheme.typography.titleSmall) }
                            if (detail.boxes.isEmpty()) item { Text("Chưa có hộp được đóng gói.") }
                            items(detail.boxes, key = { "box:${it.id}" }) { box ->
                                StoreMenuRow(box.code, "${box.templateName}\n${box.conditionAt(detail.loadedAt).supervisionLabel} · ${money(box.value)}",
                                    FoodRescueIcon.BAG, { onBox(box.id) })
                            }
                        }
                        SupervisionSection.HISTORY -> if (state.supportsAudit) {
                            item { AuditFilters(state.auditFilter, onAuditFilter) }
                            if (state.auditLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                            state.auditError?.let { item { StoreErrorMessage(it); TextButton(onAuditReload) { Text("Thử lại") } } }
                            val entries = state.audit.orEmpty()
                            if (!state.auditLoading && state.audit != null && entries.isEmpty()) item { Text("Không có hoạt động phù hợp bộ lọc.") }
                            items(entries, key = { "audit:${it.id}" }) { entry -> FoodRescueCard {
                                Text(reviewDate(entry.atMillis), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(auditActionLabel(entry.action), style = MaterialTheme.typography.titleSmall)
                                Text("${entry.actorName} · ${auditRoleLabel(entry.actorRole)} · ${AuditObject.entries.firstOrNull { it.entityType == entry.entityType }?.label ?: entry.entityType}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } }
                        } else {
                            item { Text("Lịch sử vận hành", style = MaterialTheme.typography.titleMedium)
                                Text("Menu hiển thị lần cập nhật gần nhất của từng món. Phiếu đóng gói và quyết định xử lý giữ nguyên lịch sử.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            if (detail.activity.isEmpty()) item { Text("Chưa có hoạt động được ghi nhận.") }
                            items(detail.activity, key = { it.id }) { event -> FoodRescueCard {
                                Text(reviewDate(event.atMillis), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(event.title, style = MaterialTheme.typography.titleSmall)
                                Text(event.detail, style = MaterialTheme.typography.bodyMedium)
                            } }
                        }
                    }
                    item { Text("Cập nhật ${reviewDate(detail.loadedAt)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    detail?.menu?.documents?.find { it.id == assetId }?.let { MenuAssetPreview(it, { assetId = null }) }
}

@Composable
private fun SupervisedBatchCard(batch: SaleBatch, governance: StoreGovernance, enabled: Boolean,
    onDecide: (StoreRestrictionAction) -> Unit) {
    val restriction = governance.blockedBatches[batch.id]
    FoodRescueCard {
        Text(batch.template.name, style = MaterialTheme.typography.titleMedium)
        Text("Đợt ${batch.id.takeLast(8).uppercase()} · ${when (batch.control) {
            BatchControl.DRAFT -> "Bản nháp"; BatchControl.PUBLISHED -> "Đã mở bán"; BatchControl.PAUSED -> "Chủ cửa hàng tạm dừng"; BatchControl.ENDED -> "Đã kết thúc"
        }}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StoreValue("Giá bán / Giá trị tối thiểu", "${money(batch.template.price)} / ${money(batch.template.minimumValue)}")
        StoreValue("Thời gian bán", "${reviewDate(batch.salesStart)} → ${reviewDate(batch.salesEnd)}")
        StoreValue("Thời gian nhận", "${reviewDate(batch.pickupStart)} → ${reviewDate(batch.pickupEnd)}")
        Text("${batch.quantity} hộp · ${batch.sold} đã bán · ${batch.held} đang giữ", style = MaterialTheme.typography.bodySmall)
        if (restriction != null) StoreErrorMessage("Đang ngừng bán: ${restriction.note}")
        else if (governance.suspension != null) Text("Đang bị chặn theo hạn chế toàn cửa hàng.", color = MaterialTheme.colorScheme.error)
        val action = if (restriction == null) StoreRestrictionAction.STOP_BATCH else StoreRestrictionAction.RELEASE_BATCH
        // An ended batch cannot be blocked any more (the server answers 409); there is nothing to decide.
        if (restriction != null || batch.control != BatchControl.ENDED)
            OutlinedButton({ onDecide(action) }, Modifier.fillMaxWidth(), enabled = enabled) { Text(action.label) }
    }
}

internal val BoxCondition.supervisionLabel get() = when (this) {
    BoxCondition.READY -> "Sẵn sàng bàn giao"
    BoxCondition.RECHECK_REQUIRED -> "Cần kiểm tra lại"
    BoxCondition.REJECTED -> "Không đạt"
    BoxCondition.EXPIRED -> "Hết hạn"
    BoxCondition.DELIVERED -> "Đã bàn giao"
}

@Composable
private fun AuditFilters(filter: AuditFilter, onChange: (AuditFilter) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Lịch sử hoạt động", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuditPeriod.entries.forEach { FilterChip(filter.period == it, { onChange(filter.copy(period = it)) }, label = { Text(it.label) }) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AuditObject.entries.forEach { FilterChip(filter.target == it, { onChange(filter.copy(target = it)) }, label = { Text(it.label) }) }
        }
        OutlinedTextField(filter.actor, { onChange(filter.copy(actor = it)) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Người thực hiện (tên hoặc email)") })
    }
}

private val AUDIT_ACTIONS = mapOf(
    "MENU_ITEM_CREATED" to "Thêm món", "MENU_ITEM_UPDATED" to "Cập nhật món", "MENU_PRICE_CHANGED" to "Đổi giá niêm yết",
    "PRICE_DOCUMENT_UPLOADED" to "Gửi tài liệu giá", "BOX_PACKED" to "Đóng gói hộp", "BOX_UNFIT" to "Hộp không đạt",
    "ADMIN_BOX_BLOCK" to "Quản trị viên ngừng bán hộp", "ADMIN_BATCH_BLOCK" to "Quản trị viên chặn đợt bán",
    "SALE_BATCH_BLOCKED" to "Đợt bán bị chặn", "PICKUP_COMPLETED" to "Bàn giao hoàn tất", "NO_SHOW_CONFIRMED" to "Xác nhận khách không đến",
    "STORE_SUSPENDED" to "Cửa hàng bị tạm khóa", "STORE_REACTIVATED" to "Cửa hàng được mở lại",
    "STORE_CHANGE_APPROVED" to "Duyệt đổi thông tin", "STORE_CHANGE_REJECTED" to "Từ chối đổi thông tin",
    "PAYOUT_ACCOUNT_VERIFIED" to "Xác minh tài khoản nhận tiền", "COMPLAINT_CLOSED" to "Đóng khiếu nại",
)
private fun auditActionLabel(action: String) = AUDIT_ACTIONS[action] ?: action.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
private fun auditRoleLabel(role: String) = when (role) {
    "ADMIN" -> "Quản trị viên"; "OWNER" -> "Chủ cửa hàng"; "STAFF" -> "Nhân viên"; "CUSTOMER" -> "Khách hàng"; "SYSTEM" -> "Hệ thống"; else -> role
}
