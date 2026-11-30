package com.foodrescue.app.feature.complaint.presentation

import com.foodrescue.app.feature.complaint.domain.*
import org.junit.Assert.*
import org.junit.Test

class ComplaintViewModelTest {
    private class MemoryRepository : ComplaintRepository {
        var cases = emptyList<CustomerComplaint>()
        var draft: ComplaintDraft? = null
        var online = true
        override fun load() = cases
        override fun loadDraft() = draft
        override fun saveDraft(draft: ComplaintDraft?) { this.draft = draft }
        override fun submit(complaint: CustomerComplaint): Boolean {
            if (!online) return false
            cases = listOf(complaint) + cases.filterNot { it.id == complaint.id }
            return true
        }
    }
    private val evidence = object : ComplaintEvidenceStore {
        override suspend fun import(sourceUri: String) = EvidenceImportResult.Failed(EvidenceIssue.UNREADABLE)
        override suspend fun remove(evidence: ComplaintEvidence) = Unit
        override fun isAvailable(evidence: ComplaintEvidence) = true
    }
    private val order = ComplaintOrder("order", "FR123456789ABC", "Tiệm bánh Ban Mai", "Hộp bánh", 2, 78_000, 1_000)
    private val repo = MemoryRepository()
    private fun model() = ComplaintViewModel(repo, evidence) { 5_000L }
    private fun fill(vm: ComplaintViewModel) {
        vm.prepare(order.id); vm.chooseReason(ComplaintReason.FOOD_QUALITY)
        vm.changeDescription("Thực phẩm trong hộp có dấu hiệu hư hỏng.")
    }

    @Test fun submissionStaysPendingAndPersistsTheOrderSnapshot() {
        val vm = model(); fill(vm)
        val id = vm.submit(listOf(order))!!
        assertEquals(ComplaintStatus.PENDING, vm.state.cases.single().status)
        assertNull(vm.state.cases.single().response)
        vm.restore()
        assertEquals(id, vm.state.cases.single().id)
        assertEquals(order, model().state.cases.single().order)
        assertEquals(ComplaintStatus.PENDING, model().state.cases.single().status)
    }

    @Test fun duplicateSubmissionDoesNotCreateAnotherCase() {
        val vm = model(); fill(vm); vm.submit(listOf(order))
        fill(vm)
        assertNull(vm.submit(listOf(order)))
        assertEquals(ComplaintIssue.OPEN_CASE_EXISTS, vm.state.issue)
        assertEquals(1, repo.cases.size)
    }

    @Test fun draftSurvivesRecreationAndLogoutWithoutLeakingVisibleState() {
        val vm = model(); fill(vm)
        val saved = vm.state.draft
        vm.clear()
        assertFalse(vm.state.draft.hasContent)
        assertEquals(saved, model().state.draft)
        assertTrue(ComplaintViewModel(MemoryRepository(), evidence).state.cases.isEmpty())
    }

    @Test fun failedSendKeepsDraftAndRetryDoesNotChangeRequestIdentity() {
        val vm = model(); fill(vm); val id = vm.state.draft.id
        repo.online = false
        assertNull(vm.submit(listOf(order)))
        assertEquals(ComplaintIssue.NETWORK_UNAVAILABLE, vm.state.issue)
        assertEquals(id, vm.state.draft.id)
        repo.online = true
        assertEquals(id, vm.submit(listOf(order)))
        assertNull(repo.draft)
    }

    @Test fun changingOrderWithContentRequiresExplicitConfirmation() {
        val vm = model(); fill(vm); vm.requestOrderChange("other")
        assertEquals(order.id, vm.state.draft.orderId)
        assertEquals("other", vm.state.pendingOrderId)
        vm.confirmOrderChange()
        assertEquals("other", vm.state.draft.orderId)
        assertFalse(vm.state.draft.hasContent)
    }
}
