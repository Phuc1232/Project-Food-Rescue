package com.foodrescue.app.feature.auth.presentation

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.R
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.auth.domain.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Without a repository: offline preview (values live in memory; nothing authenticates or sends e-mail).
 * With a repository: real register → e-mail OTP → login / forgot → OTP → new password against the API.
 */
class AuthViewModel internal constructor(
    private val repository: AuthRepository?,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() / 1_000 },
) : ViewModel() {
    constructor() : this(null)

    var uiState by mutableStateOf(AuthUiState(remote = repository != null))
        private set

    /** Set after a successful real login; the route hands it to the session and calls [consumeSignedIn]. */
    internal var signedIn by mutableStateOf<AccountSession?>(null)
        private set

    fun navigate(page: AuthPage) { if (!uiState.busy) uiState = AuthFlow.navigate(uiState, page) }
    fun back() { if (!uiState.busy) uiState = AuthFlow.back(uiState) }
    fun edit(field: AuthField, value: String) { uiState = AuthFlow.edit(uiState, field, value).copy(message = null) }
    fun tick() { uiState = uiState.copy(nowSeconds = clock()) }

    fun submit() {
        val repo = repository ?: run { uiState = AuthFlow.submit(uiState, clock()); return }
        if (uiState.busy) return
        val state = uiState
        when (state.page) {
            AuthPage.REGISTER_OTP, AuthPage.RESET_OTP -> submitCode(repo, state)
            AuthPage.LOGIN, AuthPage.REGISTER, AuthPage.FORGOT_PASSWORD, AuthPage.NEW_PASSWORD -> {
                val errors = AuthFlow.validate(state)
                val valid = state.copy(errors = errors, message = null, form = state.form.copy(email = state.form.email.trim()))
                uiState = valid
                if (errors.isEmpty()) submitForm(repo, valid)
            }
            else -> Unit
        }
    }

    fun resend() {
        val repo = repository ?: run { uiState = AuthFlow.resend(uiState, clock()); return }
        val state = uiState
        if (state.busy || clock() < (state.otp?.resendAtSeconds ?: 0)) return
        run(state) {
            if (state.page == AuthPage.REGISTER_OTP) repo.resendVerification(state.form.email) else repo.forgotPassword(state.form.email)
            uiState = uiState.copy(otp = codeSent(), form = uiState.form.copy(otp = ""), errors = emptyMap(),
                message = "Đã gửi mã mới tới ${state.form.email}.")
        }
    }

    private fun submitCode(repo: AuthRepository, state: AuthUiState) {
        if (state.form.otp.length != 6) { uiState = state.copy(errors = mapOf(AuthField.OTP to R.string.auth_error_otp_length)); return }
        if (state.page == AuthPage.RESET_OTP) {
            // The server checks the code together with the new password (one call), so keep it for the next page.
            uiState = state.copy(page = AuthPage.NEW_PASSWORD, errors = emptyMap(), message = null,
                form = state.form.copy(password = "", confirmation = ""))
            return
        }
        run(state) {
            repo.verifyEmail(state.form.email, state.form.otp)
            uiState = uiState.copy(page = AuthPage.REGISTER_SUCCESS, form = AuthFlow.clearSecrets(uiState.form), otp = null, errors = emptyMap())
        }
    }

    private fun submitForm(repo: AuthRepository, state: AuthUiState) = run(state) {
        val form = state.form
        when (state.page) {
            AuthPage.LOGIN -> {
                val session = repo.login(form.email, form.password)
                uiState = uiState.copy(form = AuthFlow.clearSecrets(uiState.form))
                signedIn = session
            }
            AuthPage.REGISTER -> {
                repo.register(form.name, form.email, form.password)
                uiState = uiState.copy(page = AuthPage.REGISTER_OTP, otp = codeSent(), form = AuthFlow.clearSecrets(uiState.form))
            }
            AuthPage.FORGOT_PASSWORD -> {
                repo.forgotPassword(form.email)
                uiState = uiState.copy(page = AuthPage.RESET_OTP, otp = codeSent(), form = AuthFlow.clearSecrets(uiState.form))
            }
            AuthPage.NEW_PASSWORD -> {
                repo.resetPassword(form.email, form.otp, form.password)
                uiState = uiState.copy(page = AuthPage.RESET_SUCCESS, form = AuthFlow.clearSecrets(uiState.form), otp = null)
            }
            else -> Unit
        }
    }

    private fun run(state: AuthUiState, block: suspend () -> Unit) {
        uiState = uiState.copy(busy = true, message = null)
        viewModelScope.launch {
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { uiState = failed(state, failure) }
            finally { uiState = uiState.copy(busy = false) }
        }
    }

    private fun failed(state: AuthUiState, failure: Exception): AuthUiState {
        val error = failure.apiErrorOrNull()
        val current = uiState
        return when {
            error?.code == "INVALID_ACTION_TOKEN" && state.page == AuthPage.NEW_PASSWORD ->
                current.copy(page = AuthPage.RESET_OTP, form = current.form.copy(otp = "", password = "", confirmation = ""),
                    errors = mapOf(AuthField.OTP to R.string.auth_error_otp_incorrect),
                    message = "Mã không đúng hoặc đã hết hạn. Nhập lại mã hoặc gửi mã mới.")
            error?.code == "INVALID_ACTION_TOKEN" ->
                current.copy(errors = mapOf(AuthField.OTP to R.string.auth_error_otp_incorrect), form = current.form.copy(otp = ""),
                    message = "Mã không đúng hoặc đã hết hạn. Sai 5 lần mã sẽ bị hủy, khi đó hãy gửi mã mới.")
            error is ApiError.Unauthorized && state.page == AuthPage.LOGIN ->
                current.copy(form = current.form.copy(password = ""),
                    message = "Email hoặc mật khẩu không đúng, hoặc email chưa được xác minh / tài khoản đang bị khóa.")
            error is ApiError.Conflict && state.page == AuthPage.REGISTER ->
                current.copy(errors = mapOf(AuthField.EMAIL to R.string.auth_error_email_taken), message = null)
            error != null -> current.copy(message = error.userMessage())
            else -> current.copy(message = "Đã có lỗi. Vui lòng thử lại.")
        }
    }

    private fun codeSent(): AuthOtpState { val now = clock(); return AuthOtpState(null, now + CODE_TTL_SECONDS, now + RESEND_AFTER_SECONDS) }

    internal fun consumeSignedIn() { signedIn = null; uiState = AuthUiState(remote = repository != null) }

    fun openLegal(document: LegalDocument) {
        uiState = uiState.copy(legalDocument = document, dialog = null)
    }

    fun dismissDialog() { uiState = uiState.copy(dialog = null) }

    fun reset() { signedIn = null; uiState = AuthUiState(remote = repository != null) }

    fun enterPreview(onAuthenticated: (String, String) -> Unit) {
        if (uiState.dialog != AuthDialog.LOGIN_PREVIEW) return
        val name = uiState.form.name.trim().ifBlank { uiState.form.email.substringBefore('@') }
        val email = uiState.form.email.trim()
        uiState = uiState.copy(dialog = null, form = AuthFlow.clearSecrets(uiState.form))
        onAuthenticated(name, email)
    }

    private companion object {
        /** Server default AUTH_VERIFY_TTL / AUTH_RESET_TTL = 15 minutes. */
        const val CODE_TTL_SECONDS = 15 * 60L
        const val RESEND_AFTER_SECONDS = 60L
    }
}
