package com.foodrescue.app.feature.staff.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.staff.domain.StaffInvitation
import com.foodrescue.app.feature.staff.domain.StaffInvitationRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class StaffInvitationsUiState(
    val invitations: List<StaffInvitation> = emptyList(),
    val loading: Boolean = false,
    /** Invitation whose answer is being sent. */
    val answering: String? = null,
    val error: String? = null,
    val notice: String? = null,
)

/** Pending staff invitations of the signed-in account; the server decides, the list is reloaded after each answer. */
internal class StaffInvitationsViewModel(private val repository: StaffInvitationRepository) : ViewModel() {
    var state by mutableStateOf(StaffInvitationsUiState())
        private set

    suspend fun refresh() {
        if (state.answering != null) return
        state = state.copy(loading = true)
        state = try { state.copy(invitations = repository.pending(), loading = false, error = null) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { state.copy(loading = false, error = failure.apiErrorOrNull()?.userMessage() ?: READ_ERROR) }
    }

    /** [onAccepted] runs after the server accepted, so the caller can reload roles (the account becomes staff). */
    fun respond(id: String, accept: Boolean, onAccepted: suspend () -> Unit = {}) {
        if (state.answering != null || state.invitations.none { it.id == id }) return
        state = state.copy(answering = id, error = null, notice = null)
        viewModelScope.launch {
            var accepted = false
            try {
                repository.respond(id, accept)
                accepted = accept
                state = state.copy(notice = if (accept) "Đã nhận lời mời. Bạn có thể làm việc tại cửa hàng." else "Đã từ chối lời mời.")
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                val error = failure.apiErrorOrNull()
                state = state.copy(error = when {
                    error is ApiError.Conflict || error is ApiError.NotFound -> "Lời mời này đã được xử lý hoặc đã bị thu hồi."
                    error != null -> error.userMessage()
                    else -> WRITE_ERROR
                })
            } finally { state = state.copy(answering = null) }
            refresh()
            if (accepted) runCatching { onAccepted() }
        }
    }

    fun consumeNotice() { state = state.copy(notice = null) }

    private companion object {
        const val READ_ERROR = "Chưa tải được lời mời làm nhân viên."
        const val WRITE_ERROR = "Chưa gửi được câu trả lời. Vui lòng thử lại."
    }
}
