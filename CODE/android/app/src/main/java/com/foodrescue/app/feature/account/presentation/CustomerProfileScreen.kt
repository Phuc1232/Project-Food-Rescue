package com.foodrescue.app.feature.account.presentation

import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.designsystem.component.FoodRescuePage
import com.foodrescue.app.core.designsystem.component.FoodRescueButton
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.account.domain.isValidCustomerName
import com.foodrescue.app.feature.account.domain.isValidCustomerPhone
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.foodrescue.app.core.designsystem.component.ProfileAvatar
import com.foodrescue.app.core.designsystem.component.AvatarEditor
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException


@Composable
internal fun CustomerProfileScreen(profile: CustomerProfile, onEdit: () -> Unit, onOrders: () -> Unit, onComplaints: () -> Unit,
    onLogout: () -> Unit, onPartner: () -> Unit = {}, isPartner: Boolean = false, onStaff: (() -> Unit)? = null,
    notificationBadge: String? = null, onNotifications: (() -> Unit)? = null,
    /** Extra account cards (e.g. staff invitations) shown under the profile card. */
    extra: @Composable ColumnScope.() -> Unit = {}, onChangePassword: (() -> Unit)? = null,
    onAvatarChanged: suspend () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Text("Tài khoản", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        FoodRescueCard {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                ProfileAvatar(profile.name, profile.avatarFileId?.let { "api/v1/accounts/me/avatar/$it" })
                Text(profile.name, style = MaterialTheme.typography.titleMedium)
            }
            CustomerAvatarEditor(profile, onAvatarChanged)
            HorizontalDivider()
            Text(profile.email, style = MaterialTheme.typography.bodyMedium)
            Text(profile.phone.ifBlank { "Chưa thêm số điện thoại" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) { Text("Chỉnh sửa thông tin") }
            if (onChangePassword != null) TextButton(onClick = onChangePassword, modifier = Modifier.fillMaxWidth()) { Text("Đổi mật khẩu") }
        }
        extra()
        if (onNotifications != null) FoodRescueCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Thông báo", style = MaterialTheme.typography.titleMedium)
                notificationBadge?.let { Badge { Text(it) } }
            }
            TextButton(onNotifications) { Text("Xem thông báo") }
        }
        FoodRescueCard {
            Text("Đơn hàng của tôi", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onOrders) { Text("Xem đơn hàng") }
        }
        FoodRescueCard {
            Text("Khiếu nại của tôi", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onComplaints) { Text("Xem khiếu nại") }
        }
        FoodRescueCard {
            if (onStaff != null) {
                Text("Tài khoản nhân viên", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onStaff) { Text("Vào khu vực nhân viên") }
            } else {
                Text("Đối tác FoodRescue", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onPartner) { Text(if (isPartner) "Vào khu vực cửa hàng" else "Đăng ký đối tác") }
            }
        }
        OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text("Đăng xuất") }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Đăng xuất khỏi FoodRescue?") },
        text = { Text("Bạn cần đăng nhập lại để tiếp tục sử dụng tài khoản trên thiết bị này.") },
        confirmButton = { TextButton(onClick = { confirm = false; onLogout() }) { Text("Đăng xuất") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Ở lại") } })
}

@Composable
internal fun EditCustomerProfileScreen(profile: CustomerProfile, onBack: () -> Unit, onSave: suspend (String, String) -> Boolean, phoneIsLocal: Boolean = false,
    onAvatarChanged: suspend () -> Unit = {}) {
    var name by rememberSaveable { mutableStateOf(profile.name) }
    var phone by rememberSaveable { mutableStateOf(profile.phone) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    BackHandler(busy) { }
    val nameError = !isValidCustomerName(name)
    val phoneError = !isValidCustomerPhone(phone)
    FoodRescuePage("Thông tin cá nhân", { if (!busy) onBack() }, footer = {
        FoodRescueButton(if (busy) "Đang lưu…" else "Lưu thay đổi", {
            if (!busy) {
                busy = true; error = false
                scope.launch {
                    try { if (onSave(name.trim(), phone.trim())) onBack() else error = true }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { error = true }
                    finally { busy = false }
                }
            }
        }, Modifier.fillMaxWidth(), enabled = !busy && !nameError && !phoneError)
    }) {
        ProfileAvatar(profile.name, profile.avatarFileId?.let { "api/v1/accounts/me/avatar/$it" })
        CustomerAvatarEditor(profile, onAvatarChanged)
        Text("Để cửa hàng dễ liên hệ với bạn", style = MaterialTheme.typography.headlineSmall)
        if (error) Text("Chưa lưu được thông tin. Vui lòng thử lại.", color = MaterialTheme.colorScheme.error)
        OutlinedTextField(name, { name = it.take(120) }, label = { Text("Họ và tên") }, singleLine = true, enabled = !busy,
            isError = nameError, supportingText = { if (nameError) Text("Nhập họ tên từ 2 đến 120 ký tự.") },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
        OutlinedTextField(profile.email, {}, readOnly = true, label = { Text("Email") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
        OutlinedTextField(phone, { phone = it.take(13) }, label = { Text("Số điện thoại") }, singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), isError = phoneError,
            supportingText = { if (phoneError) Text("Nhập 10 số bắt đầu bằng 0 hoặc số dạng +84.") else if (phoneIsLocal) Text("Chỉ lưu trên thiết bị này; cửa hàng chưa nhận được số này từ hồ sơ.") },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
    }
}

@Composable
private fun CustomerAvatarEditor(profile: CustomerProfile, onAvatarChanged: suspend () -> Unit) {
    AvatarEditor("api/v1/accounts/me/avatar", profile.avatarFileId != null, profile.avatarSupported, onAvatarChanged)
}
