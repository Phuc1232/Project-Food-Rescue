package com.foodrescue.app.feature.order.remote

import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.order.presentation.AdminCancellationsViewModel
import com.foodrescue.app.feature.staff.domain.StaffInvitation
import com.foodrescue.app.feature.staff.domain.StaffInvitationRepository
import com.foodrescue.app.feature.staff.presentation.StaffInvitationsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FollowUpViewModelTest {
    @Before fun main() { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    @After fun reset() { Dispatchers.resetMain() }

    private class Invitations : StaffInvitationRepository {
        var pending = listOf(StaffInvitation("as-1", "Tiệm A", true, emptySet(), 0), StaffInvitation("as-2", "Tiệm B", true, emptySet(), 0))
        val answers = mutableListOf<Pair<String, Boolean>>()
        override suspend fun pending() = pending
        override suspend fun respond(id: String, accept: Boolean) { answers += id to accept; pending = pending.filterNot { it.id == id } }
    }

    @Test fun `declining does not reload roles, accepting does once the server answered`() = runBlocking {
        val repo = Invitations()
        val vm = StaffInvitationsViewModel(repo)
        vm.refresh()
        var reloads = 0
        vm.respond("as-2", accept = false) { reloads++ }
        assertEquals(0, reloads); assertEquals(listOf("as-1"), vm.state.invitations.map { it.id })
        vm.respond("as-1", accept = true) { reloads++ }
        assertEquals(1, reloads); assertTrue(vm.state.invitations.isEmpty())
        assertEquals(listOf("as-2" to false, "as-1" to true), repo.answers)
        vm.respond("missing", accept = true) { reloads++ }
        assertEquals("unknown invitations are not sent", 2, repo.answers.size)
    }

    private class Cancellations : AdminCancellationRepository {
        val decisions = mutableListOf<Triple<CancellationDecision, Long?, String>>()
        val case = AdminCancellationCase(CancellationRequest("c-1", "o-1", CancellationRequestStatus.SUBMITTED, "Không đến được", 0),
            "FR-1", "CONFIRMED", "", "Tiệm A", 1, 30_000, 30_000, 0, 0, 1, emptyList())
        override suspend fun list() = listOf(AdminCancellationItem("c-1", "FR-1", "Khách", CancellationRequestStatus.SUBMITTED, "x", 0))
        override suspend fun detail(id: String) = case
        override suspend fun decide(id: String, decision: CancellationDecision, reason: String, refundAmount: Long?, storeFault: Boolean,
                                    key: String): AdminCancellationCase {
            decisions += Triple(decision, refundAmount, key)
            return case.copy(request = case.request.copy(status = CancellationRequestStatus.APPROVED, approvedRefundAmount = refundAmount))
        }
    }

    @Test fun `admin approval needs a reason and a refund within the verified payment`() = runBlocking {
        val repo = Cancellations()
        val vm = AdminCancellationsViewModel(repo)
        vm.refresh(); vm.open("c-1")
        vm.prepare(CancellationDecision.APPROVE)
        assertEquals("approval starts from the full verified amount", "30000", vm.state.refund)
        assertFalse("reason required", vm.state.canSubmit)
        vm.reason("Khách gặp sự cố giao thông")
        vm.refund("45000"); assertFalse("above verified paid", vm.state.canSubmit)
        vm.refund("20000"); assertTrue(vm.state.canSubmit)
        vm.storeFault(true); assertEquals("store fault refunds everything", "30000", vm.state.refund)
        vm.submit(); vm.submit()
        assertEquals(1, repo.decisions.size)
        assertEquals(CancellationDecision.APPROVE to 30_000L, repo.decisions.single().let { it.first to it.second })
        assertEquals(CancellationRequestStatus.APPROVED, vm.state.selected?.request?.status)
        assertFalse("a decided request cannot be decided again", vm.state.canSubmit)
    }
}
