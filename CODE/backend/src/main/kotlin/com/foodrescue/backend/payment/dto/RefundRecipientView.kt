package com.foodrescue.backend.payment.dto

/** Original sender of the specific incoming payment, supplied by the signed provider notification. */
data class SenderBankAccount(val bank: String, val holder: String, val number: String) {
    override fun toString() = "SenderBankAccount(redacted)"
}

data class RefundRecipientView(val account: SenderBankAccount?, val version: Long)

class SubmitRefundRecipient(
    @field:jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9 ._-]{2,64}") val bank: String,
    @field:jakarta.validation.constraints.Pattern(regexp = "[0-9]{4,34}") val number: String,
    @field:jakarta.validation.constraints.Size(min = 2, max = 120) val holder: String,
    val expectedVersion: Long
)
class ReviewRefundRecipient(val accept: Boolean, val expectedVersion: Long,
    @field:jakarta.validation.constraints.Size(max = 500) val note: String? = null)
