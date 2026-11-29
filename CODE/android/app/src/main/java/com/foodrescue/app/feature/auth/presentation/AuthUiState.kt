package com.foodrescue.app.feature.auth.presentation

enum class AuthPage {
    WELCOME, LOGIN, REGISTER, FORGOT_PASSWORD, REGISTER_OTP, RESET_OTP,
    NEW_PASSWORD, REGISTER_SUCCESS, RESET_SUCCESS,
}

enum class AuthField { NAME, EMAIL, PASSWORD, CONFIRMATION, OTP }

enum class AuthDialog { LOGIN_PREVIEW, REGISTER_PREVIEW, RESET_PREVIEW }

data class AuthFormState(
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val confirmation: String = "",
    val otp: String = "",
)

/** [sampleCode] is shown only in the offline preview; with the real API the code arrives by e-mail. */
data class AuthOtpState(
    val sampleCode: String?,
    val expiresAtSeconds: Long,
    val resendAtSeconds: Long,
)

data class AuthUiState(
    val page: AuthPage = AuthPage.WELCOME,
    val form: AuthFormState = AuthFormState(),
    val errors: Map<AuthField, Int> = emptyMap(),
    val dialog: AuthDialog? = null,
    val legalDocument: LegalDocument? = null,
    val otp: AuthOtpState? = null,
    val nowSeconds: Long = 0,
    val sampleSequence: Int = 0,
    /** true when screens talk to the FoodRescue API instead of the offline preview. */
    val remote: Boolean = false,
    /** A request is running; buttons are disabled to avoid double submission. */
    val busy: Boolean = false,
    /** Server or network failure text for the current page. */
    val message: String? = null,
)
