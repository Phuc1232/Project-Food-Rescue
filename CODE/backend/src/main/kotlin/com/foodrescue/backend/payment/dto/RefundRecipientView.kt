package com.foodrescue.backend.payment.dto

/** Original sender of the specific incoming payment, supplied by the signed provider notification. */
data class SenderBankAccount(val bank: String, val holder: String, val number: String) {
    override fun toString() = "SenderBankAccount(redacted)"
}

data class RefundRecipientView(val account: SenderBankAccount?)
