package com.foodrescue.app.feature.store.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.menu.domain.MenuItem
import com.foodrescue.app.feature.menu.presentation.component.*
import com.foodrescue.app.feature.store.domain.StoreSupervisionDetail
import com.foodrescue.app.feature.store.domain.validRestrictionNote
import com.foodrescue.app.feature.store.presentation.component.*
import com.foodrescue.app.feature.surprisebox.domain.*

@Composable
internal fun SupervisedMenuItemScreen(item: MenuItem, onBack: () -> Unit, modifier: Modifier = Modifier,
    audit: com.foodrescue.app.feature.store.domain.MenuPriceAudit? = null) {
    var preview by rememberSaveable(item.id) { mutableStateOf(false) }
    FoodRescuePage("Đối chiếu menu", onBack, modifier) {
        Text(item.name, style = MaterialTheme.typography.headlineMedium)
        MenuStatusBadge(item.status)
        item.photo?.let { photo ->
            MenuPhoto(photo, Modifier.fillMaxWidth().height(210.dp))
            TextButton({ preview = true }) { Text("Xem ảnh món") }
        }
        FoodRescueCard {
            Text(money(item.price), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            StoreValue("Đơn vị", item.unit.label)
            StoreValue("Phân loại", item.category.label)
            StoreValue("Mô tả", item.description)
            StoreValue("Cập nhật gần nhất", reviewDate(item.updatedAtMillis))
        }
        if (audit != null) {
            FoodRescueCard {
                StoreSectionTitle("Lịch sử giá niêm yết")
                if (audit.history.isEmpty()) Text("Chưa đổi giá kể từ khi tạo món.", style = MaterialTheme.typography.bodyMedium)
                audit.history.forEach { change ->
                    Text("${money(change.previous)} → ${money(change.next)}", style = MaterialTheme.typography.titleSmall)
                    Text("${reviewDate(change.atMillis)} · ${change.by}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (change.reason.isNotBlank()) Text("Lý do: ${change.reason}", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                }
            }
            FoodRescueCard {
                StoreSectionTitle("Giá đã lưu trong hộp đã đóng gói")
                if (audit.packed.isEmpty()) Text("Món chưa được đóng vào hộp nào.", style = MaterialTheme.typography.bodyMedium)
                audit.packed.forEach { price ->
                    Text("${money(price.unitPrice)} · ${price.boxCount} hộp · ${price.quantity} phần", style = MaterialTheme.typography.titleSmall)
                    Text("Đóng gói gần nhất ${reviewDate(price.lastPackedAtMillis)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (price.differsFromListed) Text("Khác giá niêm yết hiện tại ${if (price.delta > 0) "+" else ""}${money(price.delta)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    HorizontalDivider()
                }
            }
        }
    }
    if (preview) item.photo?.let { MenuAssetPreview(it, { preview = false }) }
}

@Composable
internal fun SupervisedPackedBoxScreen(box: PackedBox, detail: StoreSupervisionDetail, onBack: () -> Unit,
    modifier: Modifier = Modifier, busy: Boolean = false, error: String? = null, onBlock: ((String) -> Unit)? = null) {
    var reason by rememberSaveable(box.id) { mutableStateOf("") }
    var confirm by rememberSaveable(box.id) { mutableStateOf(false) }
    val blockable = box.conditionAt(detail.loadedAt).let { it == BoxCondition.READY || it == BoxCondition.RECHECK_REQUIRED }
    if (confirm && onBlock != null) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Ngừng bán hộp ${box.code}?") },
        text = { Text("Hộp sẽ không được bán hoặc bàn giao nữa. Đơn đang giữ hay đã thanh toán hộp này sẽ được hệ thống hủy và hoàn tiền nếu không còn hộp thay thế.") },
        confirmButton = { TextButton({ confirm = false; onBlock(reason) }) { Text("Ngừng bán") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Quay lại") } })
    FoodRescuePage(box.code, onBack, modifier) {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        StoreErrorMessage(error)
        Text(box.templateName, style = MaterialTheme.typography.headlineSmall)
        Text(box.conditionAt(detail.loadedAt).supervisionLabel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        FoodRescueCard {
            StoreSectionTitle("Giá trị khi đóng gói")
            Text(money(box.value), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            StoreValue("Cam kết tối thiểu", money(box.minimumValue))
            Text(if (box.value >= box.minimumValue) "Đủ giá trị cam kết · Chênh lệch +${money(box.value - box.minimumValue)}"
                else "Thiếu ${money(box.minimumValue - box.value)} so với cam kết", color = if (box.value >= box.minimumValue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
        Text("Các món thực tế", style = MaterialTheme.typography.titleMedium)
        box.items.forEach { item -> FoodRescueCard {
            Text(item.name, style = MaterialTheme.typography.titleSmall)
            StoreValue("Số lượng", "${item.quantity} ${item.unit.label}")
            StoreValue("Đơn giá lúc đóng gói", money(item.unitPrice))
            StoreValue("Giá trị ghi nhận", money(item.value))
            val current = detail.menu.items.find { it.id == item.itemId }
            if (current == null) Text("Món không còn trong menu hiện tại.", style = MaterialTheme.typography.bodySmall)
            else if (current.price != item.unitPrice || current.unit != item.unit)
                Text("Menu hiện tại: ${money(current.price)} / ${current.unit.label}. Giá trị phiếu đóng gói giữ nguyên.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
        FoodRescueCard {
            StoreSectionTitle("Truy xuất hộp")
            StoreValue("Người đóng gói", box.preparedByName)
            StoreValue("Thời điểm đóng gói", reviewDate(box.packedAt))
            StoreValue("Hạn sử dụng", reviewDate(box.expiresAt))
            StoreValue("Bảo quản", when (box.storage) { BoxStorage.AMBIENT -> "Nhiệt độ thường"; BoxStorage.CHILLED -> "Bảo quản mát"; BoxStorage.FROZEN -> "Đông lạnh" })
            StoreValue("Thông tin dị ứng", box.allergens)
            box.handover?.let { StoreValue("Đã bàn giao cho đơn", it.reference); StoreValue("Thời điểm bàn giao", reviewDate(it.atMillis)) }
            box.noShow?.let { StoreValue("Đơn khách không đến nhận", it.reference) }
        }
        if (onBlock != null && blockable) FoodRescueCard {
            StoreSectionTitle("Ngừng bán hộp vi phạm")
            OutlinedTextField(reason, { reason = it.take(500) }, Modifier.fillMaxWidth(), enabled = !busy, minLines = 2,
                label = { Text("Căn cứ ngừng bán (10–500 ký tự)") })
            OutlinedButton({ confirm = true }, Modifier.fillMaxWidth(), enabled = !busy && validRestrictionNote(reason)) { Text("Ngừng bán hộp này") }
        }
        if (box.inspections.isNotEmpty()) FoodRescueCard {
            StoreSectionTitle("Lịch sử kiểm tra")
            box.inspections.reversed().forEach { inspection ->
                Text(if (inspection.result == InspectionResult.PASSED) "Kiểm tra đạt" else "Không đạt", style = MaterialTheme.typography.titleSmall)
                Text("${reviewDate(inspection.atMillis)} · ${inspection.employeeName}", style = MaterialTheme.typography.bodySmall)
                if (inspection.note.isNotBlank()) Text(inspection.note)
                HorizontalDivider()
            }
        }
    }
}
