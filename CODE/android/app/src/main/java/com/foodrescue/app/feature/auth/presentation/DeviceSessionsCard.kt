package com.foodrescue.app.feature.auth.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.feature.auth.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun DeviceSessionsCard(repository: AuthRepository, onCurrentRevoked: () -> Unit) {
    var sessions by remember(repository) { mutableStateOf<List<DeviceSession>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<DeviceSession?>(null) }
    val scope = rememberCoroutineScope()
    suspend fun reload() {
        busy = true; error = null
        try { sessions = repository.sessions() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Chưa tải được phiên đăng nhập. Vui lòng thử lại." }
        finally { busy = false }
    }
    LaunchedEffect(repository) { reload() }
    FoodRescueCard {
        Text("Phiên đăng nhập", style = MaterialTheme.typography.titleMedium)
        Text("Xem và thu hồi quyền truy cập trên từng phiên.")
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        sessions.forEach { session ->
            HorizontalDivider()
            Text(if (session.current) "Thiết bị hiện tại" else "Phiên ${session.id.takeLast(8)}")
            Text("Đăng nhập: ${session.createdAt}", style = MaterialTheme.typography.bodySmall)
            Text("Hết hạn: ${session.expiresAt}", style = MaterialTheme.typography.bodySmall)
            if (session.revokedAt != null) Text("Đã thu hồi", style = MaterialTheme.typography.labelMedium)
            else TextButton({ target = session }, enabled = !busy) { Text("Thu hồi phiên") }
        }
        TextButton({ scope.launch { reload() } }, enabled = !busy) { Text("Làm mới") }
    }
    target?.let { session -> AlertDialog(onDismissRequest = { if (!busy) target = null },
        title = { Text("Thu hồi phiên đăng nhập?") },
        text = { Text(if (session.current) "Bạn sẽ đăng xuất khỏi thiết bị hiện tại." else "Phiên này sẽ không còn quyền truy cập tài khoản.") },
        confirmButton = { TextButton({ scope.launch {
            busy = true; error = null
            try {
                repository.revokeSession(session.id)
                target = null
                if (session.current) onCurrentRevoked() else reload()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { target = null; error = "Chưa thu hồi được phiên. Vui lòng thử lại." }
            finally { busy = false }
        } }, enabled = !busy) { Text("Thu hồi") } },
        dismissButton = { TextButton({ target = null }, enabled = !busy) { Text("Quay lại") } }) }
}
