package com.foodrescue.app.feature.store.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.store.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class StoreChangeReviewUiState(
    val items: List<StoreChangeReview> = emptyList(),
    val loading: Boolean = false,
    val pendingOnly: Boolean = true,
    val selectedId: String? = null,
    /** true = approve, false = reject, null = no decision being prepared. */
    val approve: Boolean? = null,
    val reason: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
) {
    val visible: List<StoreChangeReview> get() = if (pendingOnly) items.filter { it.change.status == StoreChangeStatus.PENDING } else items
    val selected: StoreChangeReview? get() = items.firstOrNull { it.change.id == selectedId }
    val pendingCount: Int get() = items.count { it.change.status == StoreChangeStatus.PENDING }
    /** Rejecting needs a reason for the owner; approving may add an optional note. */
    val canSubmit: Boolean get() = !busy && !loading && approve != null && (approve || reason.isNotBlank()) && reason.length <= 2000
}

/** Admin queue of store name/address/location change requests (T3.3). */
internal class StoreChangeReviewViewModel(private val repository: StoreChangeReviewRepository) : ViewModel() {
    var state by mutableStateOf(StoreChangeReviewUiState())
        private set

    suspend fun refresh() {
        if (state.busy) return
        state = state.copy(loading = true)
        state = try { state.copy(items = repository.list(), loading = false, error = null) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { state.copy(loading = false, error = failure.apiErrorOrNull()?.userMessage() ?: READ_ERROR) }
    }

    fun pendingOnly(value: Boolean) { state = state.copy(pendingOnly = value) }
    private var detailWork: kotlinx.coroutines.Job? = null
    fun open(id: String) {
        if (state.busy) return
        detailWork?.cancel()
        state = state.copy(selectedId = id, approve = null, reason = "", error = null, loading = true)
        detailWork = viewModelScope.launch {
            try {
                val detail = repository.detail(id)
                if (state.selectedId == id) state = state.copy(items = state.items.filterNot { it.change.id == id } + detail)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { if (state.selectedId == id) state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: READ_ERROR) }
            finally { if (state.selectedId == id) state = state.copy(loading = false) }
        }
    }
    fun prepare(approve: Boolean) { if (!state.loading && state.error == null && state.selected?.change?.status == StoreChangeStatus.PENDING) state = state.copy(approve = approve, error = null) }
    fun reason(text: String) { state = state.copy(reason = text.take(2000)) }
    fun dismiss() { if (!state.busy) state = state.copy(approve = null, reason = "") }
    fun back() { if (state.busy) return; state = if (state.approve != null) state.copy(approve = null, reason = "") else state.copy(selectedId = null) }
    fun consumeNotice() { state = state.copy(notice = null) }

    fun submit() {
        val selected = state.selected ?: return
        val approve = state.approve ?: return
        if (!state.canSubmit) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val updated = repository.decide(selected.change.id, approve, state.reason)
                state = state.copy(items = state.items.map { if (it.change.id == updated.change.id) updated else it }, approve = null, reason = "",
                    notice = if (approve) "Đã duyệt. Thông tin cửa hàng được cập nhật." else "Đã từ chối yêu cầu thay đổi.")
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: StaleStoreChangeReview) {
                state = state.copy(approve = null, error = "Yêu cầu đã được xử lý hoặc chủ cửa hàng đã hủy. Danh sách đã được tải lại.")
            } catch (failure: Exception) {
                state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa gửi được quyết định. Vui lòng thử lại.")
            } finally { state = state.copy(busy = false) }
            refresh()
        }
    }

    fun clear() { detailWork?.cancel(); state = StoreChangeReviewUiState() }

    private companion object { const val READ_ERROR = "Chưa tải được yêu cầu thay đổi thông tin cửa hàng." }
}
