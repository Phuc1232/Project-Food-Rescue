package com.foodrescue.app.e2e

import com.foodrescue.app.feature.notification.data.remote.RemoteNotificationRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in: a real completed order generates inbox entries via the asynchronous outbox job. */
class RemoteNotificationE2ETest {
    @Test fun `customer receives order notifications and marks them read`() = runBlocking {
        assumeTrue("requires setup_staff.py", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val customer = E2e.login(E2e.s("customer"))
        val inbox = RemoteNotificationRepository(customer.http.create())
        inbox.markAllRead()
        val order = E2e.completedOrder(E2e.login(E2e.s("staff")), E2e.login(E2e.s("owner")), customer, E2e.s("store"), E2e.s("batch"))
        val deadline = System.currentTimeMillis() + 60000
        var items = inbox.page(0).items
        while (items.none { it.orderId == order && it.code == "ORDER_COMPLETED" }) {
            check(System.currentTimeMillis() < deadline) { "outbox did not deliver ORDER_COMPLETED: $items" }
            delay(1000); items = inbox.page(0).items
        }
        assertTrue(inbox.unreadCount() > 0)
        val item = items.first { it.orderId == order && it.code == "ORDER_COMPLETED" }
        assertTrue(item.unread); assertFalse(inbox.markRead(item.id).unread)
        assertFalse(inbox.page(0).items.first { it.id == item.id }.unread)
        inbox.markAllRead(); assertEquals(0L, inbox.unreadCount())
        assertTrue(inbox.page(0).items.none { it.unread })
    }
}
