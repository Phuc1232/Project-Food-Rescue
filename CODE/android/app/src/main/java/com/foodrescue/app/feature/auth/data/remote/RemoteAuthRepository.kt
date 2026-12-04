package com.foodrescue.app.feature.auth.data.remote

import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.ApiException
import com.foodrescue.app.core.network.TokenStore
import com.foodrescue.app.core.network.apiCall
import com.foodrescue.app.core.network.apiCallNoContent
import com.foodrescue.app.feature.account.data.remote.AccountApi
import com.foodrescue.app.feature.account.data.remote.AccountProfileDto
import com.foodrescue.app.feature.account.data.remote.ProfileUpdateDto
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.auth.domain.AuthRepository
import com.foodrescue.app.feature.auth.domain.PasswordChangedSignInAgain
import com.foodrescue.app.feature.auth.domain.WrongCurrentPassword
import com.foodrescue.app.feature.auth.domain.StoreAccess

internal class RemoteAuthRepository(
    private val auth: AuthApi,
    private val accounts: AccountApi,
    private val tokens: TokenStore,
) : AuthRepository {
    private var currentDeviceSessionId: String? = null
    override suspend fun sessions() = com.foodrescue.app.core.network.allPages(key = DeviceSessionDto::id) { auth.sessions(page = it) }.also { currentDeviceSessionId = it.firstOrNull { session -> session.current }?.id }.map {
        com.foodrescue.app.feature.auth.domain.DeviceSession(it.id, it.createdAt, it.expiresAt, it.revokedAt, it.current)
    }
    override suspend fun revokeSession(id: String) {
        apiCallNoContent { auth.revokeSession(id) }
        if (id == currentDeviceSessionId) tokens.clear()
    }

    override suspend fun register(name: String, email: String, password: String) =
        apiCallNoContent { auth.register(RegisterDto(email.trim(), password, name.trim())) }

    override suspend fun verifyEmail(email: String, code: String) = apiCallNoContent { auth.verifyEmail(CodeDto(email.trim(), code)) }
    override suspend fun resendVerification(email: String) = apiCallNoContent { auth.resend(EmailDto(email.trim())) }
    override suspend fun forgotPassword(email: String) = apiCallNoContent { auth.forgot(EmailDto(email.trim())) }
    override suspend fun resetPassword(email: String, code: String, newPassword: String) =
        apiCallNoContent { auth.reset(ResetDto(email.trim(), code, newPassword)) }

    override suspend fun login(email: String, password: String): AccountSession {
        val pair = apiCall { auth.login(LoginDto(email.trim(), password)) }
        tokens.write(pair.toTokenPair())
        return try { me() } catch (failure: Exception) { tokens.clear(); throw failure }
    }

    override suspend fun currentSession(): AccountSession? {
        if (tokens.read() == null) return null
        return try { me() } catch (failure: ApiException) {
            if (failure.error is ApiError.Unauthorized) { tokens.clear(); null } else throw failure
        }
    }

    override suspend fun updateDisplayName(name: String, version: Long): AccountSession =
        apiCall { accounts.update(ProfileUpdateDto(name.trim(), version)) }.toSession()

    override suspend fun logout() {
        try { if (tokens.read() != null) apiCallNoContent { auth.logout() } } finally { tokens.clear() }
    }

    override suspend fun logoutAll() {
        try { apiCallNoContent { auth.logoutAll() } } finally { tokens.clear() }
    }

    override suspend fun changePassword(email: String, currentPassword: String, newPassword: String): AccountSession {
        try { apiCallNoContent { auth.changePassword(ChangePasswordDto(currentPassword, newPassword)) } }
        catch (failure: ApiException) {
            // 401 after the token refresh retry = the current password did not match (the session itself is still valid).
            if (failure.error is ApiError.Unauthorized && failure.error.code == "AUTHENTICATION_FAILED") throw WrongCurrentPassword()
            throw failure
        }
        // Every session (including this one) was revoked: sign in again with the new password.
        return try { login(email, newPassword) }
        catch (failure: Exception) { tokens.clear(); throw PasswordChangedSignInAgain() }
    }

    private suspend fun me() = apiCall { accounts.me() }.toSession()
}

internal fun AccountProfileDto.toSession() = AccountSession(
    accountId = id,
    profile = CustomerProfile(displayName, email, avatarFileId = avatarFileId, avatarSupported = avatarSupported),
    version = version,
    isAdmin = "ADMIN" in roles,
    stores = stores.map { StoreAccess(it.storeId, it.owner, it.permissions.toSet()) },
)
