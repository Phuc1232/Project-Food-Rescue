package com.foodrescue.app.feature.auth.domain

import com.foodrescue.app.feature.account.domain.CustomerProfile

/** Store the signed-in account may act for (from GET /accounts/me): owner, or staff with permission codes. */
internal data class StoreAccess(val storeId: String, val owner: Boolean, val permissions: Set<String>)

/** Server-backed session facts. Roles are decided by the backend, never by the e-mail address. */
internal data class AccountSession(
    val accountId: String,
    val profile: CustomerProfile,
    val version: Long,
    val isAdmin: Boolean,
    val stores: List<StoreAccess>,
) {
    val ownedStore: StoreAccess? get() = stores.firstOrNull { it.owner }
    val staffStores: List<StoreAccess> get() = stores.filterNot { it.owner }
}

/** Real authentication against the FoodRescue API (codes are the 6-digit OTP from e-mail). */
internal interface AuthRepository {
    suspend fun register(name: String, email: String, password: String)
    suspend fun verifyEmail(email: String, code: String)
    suspend fun resendVerification(email: String)
    suspend fun login(email: String, password: String): AccountSession
    suspend fun forgotPassword(email: String)
    suspend fun resetPassword(email: String, code: String, newPassword: String)
    /** Restores the session from stored tokens; null when signed out. */
    suspend fun currentSession(): AccountSession?
    suspend fun updateDisplayName(name: String, version: Long): AccountSession
    suspend fun logout()
    suspend fun logoutAll()
    suspend fun sessions(): List<DeviceSession> = emptyList()
    suspend fun revokeSession(id: String) { throw UnsupportedOperationException() }
    /**
     * Changes the password of the signed-in account. The server ends every session (all devices), so the repository
     * signs in again with the new password and returns the new session. Throws [WrongCurrentPassword] when the current
     * password is wrong and [PasswordChangedSignInAgain] when the change succeeded but signing in again did not.
     */
    suspend fun changePassword(email: String, currentPassword: String, newPassword: String): AccountSession =
        throw UnsupportedOperationException()
}

internal class WrongCurrentPassword : IllegalArgumentException()
internal class PasswordChangedSignInAgain : IllegalStateException()

/** Server policy: 12..128 Unicode code points. */
internal fun validNewPassword(value: String) = value.codePointCount(0, value.length) in MIN_PASSWORD_LENGTH..MAX_PASSWORD_LENGTH

/** Server password policy (RegisterRequest/ResetPasswordRequest): 12..128 code points. */
internal const val MIN_PASSWORD_LENGTH = 12
internal const val MAX_PASSWORD_LENGTH = 128

internal data class DeviceSession(val id: String, val createdAt: String, val expiresAt: String, val revokedAt: String?, val current: Boolean)
