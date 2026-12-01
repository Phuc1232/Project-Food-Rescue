// AC-06,12,13,14,17,24: ResetPasswordRequest responsibility (FE-BE integration: email + 6-digit code).
package com.foodrescue.backend.auth.dto

import jakarta.validation.constraints.*
class ResetPasswordRequest(
    @field:NotBlank @field:Size(max=255) val email: String,
    @field:NotBlank @field:Pattern(regexp="\\d{6}") val code: String,
    @field:Size(max=512) val newPassword: String
)
