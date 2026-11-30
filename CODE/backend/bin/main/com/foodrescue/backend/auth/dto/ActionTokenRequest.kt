// AC-06,13,20,24: ActionTokenRequest responsibility (FE-BE integration: email + 6-digit code).
package com.foodrescue.backend.auth.dto

import jakarta.validation.constraints.*
class ActionTokenRequest(
    @field:NotBlank @field:Size(max=255) val email: String,
    @field:NotBlank @field:Pattern(regexp="\\d{6}") val code: String
)
