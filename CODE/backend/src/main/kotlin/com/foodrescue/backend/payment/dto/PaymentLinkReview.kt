package com.foodrescue.backend.payment.dto

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.util.UUID

data class PaymentLinkReview(val id: UUID, val orderCode: String, val providerOrderCode: Long,
    val expectedAmount: Long, val observedPaid: Long?)

data class ResolveLinkReview(@field:NotBlank @field:Size(min = 10, max = 1000) val note: String)
