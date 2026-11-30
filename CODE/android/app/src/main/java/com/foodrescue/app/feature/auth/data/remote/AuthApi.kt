package com.foodrescue.app.feature.auth.data.remote

import com.foodrescue.app.core.network.AuthInterceptor
import com.foodrescue.app.core.network.TokenPairDto
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Headers
import retrofit2.http.POST

/** api/v1/auth/... — public calls carry [AuthInterceptor.PUBLIC] so no stale bearer is sent. */
internal interface AuthApi {
    @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/register") suspend fun register(@Body body: RegisterDto): Response<Unit>
    @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/verify-email") suspend fun verifyEmail(@Body body: CodeDto): Response<Unit>
    @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/resend-verification") suspend fun resend(@Body body: EmailDto): Response<Unit>
    @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/login") suspend fun login(@Body body: LoginDto): TokenPairDto
    @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/forgot-password") suspend fun forgot(@Body body: EmailDto): Response<Unit>
    @Headers(AuthInterceptor.PUBLIC) @POST("api/v1/auth/reset-password") suspend fun reset(@Body body: ResetDto): Response<Unit>
    @retrofit2.http.GET("api/v1/auth/sessions") suspend fun sessions(@retrofit2.http.Query("page") page: Int = 0, @retrofit2.http.Query("size") size: Int = 100): com.foodrescue.app.core.network.PageDto<DeviceSessionDto>
    @retrofit2.http.DELETE("api/v1/auth/sessions/{id}") suspend fun revokeSession(@retrofit2.http.Path("id") id: String): Response<Unit>
    @POST("api/v1/auth/logout") suspend fun logout(): Response<Unit>
    @POST("api/v1/auth/logout-all") suspend fun logoutAll(): Response<Unit>
    @POST("api/v1/auth/change-password") suspend fun changePassword(@Body body: ChangePasswordDto): Response<Unit>
}

@Serializable internal data class RegisterDto(val email: String, val password: String, val displayName: String)
@Serializable internal data class CodeDto(val email: String, val code: String)
@Serializable internal data class EmailDto(val email: String)
@Serializable internal data class LoginDto(val email: String, val password: String)
@Serializable internal data class ChangePasswordDto(val currentPassword: String, val newPassword: String)
@Serializable internal data class ResetDto(val email: String, val code: String, val newPassword: String)

@Serializable internal data class DeviceSessionDto(val id: String, val createdAt: String, val expiresAt: String, val revokedAt: String? = null, val current: Boolean)
