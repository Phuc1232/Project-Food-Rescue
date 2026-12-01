package com.foodrescue.app.feature.auth.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.designsystem.component.FoodRescueGlyph
import com.foodrescue.app.core.designsystem.component.FoodRescueIcon
import com.foodrescue.app.core.util.vietnamTimestamp
import com.foodrescue.app.feature.auth.domain.AuthRepository
import com.foodrescue.app.feature.auth.domain.DeviceSession
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PAGE_SIZE = 5

internal class SessionGroups(sessions: List<DeviceSession>, now: Instant) {
    private val ordered = sessions.sortedByDescending { Instant.parse(it.createdAt) }
    private val active = ordered.filter { it.revokedAt == null && Instant.parse(it.expiresAt) > now }
    val current = active.firstOrNull { it.current }
    val others = active.filterNot { it.current }
    val history = ordered.filter { it.revokedAt != null || Instant.parse(it.expiresAt) <= now }
    val nextExpiry = active.minOfOrNull { Instant.parse(it.expiresAt) }
    val summary = when {
        current == null -> "${others.size} phiên đang hoạt động"
        others.isEmpty() -> "Chỉ thiết bị này đang đăng nhập"
        else -> "Thiết bị này · ${others.size} phiên khác đang hoạt động"
    }
}

private fun displayTime(value: String) = vietnamTimestamp(Instant.parse(value).toEpochMilli())

@Composable
internal fun DeviceSessionsCard(repository: AuthRepository, onLogoutCurrent: (() -> Unit)? = null) {
    var sessions by remember(repository) { mutableStateOf<List<DeviceSession>?>(null) }
    var now by remember { mutableStateOf(Instant.now()) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var target by remember { mutableStateOf<DeviceSession?>(null) }
    val scope = rememberCoroutineScope()
    val groups = remember(sessions, now) { sessions?.let { SessionGroups(it, now) } }

    LaunchedEffect(groups?.nextExpiry) {
        val expiry = groups?.nextExpiry ?: return@LaunchedEffect
        delay((expiry.toEpochMilli() - System.currentTimeMillis()).coerceAtLeast(1L) + 1)
        now = Instant.now()
    }
    suspend fun reload() {
        busy = true
        error = null
        try {
            sessions = repository.sessions()
            now = Instant.now()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "Chưa tải được phiên đăng nhập. Vui lòng thử lại." }
        finally { busy = false }
    }
    LaunchedEffect(repository) { reload() }
    FoodRescueCard {
        Text("Phiên đăng nhập", style = MaterialTheme.typography.titleMedium)
        Text(groups?.summary ?: error ?: "Đang tải phiên đăng nhập…")
        TextButton({ managing = true }) { Text("Quản lý phiên") }
    }
    if (managing) Dialog(onDismissRequest = { if (target == null) managing = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        SessionsScreen(groups, busy, error, onBack = { managing = false },
            onRefresh = { scope.launch { reload() } },
            onRevoke = { target = it }, allowCurrentLogout = onLogoutCurrent != null)
    }
    target?.let { selected ->
        AlertDialog(onDismissRequest = { if (!busy) target = null },
            title = { Text(if (selected.current) "Đăng xuất khỏi thiết bị này?" else "Kết thúc phiên đăng nhập?") },
            text = { Text("Phiên đăng nhập lúc ${displayTime(selected.createdAt)} sẽ kết thúc.") },
            dismissButton = { TextButton({ target = null }, enabled = !busy) { Text("Ở lại") } },
            confirmButton = { TextButton({
                if (selected.current) {
                    target = null
                    onLogoutCurrent?.invoke()
                } else scope.launch {
                    busy = true
                    error = null
                    try {
                        repository.revokeSession(selected.id)
                        val endedAt = Instant.now().toString()
                        sessions = sessions?.map { if (it.id == selected.id) it.copy(revokedAt = endedAt) else it }
                        reload()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { error = "Chưa kết thúc được phiên. Vui lòng thử lại." }
                    finally { busy = false; target = null }
                }
            }, enabled = !busy) { Text(if (selected.current) "Đăng xuất" else "Kết thúc phiên") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionsScreen(groups: SessionGroups?, busy: Boolean, error: String?, onBack: () -> Unit,
    onRefresh: () -> Unit, onRevoke: (DeviceSession) -> Unit, allowCurrentLogout: Boolean) {
    var activeLimit by rememberSaveable { mutableIntStateOf(PAGE_SIZE) }
    var historyLimit by rememberSaveable { mutableIntStateOf(PAGE_SIZE) }
    var historyOpen by rememberSaveable { mutableStateOf(false) }
    Scaffold(modifier = Modifier.fillMaxSize(), topBar = {
        TopAppBar(title = { Text("Quản lý phiên") }, navigationIcon = {
            IconButton(onBack) { FoodRescueGlyph(FoodRescueIcon.BACK, description = "Quay lại") }
        }, actions = { TextButton(onRefresh, enabled = !busy) { Text("Làm mới") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (error != null) item { Text(error, color = MaterialTheme.colorScheme.error) }
            groups?.current?.let { current -> item(key = current.id) {
                SessionRow(current, "Thiết bị này", if (allowCurrentLogout && !busy) onRevoke else null)
            } }
            if (groups != null) {
                item { Text("Phiên khác đang hoạt động (${groups.others.size})", style = MaterialTheme.typography.titleMedium) }
                items(groups.others.take(activeLimit), key = { it.id }) {
                    SessionRow(it, "Phiên đăng nhập", if (busy) null else onRevoke)
                }
                if (activeLimit < groups.others.size) item {
                    TextButton({ activeLimit += PAGE_SIZE }) { Text("Xem thêm phiên") }
                }
                if (groups.history.isNotEmpty()) item {
                    TextButton({ historyOpen = !historyOpen; historyLimit = PAGE_SIZE }) {
                        Text(if (historyOpen) "Thu gọn lịch sử" else "Lịch sử (${groups.history.size})")
                    }
                }
                if (historyOpen) {
                    items(groups.history.take(historyLimit), key = { it.id }) {
                        SessionRow(it, if (it.revokedAt != null) "Đã đăng xuất" else "Đã hết hạn", null)
                    }
                    if (historyLimit < groups.history.size) item {
                        TextButton({ historyLimit += PAGE_SIZE }) { Text("Xem thêm lịch sử") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionRow(session: DeviceSession, title: String, onRevoke: ((DeviceSession) -> Unit)?) {
    FoodRescueCard {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text("Đăng nhập lúc ${displayTime(session.createdAt)}")
        val end = session.revokedAt
        Text(if (end == null) "Hết hạn lúc ${displayTime(session.expiresAt)}" else "Kết thúc lúc ${displayTime(end)}",
            style = MaterialTheme.typography.bodySmall)
        if (onRevoke != null) TextButton({ onRevoke(session) }) {
            Text(if (session.current) "Đăng xuất khỏi thiết bị này" else "Kết thúc phiên")
        }
    }
}
