package com.foodrescue.backend.payment.controller

import com.foodrescue.backend.common.security.CurrentAccount
import com.foodrescue.backend.payment.dto.SubmitRefundRecipient
import com.foodrescue.backend.payment.service.ManualRefundService
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
class ComplaintRefundRecipientController(private val refunds: ManualRefundService, private val current: CurrentAccount) {
    @PostMapping("/api/v1/complaints/{complaintId}/refunds/{id}/recipient")
    fun submit(@PathVariable complaintId: UUID, @PathVariable id: UUID, @Valid @RequestBody r: SubmitRefundRecipient) =
        refunds.submitRecipient(current.get().accountId, complaintId, id, r)
}
