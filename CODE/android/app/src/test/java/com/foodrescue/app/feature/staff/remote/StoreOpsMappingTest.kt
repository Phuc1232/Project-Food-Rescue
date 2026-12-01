package com.foodrescue.app.feature.staff.remote

import com.foodrescue.app.core.network.parseInstantMillis
import com.foodrescue.app.core.network.ApiConfig
import com.foodrescue.app.core.network.HttpClientFactory
import com.foodrescue.app.core.network.InMemoryTokenStore
import com.foodrescue.app.core.network.SessionEvents
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.menu.domain.MenuCategory
import com.foodrescue.app.feature.menu.domain.MenuStatus
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.staff.data.remote.*
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toMenuItem
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toPackedBox
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toSaleBatch
import com.foodrescue.app.feature.staff.domain.EmployeePermission.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class StoreOpsMappingTest {
    private val batch = SaleBatchDto("b1", "t1", "Hộp bánh", sellingPrice = 30000, minimumValue = 60000, orderDeadline = "2026-11-30T02:00:00Z",
        pickupStartsAt = "2026-11-30T03:00:00Z", pickupEndsAt = "2026-11-30T05:00:00Z", safetyWarnings = "Gluten", status = "DRAFT")

    @Test fun `server permission codes map to staff permissions`() {
        assertEquals(setOf(PREPARE_BOXES, HAND_OVER, VIEW_ORDERS, OPERATE_SALES),
            RemoteStoreContext.permissionsOf(listOf("BOX_PACK", "PICKUP_HANDLE", "NO_SHOW_CONFIRM")))
        assertEquals(setOf(VIEW_ORDERS), RemoteStoreContext.permissionsOf(listOf("ORDER_VIEW", "MENU_VIEW")))
    }

    @Test fun `a valid code for a different order cannot unlock handover`() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val api = HttpClientFactory(ApiConfig(server.url("/").toString()), InMemoryTokenStore(), SessionEvents()).create<StoreOpsApi>()
            val session = AccountSession("staff", CustomerProfile("An", "an@example.test"), 1, false, emptyList())
            val repo = RemoteStaffHandoverRepository(api, RemoteStoreContext(api) { session })
            val order = StoreOpsMapping.storeOrder("selected", "FR-1", "CONFIRMED", 2, batch.pickupStartsAt,
                batch.pickupEndsAt, MoneyDto(60000, 60000), 7, batch.toSaleBatch(BoxCountsDto()))
            server.enqueue(MockResponse.Builder().body("""[{"assignmentId":"a","store":{"id":"s","name":"Bakery"},"status":"ACTIVE","permissions":["PICKUP_HANDLE"]}]""").build())
            server.enqueue(MockResponse.Builder().body("""{"orderId":"other","orderCode":"FR-2","orderStatus":"CONFIRMED","quantity":2}""").build())
            assertFalse(repo.verifyCode(order, "other-code"))
        } finally {
            server.close()
        }
    }

    @Test fun `draft batches are packable and counts come from the server`() {
        val mapped = batch.toSaleBatch(BoxCountsDto(packed = 3, eligible = 2, held = 1, allocated = 1, delivered = 0, blocked = 1))
        assertEquals(BatchControl.PAUSED, mapped.control)
        assertTrue(mapped.canPackAt(parseInstantMillis("2026-11-30T01:00:00Z")))
        assertEquals(1, mapped.held); assertEquals(1, mapped.sold); assertEquals(2, mapped.prepared)
        assertEquals(BatchControl.ENDED, batch.copy(status = "BLOCKED").toSaleBatch(BoxCountsDto()).control)
    }

    @Test fun `box detail maps items, storage, delivery and blocking`() {
        val detail = BoxDetailDto(BoxDto("x", "BX-1", "b1", "AVAILABLE", 90000, "2026-12-01T00:00:00Z", "2026-11-29T00:00:00Z", "u1"),
            "CHILLED", "Gluten", listOf(BoxItemDto("m1", "Bánh", 3, 30000)))
        val box = detail.toPackedBox(7, batch.toSaleBatch(BoxCountsDto()))
        assertEquals(90_000L, box.value); assertEquals(BoxStorage.CHILLED, box.storage); assertEquals(60_000L, box.minimumValue)
        assertEquals(BoxCondition.READY, box.conditionAt(parseInstantMillis("2026-11-30T00:00:00Z")))
        assertEquals(BoxCondition.DELIVERED, detail.copy(box = detail.box.copy(status = "DELIVERED")).toPackedBox(7, null).conditionAt(0))
        assertEquals(BoxCondition.REJECTED, detail.copy(box = detail.box.copy(status = "BLOCKED")).toPackedBox(7, null).conditionAt(0))
        assertEquals(BoxStorage.CHILLED, StoreOpsMapping.storageOf("Ngăn mát"))
    }

    @Test fun `menu items and store orders`() {
        val item = MenuItemDto("m1", "Phở", "NOODLE_SOUP", listedPrice = 40000, status = "DISCONTINUED", version = 4).toMenuItem()
        assertEquals(MenuCategory.MEAL, item.category); assertEquals(MenuStatus.INACTIVE, item.status); assertEquals(4L, item.updatedAtMillis)
        val order = StoreOpsMapping.storeOrder("o1", "FR-1", "CONFIRMED", 2, "2026-11-30T03:00:00Z", "2026-11-30T05:00:00Z",
            MoneyDto(60000, 60000), 7, batch.toSaleBatch(BoxCountsDto()))
        assertTrue(order.isPaid); assertTrue(order.isRemote); assertEquals(60_000L, order.total); assertEquals("b1", order.boxSnapshot!!.batchId)
        assertEquals("remote orders accept any non-blank code locally; the server verifies it",
            false, HandoverIssue.CODE in HandoverDraft("r", "o1", "123456").handoverIssues(null, order, emptyList(), 0))
        assertTrue(HandoverIssue.CODE in HandoverDraft("r", "o1", " ").handoverIssues(null, order, emptyList(), 0))
    }
}
