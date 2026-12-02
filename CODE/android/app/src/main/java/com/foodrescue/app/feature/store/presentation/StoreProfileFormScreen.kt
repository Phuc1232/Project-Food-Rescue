package com.foodrescue.app.feature.store.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.designsystem.component.map.*
import com.foodrescue.geography.HcmWards
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.component.*

@Composable
internal fun StoreProfileFormScreen(state: StoreManagementState, email: String, registering: Boolean,
    onEdit: (StoreField, String) -> Unit, onAccept: (Boolean) -> Unit, onNext: () -> Unit,
    onBack: () -> Unit, onSave: () -> Unit, onSaveDraft: () -> Unit, modifier: Modifier = Modifier,
    onChooseLocation: () -> Unit = {}, onAttachDocument: (String, String) -> Unit = { _, _ -> },
    scrollToAddress: Boolean = false, onAddressShown: () -> Unit = {}, onRetryPin: () -> Unit = {}) {
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    var pendingType by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val type = pendingType
        if (uri != null && type != null) {
            try { resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* Some providers only grant access for this session. */ }
            onAttachDocument(type, uri.toString())
        }
        pendingType = null
    }
    val review = registering && state.step == 2
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishInput(action: () -> Unit) { focus.clearFocus(); keyboard?.hide(); action() }
    FoodRescuePage(if (registering) "Đăng ký đối tác" else "Chỉnh sửa cửa hàng", onBack, modifier, footer = {
        Column(Modifier.imePadding()) {
            if (state.errors.isNotEmpty() || state.acceptanceError) {
                Text(if (state.acceptanceError) "Vui lòng xác nhận thông tin trước khi gửi." else "Kiểm tra lại các thông tin được đánh dấu.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            FoodRescueButton(if (state.busy) "Đang lưu…" else if (!registering) "Lưu thay đổi" else if (review) "Gửi hồ sơ" else "Tiếp tục",
                { finishInput(if (registering && !review) onNext else onSave) }, Modifier.fillMaxWidth(), enabled = !state.busy)
            if (registering) TextButton(onClick = { finishInput(onSaveDraft) }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()) { Text("Lưu nháp và quay lại") }
        }
    }) {
        if (registering) {
            val titles = listOf("Cửa hàng của bạn", "Liên hệ & địa điểm", "Kiểm tra hồ sơ")
            Text("BƯỚC " + (state.step + 1) + " / 3", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            Text(titles[state.step], style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { index -> Surface(Modifier.weight(1f).height(4.dp), shape = RoundedCornerShape(4.dp),
                    color = if (index <= state.step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant) {} }
            }
        }
        StoreErrorMessage(state.error)
        if (registering && !review) Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FoodRescueGlyph(FoodRescueIcon.PERSON, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text("Email đăng nhập", style = MaterialTheme.typography.labelMedium)
                    Text(email, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (review) {
            FoodRescueCard {
                StoreSectionTitle("Vị trí nhận hàng")
                val pickup = state.draft.pickupLocation?.takeIf { it.latitude in -85.0..85.0 }
                if (pickup == null) Text("Chưa có ghim. Hãy chọn vị trí trước khi gửi hồ sơ.")
                else key(pickup) {
                    var load by remember { mutableStateOf(MapLoadState.LOADING) }
                    var retry by remember { mutableIntStateOf(0) }
                    NativeLocationMap(listOf(LocationMapPin(1, pickup, "Cửa hàng")), 1, 0, retry, 0, 0,
                        listOf(pickup.latitude, pickup.longitude, 16.0, 0.0), {}, {}, { load = it },
                        Modifier.fillMaxWidth().height(152.dp), mode = LocationMapMode.PREVIEW)
                    if (load == MapLoadState.ERROR) TextButton({ retry++ }) { Text("Tải lại bản đồ") }
                }
                OutlinedButton(onChooseLocation, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (pickup == null) "Chọn vị trí trên bản đồ" else "Sửa vị trí")
                }
            }
            FoodRescueCard { StoreSectionTitle(state.draft.name); StoreProfileValues(state.draft, email) }
            if (state.requiresDocuments) FoodRescueCard {
                StoreSectionTitle("Giấy tờ đính kèm")
                Text("Ảnh (JPEG/PNG/WebP) hoặc PDF, tối đa 10 MB mỗi tệp.", style = MaterialTheme.typography.bodySmall)
                requiredStoreDocuments.forEach { (type, label) ->
                    StoreValue(label, when (type) {
                        in state.uploaded -> "Đã tải lên"
                        in state.documents -> "Đã chọn tệp"
                        else -> "Chưa chọn"
                    })
                    if (type in state.documentErrors) Text("Kiểm tra giấy tờ này.", color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { pendingType = type; runCatching { picker.launch(arrayOf("image/*", "application/pdf")) } },
                        enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(if (type in state.documents) "Chọn lại" else "Chọn tệp") }
                }
            }
            Row(Modifier.fillMaxWidth().toggleable(state.accepted, enabled = !state.busy, role = Role.Checkbox, onValueChange = onAccept)
                .padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                Checkbox(state.accepted, null)
                Text("Tôi xác nhận thông tin cung cấp là chính xác và đồng ý gửi hồ sơ đăng ký đối tác FoodRescue.",
                    Modifier.weight(1f).padding(start = 12.dp, top = 10.dp), style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            if (!registering || state.step == 0) FoodRescueCard {
                StoreSectionTitle("Thông tin cửa hàng")
                if (state.requiresDocuments) Text("Loại hình, người đại diện và email liên hệ chỉ dùng trong bản nháp trên thiết bị, chưa đồng bộ vào hồ sơ cửa hàng.", style = MaterialTheme.typography.bodySmall)
                StoreFormField(StoreField.NAME, state.draft.name, state, onEdit)
                StoreChoiceField(StoreField.CATEGORY.label, state.draft.category, storeCategories,
                    { onEdit(StoreField.CATEGORY, it) }, enabled = !state.busy)
                OutlinedTextField(state.draft.description, { onEdit(StoreField.DESCRIPTION, it) },
                    modifier = Modifier.fillMaxWidth(), label = { Text(StoreField.DESCRIPTION.label) },
                    minLines = 3, maxLines = 6, enabled = !state.busy, shape = RoundedCornerShape(12.dp),
                    isError = StoreField.DESCRIPTION in state.errors, supportingText = { Text(state.draft.description.length.toString() + "/500") })
            }
            if (!registering || state.step == 1) {
                FoodRescueCard {
                    StoreSectionTitle("Thông tin liên hệ")
                    StoreFormField(StoreField.CONTACT, state.draft.contactName, state, onEdit)
                    StoreFormField(StoreField.PHONE, state.draft.phone, state, onEdit, KeyboardType.Phone)
                    StoreFormField(StoreField.EMAIL, state.draft.contactEmail, state, onEdit, KeyboardType.Email)
                    if (!registering) StoreValue("Email đăng nhập", email)
                }
                FoodRescueCard {
                    StoreSectionTitle("Địa điểm nhận hàng")
                    val addressField = remember { BringIntoViewRequester() }
                    val locationButton = remember { BringIntoViewRequester() }
                    val locationError = StoreField.LOCATION in state.errors
                    LaunchedEffect(scrollToAddress, locationError) {
                        if (scrollToAddress) {
                            addressField.bringIntoView()
                            onAddressShown()
                        } else if (locationError) locationButton.bringIntoView()
                    }
                    Box(Modifier.bringIntoViewRequester(addressField)) {
                        StoreFormField(StoreField.ADDRESS, state.draft.address, state, onEdit)
                    }
                    val allAreas = "Tất cả khu vực"
                    StoreChoiceField(StoreField.DISTRICT.label, state.draft.district, listOf(allAreas) + (com.foodrescue.app.core.common.StoreDistricts.labels + HcmWards.districts).distinct(),
                        { onEdit(StoreField.DISTRICT, if (it == allAreas) "" else it) }, enabled = !state.busy,
                        error = StoreField.DISTRICT.errorText.takeIf { StoreField.DISTRICT in state.errors })
                    StoreChoiceField(StoreField.AREA.label, state.draft.area, HcmWards.choices(state.draft.district).map { it.name },
                        { onEdit(StoreField.AREA, it) }, enabled = !state.busy,
                        error = StoreField.AREA.errorText.takeIf { StoreField.AREA in state.errors })
                    StoreValue("Tỉnh / thành phố", "TP. Hồ Chí Minh")
                    StoreValue("Vị trí trên bản đồ", when {
                        state.draft.location == null -> "Chưa chọn vị trí"
                        registering -> state.pinCheck?.message ?: "Chọn phường / xã để kiểm tra ghim."
                        else -> "Đã ghim vị trí cửa hàng"
                    })
                    if (registering && state.pinCheck?.result?.status == com.foodrescue.geography.WardPinStatus.UNKNOWN)
                        TextButton(onClick = onRetryPin) { Text("Thử lại") }
                    if (StoreField.LOCATION in state.errors && (state.draft.location == null ||
                            state.pinCheck?.result?.status == com.foodrescue.geography.WardPinStatus.MATCH))
                        Text(if (state.draft.location == null) StoreField.LOCATION.errorText else "Mở bản đồ và xác nhận vị trí đã ghim.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { finishInput(onChooseLocation) }, enabled = !state.busy &&
                        (!registering || HcmWards.find(state.draft.area, state.draft.district) != null),
                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(locationButton)) {
                        FoodRescueGlyph(FoodRescueIcon.PIN)
                        Text(if (state.draft.location == null) "Chọn vị trí trên bản đồ" else "Điều chỉnh vị trí", Modifier.padding(start = 8.dp))
                    }
                }
                FoodRescueCard {
                    StoreSectionTitle("Giờ hoạt động")
                    StoreFormField(StoreField.OPEN, state.draft.opensAt, state, onEdit, KeyboardType.Text)
                    StoreFormField(StoreField.CLOSE, state.draft.closesAt, state, onEdit, KeyboardType.Text)
                    if (state.draft.closesAt < state.draft.opensAt) Text("Đóng cửa vào ngày hôm sau.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StoreFormField(field: StoreField, value: String, state: StoreManagementState,
    onEdit: (StoreField, String) -> Unit, keyboard: KeyboardType = KeyboardType.Text) {
    FoodRescueTextField(field.label, value, { onEdit(field, it) },
        enabled = !state.busy, error = if (field in state.errors) field.errorText else null,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next))
}

@Composable
internal fun StoreChoiceField(label: String, value: String, choices: List<String>, onChoose: (String) -> Unit,
    enabled: Boolean = true, error: String? = null) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(onClick = { focus.clearFocus(); keyboard?.hide(); expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(14.dp)) {
                Text(value.ifBlank { "Chọn " + label.lowercase() }, Modifier.weight(1f))
                FoodRescueGlyph(FoodRescueIcon.CHEVRON)
            }
            DropdownMenu(expanded && enabled, { expanded = false }, Modifier.heightIn(max = 320.dp)) {
                choices.forEach { item -> DropdownMenuItem(text = { Text(item) }, onClick = { onChoose(item); expanded = false }) }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}
