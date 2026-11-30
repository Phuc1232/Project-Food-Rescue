package com.foodrescue.app.feature.auth.presentation

import com.foodrescue.app.R
import org.junit.Assert.*
import org.junit.Test

class AuthFlowTest {
    private val registration = AuthUiState(
        page = AuthPage.REGISTER,
        form = AuthFormState("Linh", "linh@example.com", "samplePassword123", "samplePassword123"),
    )

    @Test fun invalidRegistrationStaysOnFormWithFieldErrors() {
        val result = AuthFlow.submit(AuthUiState(page = AuthPage.REGISTER), 100)
        assertEquals(AuthPage.REGISTER, result.page)
        assertEquals(setOf(AuthField.NAME, AuthField.EMAIL, AuthField.PASSWORD, AuthField.CONFIRMATION), result.errors.keys)
        assertNull(result.otp)
    }

    @Test fun registrationVerifiesSixDigitSampleAndClearsPasswords() {
        val challenge = AuthFlow.submit(registration, 100)
        assertEquals(AuthPage.REGISTER_OTP, challenge.page)
        assertEquals("123456", challenge.otp!!.sampleCode)
        val result = AuthFlow.submit(AuthFlow.edit(challenge, AuthField.OTP, "123456"), 101)
        assertEquals(AuthPage.REGISTER_SUCCESS, result.page)
        assertEquals("", result.form.password)
        assertEquals("", result.form.confirmation)
        assertEquals("", result.form.otp)
        assertNull(result.otp)
        assertEquals(AuthPage.LOGIN, AuthFlow.back(result).page)
    }

    @Test fun otpInputRejectsNonAsciiDigitsAndLimitsSixCharacters() {
        val result = AuthFlow.edit(AuthFlow.submit(registration, 100), AuthField.OTP, "12a 34-56789")
        assertEquals("123456", result.form.otp)
    }

    @Test fun incorrectIncompleteAndExpiredCodesHaveDistinctErrors() {
        val challenge = AuthFlow.submit(registration, 100)
        assertEquals(R.string.auth_error_otp_length, AuthFlow.submit(challenge, 101).errors[AuthField.OTP])
        val wrong = AuthFlow.edit(challenge, AuthField.OTP, "000000")
        assertEquals(R.string.auth_error_otp_incorrect, AuthFlow.submit(wrong, 101).errors[AuthField.OTP])
        val correct = AuthFlow.edit(challenge, AuthField.OTP, "123456")
        assertEquals(R.string.auth_error_otp_expired, AuthFlow.submit(correct, 220).errors[AuthField.OTP])
    }

    @Test fun resendEnforcesCooldownAndInvalidatesOldCode() {
        val original = AuthFlow.submit(registration, 100)
        assertEquals(original, AuthFlow.resend(original, 129))
        val resent = AuthFlow.resend(original, 130)
        assertNotEquals(original.otp!!.sampleCode, resent.otp!!.sampleCode)
        assertEquals(160L, resent.otp.resendAtSeconds)
        assertEquals(250L, resent.otp.expiresAtSeconds)
        val stale = AuthFlow.edit(resent, AuthField.OTP, requireNotNull(original.otp.sampleCode))
        assertEquals(R.string.auth_error_otp_incorrect, AuthFlow.submit(stale, 131).errors[AuthField.OTP])
    }

    @Test fun changeEmailKeepsRegistrationFieldsAndInvalidatesChallenge() {
        val result = AuthFlow.back(AuthFlow.submit(registration, 100))
        assertEquals(AuthPage.REGISTER, result.page)
        assertEquals(registration.form, result.form)
        assertNull(result.otp)
        val changed = AuthFlow.edit(result, AuthField.EMAIL, "new@example.com")
        assertEquals("new@example.com", AuthFlow.submit(changed, 101).form.email)
    }

    @Test fun legalBackPreservesAllFieldsAndErrors() {
        val state = registration.copy(legalDocument = LegalDocument.PRIVACY, errors = mapOf(AuthField.EMAIL to R.string.auth_error_email))
        assertEquals(state.copy(legalDocument = null), AuthFlow.back(state))
    }

    @Test fun resetRequiresVerifiedCodeAndMatchingNewPasswordThenReturnsLogin() {
        val reset = AuthUiState(page = AuthPage.FORGOT_PASSWORD, form = AuthFormState(email = "linh@example.com"))
        val challenge = AuthFlow.submit(reset, 100)
        assertEquals(AuthPage.RESET_OTP, challenge.page)
        val verified = AuthFlow.submit(AuthFlow.edit(challenge, AuthField.OTP, requireNotNull(challenge.otp?.sampleCode)), 101)
        assertEquals(AuthPage.NEW_PASSWORD, verified.page)
        val password = AuthFlow.edit(verified, AuthField.PASSWORD, "newSample123")
        assertEquals(R.string.auth_error_confirmation, AuthFlow.submit(password, 102).errors[AuthField.CONFIRMATION])
        val success = AuthFlow.submit(AuthFlow.edit(password, AuthField.CONFIRMATION, "newSample123"), 103)
        assertEquals(AuthPage.RESET_SUCCESS, success.page)
        assertEquals("", success.form.password)
        val login = AuthFlow.back(success)
        assertEquals(AuthPage.LOGIN, login.page)
        assertEquals("linh@example.com", login.form.email)
    }

    @Test fun loginRequiresValidFieldsAndExplicitPreviewDialog() {
        val invalid = AuthFlow.submit(AuthUiState(page = AuthPage.LOGIN), 100)
        assertNull(invalid.dialog)
        val valid = AuthFlow.submit(registration.copy(page = AuthPage.LOGIN), 100)
        assertEquals(AuthDialog.LOGIN_PREVIEW, valid.dialog)
        assertEquals(AuthPage.LOGIN, valid.page)
        assertEquals(AuthPage.LOGIN, AuthFlow.back(valid).page)
        assertNull(AuthFlow.back(valid).dialog)
    }

    @Test fun changingFlowClearsSensitiveFields() {
        val result = AuthFlow.navigate(registration, AuthPage.FORGOT_PASSWORD)
        assertEquals("", result.form.password)
        assertEquals("", result.form.confirmation)
        assertEquals(registration.form.email, result.form.email)
    }
}
