package com.foodrescue.app.feature.surprisebox.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.feature.store.presentation.component.StoreErrorMessage
import com.foodrescue.app.feature.surprisebox.domain.*
import com.foodrescue.app.feature.surprisebox.presentation.component.BoxChoice
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import android.content.Intent
import coil3.compose.AsyncImage
import com.foodrescue.app.core.network.ApiImage

@Composable
internal fun BoxTemplateEditorScreen(state: OwnerBoxesUiState, onBack: () -> Unit, onEdit: (BoxTemplateDraft) -> Unit,
    onSave: () -> Unit, onCalculateValue: () -> Unit, modifier: Modifier = Modifier) {
    val draft = state.templateDraft
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            onEdit(draft.copy(coverUri = uri.toString()))
        }
    }
    fun error(field: BoxField) = field.message.takeIf { field in state.fields }
    FoodRescuePage(if (draft.id == null) "Tạo mẫu hộp" else "Chỉnh sửa mẫu hộp", onBack, modifier, footer = {
        FoodRescueButton(if (state.busy) "Đang lưu…" else "Lưu mẫu hộp", onSave, Modifier.fillMaxWidth(), enabled = !state.busy)
    }) {
        Text("Một bất ngờ thật ngon", style = MaterialTheme.typography.headlineMedium)
        StoreErrorMessage(state.error)
        if (state.supportsCover) {
            Text("Ảnh bìa hộp", style = MaterialTheme.typography.titleMedium)
            val image = draft.coverUri ?: draft.coverFileId?.let { ApiImage("api/v1/files/$it/content") }
            if (image != null) AsyncImage(image, "Ảnh bìa mẫu hộp", Modifier.fillMaxWidth().height(180.dp), contentScale = ContentScale.Crop)
            OutlinedButton({ picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }, enabled = !state.busy) {
                Text(if (image == null) "Chọn ảnh bìa" else "Đổi ảnh bìa")
            }
            if (draft.coverUri != null) TextButton({ onEdit(draft.copy(coverUri = null)) }, enabled = !state.busy) { Text("Bỏ ảnh mới chọn") }
            Text(error(BoxField.COVER) ?: "JPEG, PNG hoặc WebP, tối đa 10 MB.",
                color = if (BoxField.COVER in state.fields) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FoodRescueTextField("Tên mẫu hộp", draft.name, { onEdit(draft.copy(name = it)) }, enabled = !state.busy,
            placeholder = "Ví dụ: Hộp bánh cuối ngày", error = error(BoxField.NAME) ?: error(BoxField.DUPLICATE))
        BoxChoice("Nhóm thực phẩm", draft.category, BoxCategory.entries, { it.label }, { onEdit(draft.copy(category = it)) }, enabled = !state.busy)
        FoodRescueTextField("Mô tả hộp", draft.description, { onEdit(draft.copy(description = it)) }, enabled = !state.busy,
            placeholder = "Loại thực phẩm và đặc điểm của hộp", error = error(BoxField.DESCRIPTION))
        FoodRescueTextField("Thông tin dị ứng", draft.allergens, { onEdit(draft.copy(allergens = it)) }, enabled = !state.busy,
            placeholder = "Ví dụ: Có sữa, trứng và lúa mì", error = error(BoxField.ALLERGENS))
        HorizontalDivider()
        Text("Giá trị dành cho khách", style = MaterialTheme.typography.titleLarge)
        FoodRescueTextField("Giá trị tối thiểu (đ)", draft.minimumValue, { onEdit(draft.copy(minimumValue = it)) }, enabled = !state.busy,
            placeholder = "120000", error = error(BoxField.VALUE), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedButton(onClick = onCalculateValue, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text("Tính từ menu")
        }
        FoodRescueTextField("Giá bán hộp (đ)", draft.price, { onEdit(draft.copy(price = it)) }, enabled = !state.busy,
            placeholder = "49000", error = error(BoxField.PRICE), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        if (draft.id != null) Text("Thay đổi mẫu áp dụng cho đợt bán mới. Các đợt đã tạo giữ nguyên thông tin.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
