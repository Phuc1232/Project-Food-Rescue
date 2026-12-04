package com.foodrescue.app.feature.account.data.remote

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH

/** GET/PATCH api/v1/accounts/me. */
internal interface AccountApi {
    @GET("api/v1/accounts/me") suspend fun me(): AccountProfileDto
    @PATCH("api/v1/accounts/me") suspend fun update(@Body body: ProfileUpdateDto): AccountProfileDto
}

@Serializable internal data class StoreAccessDto(val storeId: String, val owner: Boolean, val permissions: List<String> = emptyList())
@Serializable internal data class AccountProfileDto(
    val id: String, val email: String, val displayName: String,
    val roles: List<String> = emptyList(), val stores: List<StoreAccessDto> = emptyList(), val version: Long,
    val avatarFileId: String? = null, val avatarSupported: Boolean = false,
)
@Serializable internal data class ProfileUpdateDto(val displayName: String, val version: Long)
