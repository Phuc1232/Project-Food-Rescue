package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.stableIntId
import com.foodrescue.app.feature.menu.domain.MenuUnit
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.staff.data.remote.*
import com.foodrescue.app.feature.staff.domain.EmployeePermission
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** Tầng 3 (JVM): staff packing → owner publishes → customer pays → staff hands over → no-show → box re-check. */
class RemoteStaffE2ETest {
    @Test fun `staff packs, hands over with the customer's code and confirms a no-show`() = runBlocking {
        assumeTrue("set FOODRESCUE_E2E_BASE_URL and FOODRESCUE_E2E_SETUP", E2e.baseUrl != null && E2e.setup != null)
        val staff = E2e.login(E2e.s("staff")); val owner = E2e.login(E2e.s("owner")); val customer = E2e.login(E2e.s("customer"))
        val store = E2e.s("store"); val batchId = E2e.s("batch")
        assertEquals(store, staff.session.staffStores.single().storeId)
        val api = staff.http.create<StoreOpsApi>()
        val context = RemoteStoreContext(api) { staff.session }
        val packing = RemoteStaffPackingRepository(api, context)

        val workspace = packing.load()
        assertTrue(workspace.access!!.allowed)
        assertTrue(workspace.access!!.permissions.containsAll(setOf(EmployeePermission.PREPARE_BOXES, EmployeePermission.HAND_OVER)))
        assertEquals(stableIntId(store), workspace.access!!.employee.storeId)
        val item = workspace.menu.single()
        val batch = workspace.batches.single { it.id == batchId }
        assertTrue("draft batch is packable", batch.canPackAt(System.currentTimeMillis()))
        repeat(2) {
            val draft = PackingDraft(UUID.randomUUID().toString(), batchId, listOf(PackingSelection(item.id, "3", item.price, MenuUnit.PORTION, item.updatedAtMillis)),
                batch.pickupEnd + 86_400_000, BoxStorage.CHILLED, true, true, true)
            assertTrue(draft.packingIssues(workspace.access, batch, workspace.menu, System.currentTimeMillis()).isEmpty())
            val box = packing.complete(draft)
            assertEquals(90_000L, box.value); assertEquals(BoxStorage.CHILLED, box.storage)
            assertEquals("replaying the same request key returns the same box", box.id, packing.complete(draft).id)
        }
        assertEquals(2, packing.load().boxes.count { it.batchId == batchId })

        val (published, body) = E2e.raw("POST", "api/v1/stores/$store/sale-batches/$batchId/status", owner.token, buildJsonObject { put("action", "PUBLISH") })
        assertEquals("$body", 200, published)
        val policy = E2e.raw("GET", "api/v1/financial-policies/current", customer.token).second!!.jsonObject["version"]!!.jsonPrimitive.long
        val first = E2e.placeAndPay(customer, batchId, policy)
        val second = E2e.placeAndPay(customer, batchId, policy)
        val code = E2e.raw("GET", "api/v1/orders/$first/pickup-code", customer.token).second!!.jsonObject["code"]!!.jsonPrimitive.content
        E2e.shiftPickup(first, -5, 60)

        val handover = RemoteStaffHandoverRepository(api, context)
        val desk = handover.load()
        val order = desk.orders.single { it.id == first }
        val now = System.currentTimeMillis()
        assertTrue(order.handoverAvailability(desk.access, now).isEmpty())
        val boxes = desk.boxes.filter { it.canHandOverFor(order, now) }.map { it.id }
        assertEquals(1, boxes.size)
        val wrong = runCatching { handover.complete(HandoverDraft(UUID.randomUUID().toString(), first, "000000", boxes)) }.exceptionOrNull()
        assertTrue("$wrong", wrong is HandoverException && HandoverIssue.CODE in wrong.issues || code == "000000")
        val draft = HandoverDraft(UUID.randomUUID().toString(), first, code, boxes)
        assertTrue(draft.handoverIssues(desk.access, order, desk.boxes, now).isEmpty())
        val done = handover.complete(draft)
        assertEquals("COMPLETED", done.serverStatus); assertEquals(OrderStatus.COLLECTED, done.statusAt(now))
        assertEquals("COMPLETED", E2e.raw("GET", "api/v1/orders/$first", customer.token).second!!.jsonObject["status"]!!.jsonPrimitive.content)

        E2e.shiftPickup(second, -120, -60)
        val noShows = RemoteStaffNoShowRepository(api, context)
        var overdue = noShows.load()
        repeat(40) { if (overdue.orders.none { it.id == second }) { Thread.sleep(1_000); overdue = noShows.load() } }
        val late = overdue.orders.single { it.id == second }
        val noShowDraft = NoShowDraft(UUID.randomUUID().toString(), second, overdue.boxes.filter { it.canLinkNoShow(late) }.map { it.id },
            "Khách không đến", customerAbsent = true, storeReady = true)
        assertEquals(emptySet<NoShowIssue>(), noShowDraft.noShowIssues(overdue.access, late, overdue.boxes, System.currentTimeMillis()))
        assertEquals(OrderStatus.NO_SHOW, noShows.confirm(noShowDraft).statusAt(System.currentTimeMillis()))

        val condition = RemoteStaffBoxConditionRepository(api, context)
        val held = condition.load().boxes.firstOrNull { it.needsNoShowInspection() }
        if (held != null) {
            val checked = condition.inspect(BoxInspectionDraft(UUID.randomUUID().toString(), held.id, held.inspections.size, InspectionResult.PASSED,
                foodChecked = true, packagingChecked = true, storageChecked = true, allergensChecked = true))
            assertFalse(checked.needsNoShowInspection())
            assertTrue(condition.load().boxes.none { it.id == held.id && it.needsNoShowInspection() })
        }
    }
}
