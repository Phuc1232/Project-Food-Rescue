package com.foodrescue.app.feature.notification.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.feature.notification.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class NotificationsState(val available: Boolean = false, val unread: Long = 0,
    val items: List<AppNotification> = emptyList(), val page: Int = -1, val hasMore: Boolean = true,
    val loading: Boolean = false, val error: String? = null) {
    val badge: String? get() = when { unread <= 0 -> null; unread > 99 -> "99+"; else -> unread.toString() }
}

/** One per signed-in account. [repository] is null in the offline demo (no server inbox): the bell is hidden. */
internal class NotificationsViewModel(private val repository: NotificationRepository?) : ViewModel() {
    var state by mutableStateOf(NotificationsState(available = repository != null))
        private set
    private var listing: Job? = null
    private val reading = Mutex()
    private var revision = 0L

    /** Unread badge while the app is in the foreground (caller runs this inside repeatOnLifecycle(STARTED)). */
    suspend fun pollUnread(intervalMillis: Long = POLL_MILLIS) {
        if (repository == null) return
        while (true) { refreshCountNow(); delay(intervalMillis) }
    }

    fun refreshCount() { if (repository != null) viewModelScope.launch { refreshCountNow() } }

    private suspend fun refreshCountNow() {
        val repo = repository ?: return
        val expected = revision
        try { val count = repo.unreadCount(); if (expected == revision) state = state.copy(unread = count) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* keep the last badge; the list screen reports errors */ }
    }

    fun reload() = load(0, replace = true)
    fun loadMore() { if (state.hasMore && !state.loading) load(state.page + 1, replace = false) }

    private fun load(page: Int, replace: Boolean) {
        val repo = repository ?: return
        if (state.loading && !replace) return
        listing?.cancel()
        state = state.copy(loading = true, error = null)
        listing = viewModelScope.launch {
            try {
                val result = repo.page(page)
                val items = (if (replace) result.items else state.items + result.items).distinctBy { it.id }
                state = state.copy(items = items, page = result.page, hasMore = result.hasMore, loading = false)
                refreshCountNow()
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { state = state.copy(loading = false, error = "Chưa tải được thông báo. Kiểm tra mạng rồi thử lại.") }
        }
    }

    /** Marks the entry read (optimistically) and returns where it leads; the caller navigates. */
    fun select(item: AppNotification, now: Long = System.currentTimeMillis()): NotificationTarget? {
        val repo = repository ?: return item.target
        viewModelScope.launch { reading.withLock {
            val current = state.items.find { it.id == item.id } ?: item
            if (current.unread) {
                revision++
                state = state.copy(unread = (state.unread - 1).coerceAtLeast(0), error = null,
                    items = state.items.map { if (it.id == item.id) it.copy(readAtMillis = now) else it })
                try { val read = repo.markRead(item.id); state = state.copy(items = state.items.map { if (it.id == read.id) read else it }) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    state = state.copy(unread = state.unread + 1,
                        items = state.items.map { if (it.id == item.id) current else it }, error = "Chưa đánh dấu được. Vui lòng thử lại.")
                }
            }
        } }
        return item.target
    }

    fun markAllRead(now: Long = System.currentTimeMillis()) {
        val repo = repository ?: return
        viewModelScope.launch { reading.withLock {
            if (state.unread == 0L && state.items.none { it.unread }) return@withLock
            revision++
            val before = state
            state = state.copy(unread = 0, error = null, items = state.items.map { if (it.unread) it.copy(readAtMillis = now) else it })
            try { repo.markAllRead(); refreshCountNow() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { state = state.copy(unread = before.unread,
                items = state.items.map { current -> before.items.find { it.id == current.id } ?: current },
                error = "Chưa đánh dấu được. Vui lòng thử lại.") }
        } }
    }

    fun clear() { revision++; viewModelScope.coroutineContext.cancelChildren(); state = NotificationsState(available = repository != null) }

    companion object { const val POLL_MILLIS = 60_000L }
}
