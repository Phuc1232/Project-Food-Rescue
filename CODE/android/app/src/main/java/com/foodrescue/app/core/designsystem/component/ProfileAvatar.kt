package com.foodrescue.app.core.designsystem.component

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.foodrescue.app.core.network.ApiImage
import com.foodrescue.app.core.network.saveProfileAvatar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ProfileAvatar(name: String, path: String?, modifier: Modifier = Modifier) {
    Surface(modifier.size(64.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.headlineMedium)
            if (path != null) AsyncImage(ApiImage(path), "Ảnh đại diện $name", Modifier.fillMaxSize().clip(CircleShape),
                contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun AvatarEditor(endpoint: String, hasImage: Boolean, supported: Boolean, onSaved: suspend () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember(endpoint) { mutableStateOf(false) }
    var error by remember(endpoint) { mutableStateOf(false) }
    fun save(uri: Uri?) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try {
                saveProfileAvatar(context, endpoint, uri)
                onSaved()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) save(uri)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = supported && !busy) {
            Text(if (busy) "Đang lưu…" else if (hasImage) "Đổi ảnh đại diện" else "Chọn ảnh đại diện")
        }
        if (hasImage) TextButton({ save(null) }, enabled = supported && !busy) { Text("Gỡ ảnh") }
    }
    if (!supported) Text("Máy chủ chưa hỗ trợ cập nhật ảnh đại diện.", style = MaterialTheme.typography.bodySmall)
    if (error) Text("Chưa lưu được ảnh đại diện. Vui lòng chọn lại ảnh hoặc thử lại.", color = MaterialTheme.colorScheme.error)
}
