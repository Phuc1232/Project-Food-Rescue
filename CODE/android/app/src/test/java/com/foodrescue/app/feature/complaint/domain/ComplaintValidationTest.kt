package com.foodrescue.app.feature.complaint.domain

import org.junit.Assert.*
import org.junit.Test

class ComplaintValidationTest {
    private val order = ComplaintOrder("order", "FR123456789ABC", "Tiệm bánh Ban Mai", "Hộp bánh", 2, 78_000, 1_000)
    private val draft = ComplaintDraft("case", order.id, ComplaintReason.FOOD_QUALITY, "Thực phẩm trong hộp có dấu hiệu hư hỏng.")

    @Test fun orderReasonAndMeaningfulDescriptionAreRequired() {
        assertEquals(ComplaintIssue.ORDER_REQUIRED, complaintIssue(draft.copy(orderId = null), listOf(order), emptyList()))
        assertEquals(ComplaintIssue.REASON_REQUIRED, complaintIssue(draft.copy(reason = null), listOf(order), emptyList()))
        assertEquals(ComplaintIssue.DESCRIPTION_TOO_SHORT, complaintIssue(draft.copy(description = "  ngắn  "), listOf(order), emptyList()))
        assertNull(complaintIssue(draft, listOf(order), emptyList()))
    }

    @Test fun foreignOrdersAndTooMuchContentCannotBeSubmitted() {
        assertEquals(ComplaintIssue.ORDER_UNAVAILABLE, complaintIssue(draft, emptyList(), emptyList()))
        assertEquals(ComplaintIssue.DESCRIPTION_TOO_LONG, complaintIssue(draft.copy(description = "a".repeat(2001)), listOf(order), emptyList()))
    }

    @Test fun onlyOneOpenCasePerOrderButResolvedCasesAllowAnotherRequest() {
        val pending = CustomerComplaint("existing", order, ComplaintReason.FOOD_QUALITY, draft.description,
            emptyList(), ComplaintStatus.PENDING, 2_000, 2_000)
        assertEquals(ComplaintIssue.OPEN_CASE_EXISTS, complaintIssue(draft, listOf(order), listOf(pending)))
        assertNull(complaintIssue(draft, listOf(order), listOf(pending.copy(status = ComplaintStatus.RESOLVED, response = "Đã xử lý yêu cầu."))))
    }

    @Test fun attachmentLimitAndMissingEvidenceAreRejected() {
        val image = ComplaintEvidence("image", "proof.png", "image/png", 20, "file:///proof.jpg")
        assertEquals(ComplaintIssue.TOO_MANY_ATTACHMENTS,
            complaintIssue(draft.copy(evidence = List(4) { image.copy(id = "image$it") }), listOf(order), emptyList()))
        assertNull(complaintIssue(draft.copy(evidence = listOf(image)), listOf(order), emptyList()))
    }

    @Test fun terminalResultsRequireAnActualResponse() {
        assertThrows(IllegalArgumentException::class.java) {
            CustomerComplaint("case", order, ComplaintReason.OTHER, draft.description, emptyList(), ComplaintStatus.RESOLVED, 2_000, 2_000)
        }
    }
}
