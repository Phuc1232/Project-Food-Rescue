package com.foodrescue.app.feature.order.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.order.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

internal data class AdminCancellationsUiState(
    val items: List<AdminCancellationItem> = emptyList(),
    val loading: Boolean = false,
    val openOnly: Boolean = true,
    val selectedId: String? = null,
    val selected: AdminCancellationCase? = null,
    val decision: CancellationDecision? = null,
    val reason: String = "",
    val refund: String = "",
    val storeFault: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
) {
    val visible: List<AdminCancellationItem> get() = if (openOnly) items.filter { it.status.open } else items
    val openCount: Int get() = items.count { it.status.open }
    val selectedItem: AdminCancellationItem? get() = items.firstOrNull { it.id == selectedId }
    val approvedAmount: Long? get() = selected?.let { approvedCancellationRefund(it, refund, storeFault) }
    val canSubmit: Boolean get() = !busy && selected?.request?.status?.open == true && decision != null &&
        reason.trim().length in 1..1000 && (decision != CancellationDecision.APPROVE || approvedAmount != null)
}

/** Admin queue of customer cancellation requests (T7.3): approve with a refund, reject, or ask for information. */
internal class AdminCancellationsViewModel(private val repository: AdminCancellationRepository) : ViewModel() {
    var state by mutableStateOf(AdminCancellationsUiState())
        private set

    suspend fun refresh() {
        if (state.busy) return
        state = state.copy(loading = true)
        state = try { state.copy(items = repository.list(), loading = false, error = null) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { state.copy(loading = false, error = failure.apiErrorOrNull()?.userMessage() ?: READ_ERROR) }
    }

    fun openOnly(value: Boolean) { state = state.copy(openOnly = value) }

    fun open(id: String) {
        state = state.copy(selectedId = id, selected = null, decision = null, reason = "", refund = "", storeFault = false, error = null)
        load(id)
    }

    fun reload() { state.selectedId?.let(::load) }

    private fun load(id: String) {
        state = state.copy(busy = true)
        viewModelScope.launch {
            state = try { state.copy(selected = repository.detail(id).takeIf { state.selectedId == id }, busy = false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { state.copy(busy = false, error = failure.apiErrorOrNull()?.userMessage() ?: READ_ERROR) }
        }
    }

    fun prepare(decision: CancellationDecision) {
        val case = state.selected ?: return
        if (!case.request.status.open) return
        state = state.copy(decision = decision, error = null,
            refund = if (decision == CancellationDecision.APPROVE) case.verifiedPaid.toString() else state.refund)
    }
    fun reason(text: String) { state = state.copy(reason = text.take(1000)) }
    fun refund(text: String) { state = state.copy(refund = text.filter(Char::isDigit).take(12)) }
    fun storeFault(value: Boolean) {
        val case = state.selected ?: return
        state = state.copy(storeFault = value, refund = if (value) case.verifiedPaid.toString() else state.refund)
    }
    fun back() {
        if (state.busy) return
        state = if (state.decision != null) state.copy(decision = null) else state.copy(selectedId = null, selected = null, error = null)
    }
    fun consumeNotice() { state = state.copy(notice = null) }

    fun submit() {
        val case = state.selected ?: return
        val decision = state.decision ?: return
        if (!state.canSubmit) return
        val reason = state.reason.trim()
        val amount = state.approvedAmount.takeIf { decision == CancellationDecision.APPROVE }
        val fault = state.storeFault && decision == CancellationDecision.APPROVE
        // Same decision payload → same key: a retry after a lost response is answered from the server's record.
        val key = UUID.nameUUIDFromBytes("${case.request.id}:$decision:$reason:$amount:$fault".toByteArray()).toString()
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val updated = repository.decide(case.request.id, decision, reason, amount, fault, key)
                state = state.copy(selected = updated, decision = null, reason = "", notice = when (decision) {
                    CancellationDecision.APPROVE -> "Đã chấp thuận hủy đơn. Khoản hoàn được chuyển sang hàng chờ hoàn tiền."
                    CancellationDecision.REJECT -> "Đã từ chối yêu cầu hủy."
                    CancellationDecision.REQUEST_INFO -> "Đã yêu cầu khách bổ sung thông tin."
                })
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                val error = failure.apiErrorOrNull()
                state = state.copy(error = when {
                    error is ApiError.Conflict -> "Yêu cầu hoặc đơn hàng đã thay đổi (khách rút yêu cầu, đơn đã bàn giao…). Đã tải lại."
                    error is ApiError.Network || error is ApiError.Server -> "Chưa rõ kết quả. Bấm xác nhận lại để kiểm tra (không xử lý trùng)."
                    error != null -> error.userMessage()
                    else -> "Chưa gửi được quyết định. Vui lòng thử lại."
                })
                if (error is ApiError.Conflict) runCatching { state = state.copy(selected = repository.detail(case.request.id), decision = null) }
            } finally { state = state.copy(busy = false) }
            refresh()
        }
    }

    fun clear() { state = AdminCancellationsUiState() }

    private companion object { const val READ_ERROR = "Chưa tải được yêu cầu hủy đơn." }
}
