package com.foodrescue.app.e2e

import com.foodrescue.app.feature.account.data.remote.RemoteAdminSettlementRepository
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.store.data.remote.*
import com.foodrescue.app.feature.store.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Tầng 3 (JVM): completed order → admin drafts the store's period → confirms → payout fails once → payout verified. Setup: setup_staff.py. */
class RemoteSettlementE2ETest {
    @Test fun `admin drafts, confirms and pays out a settlement for a completed order`() = runBlocking {
        assumeTrue("set FOODRESCUE_E2E_BASE_URL and FOODRESCUE_E2E_SETUP (setup_staff.py)", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val staff = E2e.login(E2e.s("staff")); val owner = E2e.login(E2e.s("owner"))
        val customer = E2e.login(E2e.s("customer")); val admin = E2e.login(E2e.s("admin"))
        val store = E2e.s("store")
        val orderId = E2e.completedOrder(staff, owner, customer, store, E2e.s("batch"))

        val ownerApi = owner.http.create<OwnerApi>()
        val ownerStores = RemoteOwnerStoreRepository(ownerApi, OwnerContext(ownerApi) { owner.session },
            E2e.PdfUploader(owner.http.create()), object : OwnerStoreDrafts {
                override suspend fun load() = OwnerStore()
                override suspend fun saveDraft(profile: OwnerStoreProfile) = OwnerStore(profile)
            })
        val entered = StorePayoutAccount("Vietcombank", "nguyen van an", "0123456789")
        val saved = ownerStores.updatePayout(entered).payout
        assertEquals("VCB", saved?.bank)
        assertEquals("6789", saved?.number?.takeLast(4))
        assertNotEquals(entered.number, saved?.number)
        assertEquals(saved, ownerStores.load().payout)

        val uploader = E2e.PdfUploader(admin.http.create())
        val repo = RemoteAdminSettlementRepository(admin.http.create(), uploader)
        assertTrue(repo.draftStores().any { it.storeId == store })
        val now = System.currentTimeMillis()
        val period = RevenueWindow(now - 86_400_000, now + 3_600_000)
        var draft = repo.createDraft(store, period)
        repeat(60) { if (draft.record.lines.none { it.orderId == orderId }) { Thread.sleep(1_000); draft = repo.createDraft(store, period) } }
        assertEquals(SettlementStatus.PENDING, draft.record.status)
        val line = draft.record.lines.single { it.orderId == orderId }
        assertTrue("store payable after commission", line.gross in 1 until 30_000)
        assertTrue(draft.blocking.isEmpty()); assertEquals(listOf(SettlementAction.CONFIRM), draft.actions)
        assertEquals("rebuilding keeps the same draft", draft.record.id, repo.createDraft(store, period).record.id)

        val ready = repo.decide(draft, SettlementDecision(SettlementAction.CONFIRM, "Đã kiểm tra số liệu kỳ"))
        assertEquals(SettlementStatus.READY, ready.record.status)
        assertEquals(listOf(SettlementAction.START), ready.actions)
        assertEquals("6789", ready.payout?.number?.takeLast(4))
        assertNotNull(ready.payout)
        val first = "E2E-PAY-$now"
        ownerStores.updatePayout(entered.copy(number = "00123456789"))
        assertTrue(runCatching {
            repo.decide(ready, SettlementDecision(SettlementAction.START, "Chuyển khoản kỳ đối soát", first))
        }.exceptionOrNull() is StaleFinanceData)
        val refreshed = repo.load().settlements.single { it.record.id == ready.record.id }
        val processing = repo.decide(refreshed, SettlementDecision(SettlementAction.START, "Chuyển khoản kỳ đối soát", first))
        assertEquals(SettlementStatus.PROCESSING, processing.record.status); assertEquals(first, processing.record.transferReference)
        val failed = repo.decide(processing, SettlementDecision(SettlementAction.FAIL, "Ngân hàng hoàn trả lệnh chi"))
        assertEquals(SettlementStatus.FAILED, failed.record.status); assertEquals("Ngân hàng hoàn trả lệnh chi", failed.record.failureReason)
        val retry = repo.decide(failed, SettlementDecision(SettlementAction.START, "Chuyển khoản lại sau khi sửa", "E2E-PAY2-$now"))
        assertEquals(SettlementStatus.PROCESSING, retry.record.status)
        val paid = repo.decide(retry, SettlementDecision(SettlementAction.COMPLETE, "Đã đối chiếu sao kê ngân hàng",
            transferredAtMillis = System.currentTimeMillis() - 60_000, evidenceUri = "content://e2e/statement.pdf"))
        assertEquals(1, uploader.count)
        assertEquals(SettlementStatus.PAID, paid.record.status); assertNotNull(paid.record.paidAt)
        assertEquals(listOf(SettlementStatus.READY, SettlementStatus.PROCESSING, SettlementStatus.FAILED, SettlementStatus.PROCESSING, SettlementStatus.PAID),
            paid.record.history.map { it.status })

        val ownerDetails = com.foodrescue.app.feature.store.data.remote.RemoteOwnerFinanceDetailsRepository(owner.http.create(),
            com.foodrescue.app.feature.store.data.remote.OwnerContext(owner.http.create()) { owner.session })
        val settlement = ownerDetails.settlement(paid.record.id)
        assertEquals(paid.record.id, settlement.id)
        assertTrue(settlement.orders.any { it.id == orderId })
        assertTrue(settlement.payouts.isNotEmpty())
        assertEquals(orderId, ownerDetails.ledger(orderId).orderId)

        assertTrue("a new period cannot overlap the confirmed one", runCatching { repo.createDraft(store, period) }.exceptionOrNull() is SettlementPeriodConflict)
        val ownerView = E2e.raw("GET", "api/v1/stores/$store/finance/settlements", owner.token).second!!.jsonObject["content"]!!.jsonArray
        assertEquals("PAID", ownerView.single { it.jsonObject["id"]!!.jsonPrimitive.content == paid.record.id }.jsonObject["status"]!!.jsonPrimitive.content)
    }
}
