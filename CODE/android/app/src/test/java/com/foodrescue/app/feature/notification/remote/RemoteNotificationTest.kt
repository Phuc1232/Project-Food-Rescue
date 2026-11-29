package com.foodrescue.app.feature.notification.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.notification.data.remote.*
import com.foodrescue.app.feature.notification.domain.*
import com.foodrescue.app.feature.notification.presentation.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import mockwebserver3.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Inbox wire contract, paging, read mutations and recovery of optimistic UI. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteNotificationTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val read = mutableSetOf<String>()
    private var failReads = false
    private fun note(id: String) = """{"id":"$id","type":"COMPLAINT","eventCode":"COMPLAINT_DECIDED",
        "payload":{"orderId":"order-1","complaintId":"complaint-1","amount":12000.00},"status":"DELIVERED",
        "createdAt":"2026-11-29T10:00:00Z","readAt":${if (id in read) "\"2026-11-29T11:00:00Z\"" else "null"}}"""
    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()
    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/unread-count") -> json("""{"unreadCount":${3 - read.size}}""")
                    failReads && request.method == "POST" -> json("""{"code":"SERVICE_UNAVAILABLE","message":"retry"}""", 503)
                    path.endsWith("/read-all") -> { read += listOf("n1", "n2", "n3"); json("""{"updatedCount":3}""") }
                    path.endsWith("/read") -> { val id = path.split('/').dropLast(1).last(); read += id; json(note(id)) }
                    else -> {
                        val page = request.url.queryParameter("page")!!.toInt()
                        val ids = if (page == 0) listOf("n1", "n2") else listOf("n2", "n3")
                        json("""{"content":[${ids.joinToString(",") { note(it) }}],"page":$page,"size":2,"totalElements":3,"totalPages":2}""")
                    }
                }
            }
        }
        server.start()
    }
    @After fun stop() { server.close(); Dispatchers.resetMain() }
    private fun repository() = RemoteNotificationRepository(HttpClientFactory(ApiConfig(server.url("/").toString()),
        InMemoryTokenStore(TokenPair("access", 0, "refresh", 0)), SessionEvents()).create())
    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5000
        while (!condition()) { check(System.currentTimeMillis() < deadline) { "timeout" }; Thread.sleep(10) }
    }

    @Test fun `maps payload and read timestamp and clamps page sizes`() = runBlocking {
        val repo = repository()
        val item = repo.page(0, 0).items.first()
        assertEquals("1", requests.last().url.queryParameter("size"))
        assertEquals("Bearer access", requests.last().headers["Authorization"])
        assertEquals(NotificationKind.COMPLAINT, item.kind)
        assertEquals(NotificationTarget.Complaint("complaint-1", "order-1"), item.target)
        assertEquals(12000L, item.amount); assertTrue(item.unread); assertEquals("Đã có kết quả khiếu nại", item.headline)
        repo.page(0, 1000); assertEquals("50", requests.last().url.queryParameter("size"))
        val marked = repo.markRead(item.id)
        assertFalse(marked.unread); assertNotNull(marked.readAtMillis)
        assertEquals(2L, repo.unreadCount()); assertEquals(3, repo.markAllRead()); assertEquals(0L, repo.unreadCount())
    }

    @Test fun `view model paginates without duplicates and reads selected and all`() {
        val vm = NotificationsViewModel(repository())
        vm.reload(); waitFor { !vm.state.loading && vm.state.unread == 3L }
        assertEquals("3", vm.state.badge); assertTrue(vm.state.hasMore)
        vm.loadMore(); waitFor { !vm.state.loading && !vm.state.hasMore }
        assertEquals(listOf("n1", "n2", "n3"), vm.state.items.map { it.id })
        val first = vm.state.items.first()
        assertEquals(first.target, vm.select(first))
        waitFor { vm.state.items.first().readAtMillis != null && read.contains("n1") }
        vm.select(first) // an old callback must not decrement twice
        waitFor { requests.any { it.url.encodedPath.endsWith("/n1/read") } }
        assertEquals(2L, vm.state.unread)
        vm.markAllRead(); waitFor { vm.state.unread == 0L && read.size == 3 }
        assertTrue(vm.state.items.none { it.unread }); assertNull(vm.state.badge)
        vm.clear(); assertTrue(vm.state.items.isEmpty())
    }

    @Test fun `failed reads restore unread entries and report retryable error`() {
        val vm = NotificationsViewModel(repository())
        vm.reload(); waitFor { !vm.state.loading && vm.state.unread == 3L }
        failReads = true
        vm.select(vm.state.items.first()); waitFor { vm.state.error != null }
        assertTrue(vm.state.items.first().unread); assertEquals(3L, vm.state.unread)
        vm.markAllRead(); waitFor { vm.state.error != null }
        assertTrue(vm.state.items.all { it.unread }); assertEquals(3L, vm.state.unread)
        vm.clear()
    }

    @Test fun `foreground polling stops on cancellation and demo hides inbox`() = runTest {
        var calls = 0
        val repo = object : NotificationRepository {
            override suspend fun unreadCount() = (++calls).toLong()
            override suspend fun page(page: Int, size: Int) = NotificationPage(emptyList(), page, false)
            override suspend fun markRead(id: String): AppNotification = error("unused")
            override suspend fun markAllRead() = 0
        }
        val vm = NotificationsViewModel(repo)
        val job = launch { vm.pollUnread(1000) }
        runCurrent(); assertEquals(1L, vm.state.unread)
        advanceTimeBy(1000); runCurrent(); assertEquals(2L, vm.state.unread)
        job.cancel(); advanceTimeBy(5000); assertEquals(2, calls)
        assertFalse(NotificationsViewModel(null).state.available)
        assertEquals("99+", NotificationsState(unread = 100).badge)
    }
}
