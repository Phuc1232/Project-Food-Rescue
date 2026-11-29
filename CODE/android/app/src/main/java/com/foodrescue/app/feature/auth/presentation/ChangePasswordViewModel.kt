package com.foodrescue.app.feature.auth.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.auth.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class PasswordField { CURRENT, NEW, CONFIRM }

internal data class ChangePasswordUiState(
    val current: String = "", val new: String = "", val confirm: String = "",
    val attempted: Boolean = false, val busy: Boolean = false, val error: String? = null,
    /** The change succeeded but signing in again failed: the user must sign in with the new password. */
    val signInAgain: Boolean = false,
) {
    val fieldErrors: Map<PasswordField, String> get() = if (!attempted) emptyMap() else buildMap {
        if (current.isEmpty()) put(PasswordField.CURRENT, "Nhập mật khẩu hiện tại.")
        if (!validNewPassword(new)) put(PasswordField.NEW, "Mật khẩu mới cần từ $MIN_PASSWORD_LENGTH đến $MAX_PASSWORD_LENGTH ký tự.")
        else if (new == current) put(PasswordField.NEW, "Mật khẩu mới phải khác mật khẩu hiện tại.")
        if (confirm != new) put(PasswordField.CONFIRM, "Mật khẩu nhập lại chưa khớp.")
    }
}

/** Change password while signed in (all devices are signed out by the server; this device signs in again). */
internal class ChangePasswordViewModel(private val repository: AuthRepository) : ViewModel() {
    var state by mutableStateOf(ChangePasswordUiState())
        private set

    fun change(field: PasswordField, value: String) {
        if (state.busy) return
        val text = value.take(MAX_PASSWORD_LENGTH * 2)
        state = when (field) {
            PasswordField.CURRENT -> state.copy(current = text, error = null)
            PasswordField.NEW -> state.copy(new = text, error = null)
            PasswordField.CONFIRM -> state.copy(confirm = text, error = null)
        }
    }

    /** [onChanged] receives the new session after the server accepted the change and this device signed in again. */
    fun submit(email: String, onChanged: (AccountSession) -> Unit) {
        if (state.busy) return
        state = state.copy(attempted = true, error = null)
        if (state.fieldErrors.isNotEmpty()) return
        state = state.copy(busy = true)
        viewModelScope.launch {
            try {
                val session = repository.changePassword(email, state.current, state.new)
                state = ChangePasswordUiState()
                onChanged(session)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: WrongCurrentPassword) {
                state = state.copy(busy = false, current = "", error = "Mật khẩu hiện tại không đúng.")
            } catch (_: PasswordChangedSignInAgain) {
                state = state.copy(busy = false, signInAgain = true,
                    error = "Đã đổi mật khẩu nhưng chưa đăng nhập lại được. Vui lòng đăng nhập bằng mật khẩu mới.")
            } catch (failure: Exception) {
                state = state.copy(busy = false, error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa đổi được mật khẩu. Vui lòng thử lại.")
            }
        }
    }

    fun reset() { state = ChangePasswordUiState() }
}
