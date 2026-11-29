package com.foodrescue.app.feature.complaint.remote

import com.foodrescue.app.feature.complaint.domain.*
import com.foodrescue.app.feature.complaint.presentation.ComplaintViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** A pending HTTP write must retain the draft and navigate only after the server returns its UUID. */
@OptIn(ExperimentalCoroutinesApi::class)
class ComplaintSubmissionStateTest {
    private var draft: ComplaintDraft? = null
    private var items = emptyList<CustomerComplaint>()
    private var result = CompletableDeferred<Unit>()
    private val repo = object : ComplaintRepository {
        override val requiresConfirmation = true
        override fun load() = items
        override fun loadDraft() = draft
        override fun saveDraft(value: ComplaintDraft?) { draft = value }
        override fun submit(complaint: CustomerComplaint): Boolean = error("must await receipt")
        override suspend fun submitConfirmed(complaint: CustomerComplaint): CustomerComplaint {
            result.await()
            return complaint.copy(id = "server-uuid").also { items = listOf(it) }
        }
    }
    private val evidence = object : ComplaintEvidenceStore {
        override suspend fun import(sourceUri: String): EvidenceImportResult = error("unused")
        override suspend fun remove(evidence: ComplaintEvidence) = Unit
        override fun isAvailable(evidence: ComplaintEvidence) = true
    }
    @Before fun start() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun stop() { Dispatchers.resetMain() }
    private fun model(): ComplaintViewModel = ComplaintViewModel(repo, evidence) { 1000 }.also {
        it.prepare("o1"); it.chooseReason(ComplaintReason.FOOD_QUALITY); it.changeDescription("Thực phẩm hư hỏng cần kiểm tra lại chất lượng.")
    }
    private val orders = listOf(ComplaintOrder("o1", "FR", "Tiệm", "Hộp", 1, 30000, 100))
    @Test fun `waits for receipt before clearing draft and using server id`() {
        val vm = model()
        assertNull(vm.submit(orders)); assertTrue(vm.state.sending); assertNotNull(draft); assertNull(vm.pendingOpen)
        result.complete(Unit)
        assertEquals("server-uuid", vm.pendingOpen); assertNull(draft); assertFalse(vm.state.sending)
        vm.clear()
    }
    @Test fun `a failed receipt preserves evidence and content for explicit retry`() {
        val vm = model(); val before = draft
        vm.submit(orders); result.completeExceptionally(java.io.IOException("offline"))
        assertEquals(before, draft); assertNull(vm.pendingOpen); assertNotNull(vm.state.error); assertFalse(vm.state.sending)
        result = CompletableDeferred()
        vm.submit(orders); result.complete(Unit)
        assertEquals("server-uuid", vm.pendingOpen)
        vm.clear()
    }
}
