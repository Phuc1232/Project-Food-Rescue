package com.foodrescue.app.e2e

import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.menu.domain.*
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.staff.domain.*
import com.foodrescue.app.feature.store.data.remote.*
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Tầng 3 (JVM): owner journey with the real owner repositories against a running backend. */
class RemoteOwnerE2ETest {
    /** Uploads a tiny PDF through the real /files endpoint (the app reads the bytes from a content URI instead). */
    private class PdfUploader(private val api: FileApi) : FileUploading {
        override suspend fun upload(uri: String, fallbackName: String): StoredFileDto {
            val bytes = ("%PDF-1.4\n" + "0".repeat(200) + "\n%%EOF\n").toByteArray()
            return apiCall { api.upload(MultipartBody.Part.createFormData("file", "$fallbackName.pdf", bytes.toRequestBody("application/pdf".toMediaType()))) }
        }
    }
    private class MemoryDrafts : OwnerStoreRepository {
        var store = OwnerStore()
        override suspend fun load() = store
        override suspend fun saveDraft(profile: OwnerStoreProfile) = store.copy(profile = profile).also { store = it }
        override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>) = saveDraft(profile)
        override suspend fun updateProfile(profile: OwnerStoreProfile) = saveDraft(profile)
        override suspend fun updatePayout(payout: StorePayoutAccount) = store.copy(payout = payout).also { store = it }
    }

    @Test fun `owner applies with documents, runs menu, boxes, staff, payout and handles an order`() = runBlocking {
        assumeTrue("set FOODRESCUE_E2E_BASE_URL and FOODRESCUE_E2E_SETUP", E2e.baseUrl != null && E2e.setup?.containsKey("helper") == true)
        var owner = E2e.login(E2e.s("owner")); val admin = E2e.login(E2e.s("admin")); val customer = E2e.login(E2e.s("customer"))
        var session = owner.session
        fun api() = owner.http.create<OwnerApi>()
        val context = OwnerContext(api()) { session }
        val uploader = PdfUploader(owner.http.create())
        val stores = RemoteOwnerStoreRepository(api(), context, uploader, MemoryDrafts())
        assertEquals(StoreReviewStatus.DRAFT, stores.load().status)

        val profile = OwnerStoreProfile("Tiệm E2E Owner", "Tiệm bánh", "Chủ E2E", "0901234567", "12 Lê Lợi", "Phường Sài Gòn",
            "Bánh trong ngày", "00:00", "23:59", GeoPoint(10.7769, 106.7009, 0f), district = "Quận 1")
        val pending = stores.submit(profile, mapOf("BUSINESS_REGISTRATION" to "content://dkkd", "FOOD_SAFETY" to "content://attp"))
        assertEquals(StoreReviewStatus.PENDING, pending.status); assertEquals("Tiệm E2E Owner", pending.profile.name)
        val application = E2e.raw("GET", "api/v1/admin/partner-applications?status=SUBMITTED", admin.token).second!!.jsonObject["content"]!!.jsonArray
            .map { it.jsonObject }.first { it["storeName"]?.jsonPrimitive?.content == "Tiệm E2E Owner" || it.toString().contains("Tiệm E2E Owner") }
        val needsInfo = E2e.raw("POST", "api/v1/admin/partner-applications/${application["id"]!!.jsonPrimitive.content}/decision", admin.token,
            buildJsonObject { put("decision", "REQUEST_INFO"); put("reason", "Vui lòng bổ sung giấy chứng nhận an toàn thực phẩm rõ nét.") })
        assertEquals(200, needsInfo.first)
        val amend = stores.load()
        assertEquals(StoreReviewStatus.CHANGES_REQUIRED, amend.status); assertEquals("NEEDS_INFO", amend.applicationStatus)
        assertTrue(amend.reviewNote.contains("rõ nét"))
        val resubmitted = stores.submit(profile, mapOf("BUSINESS_REGISTRATION" to "content://dkkd-new", "FOOD_SAFETY" to "content://attp-new"))
        assertEquals(StoreReviewStatus.PENDING, resubmitted.status); assertEquals(2L, resubmitted.revision)
        val (decided, body) = E2e.raw("POST", "api/v1/admin/partner-applications/${api().myApplication().current.id}/decision", admin.token,
            buildJsonObject { put("decision", "APPROVE") })
        assertEquals("$body", 200, decided)
        owner = E2e.login(E2e.s("owner")); session = owner.session
        val storeId = checkNotNull(session.ownedStore).storeId
        assertEquals(StoreReviewStatus.APPROVED, stores.load().status)

        val edited = stores.updateProfile(profile.copy(description = "Bánh mì, bánh ngọt mỗi ngày"))
        assertEquals("Bánh mì, bánh ngọt mỗi ngày", edited.profile.description)
        val requested = stores.updateProfile(edited.profile.copy(name = "Tiệm E2E đổi tên"))
        assertEquals("Tiệm E2E Owner", requested.profile.name)
        val change = requested.profileChanges.single { it.status == StoreChangeStatus.PENDING }
        assertEquals("Tiệm E2E đổi tên", change.proposed.name)
        assertTrue(runCatching { stores.updateProfile(edited.profile.copy(name = "Thay đổi mới khi đang chờ")) }.exceptionOrNull() is PendingStoreProfileChange)
        val cancelled = stores.cancelProfileChange(change.id)
        assertEquals(StoreChangeStatus.CANCELLED, cancelled.profileChanges.single { it.id == change.id }.status)
        assertEquals("Tiệm E2E Owner", cancelled.profile.name)
        val another = stores.updateProfile(cancelled.profile.copy(name = "Tên cần kiểm tra"))
        val pendingChange = another.profileChanges.single { it.status == StoreChangeStatus.PENDING }
        // Admin side goes through the same repository as the admin "Đổi thông tin" screen.
        val reviews = com.foodrescue.app.feature.account.data.remote.RemoteStoreChangeReviewRepository(admin.http.create())
        assertTrue(reviews.list().any { it.change.id == pendingChange.id && it.change.status == StoreChangeStatus.PENDING })
        assertEquals(StoreChangeStatus.REJECTED,
            reviews.decide(pendingChange.id, approve = false, reason = "Tên mới chưa khớp giấy đăng ký kinh doanh.").change.status)
        val refreshedReview = reviews.detail(pendingChange.id)
        assertEquals(StoreChangeStatus.REJECTED, refreshedReview.change.status)
        assertTrue(refreshedReview.change.reason!!.contains("chưa khớp"))
        val history = stores.load().profileChanges.single { it.id == pendingChange.id }
        assertEquals(StoreChangeStatus.REJECTED, history.status); assertTrue(history.reason!!.contains("chưa khớp"))
        val validChange = stores.updateProfile(stores.load().profile.copy(name = "Tiệm E2E được duyệt"))
            .profileChanges.single { it.status == StoreChangeStatus.PENDING }
        assertEquals(StoreChangeStatus.APPROVED, reviews.decide(validChange.id, approve = true, reason = "").change.status)
        val changed = stores.load()
        assertEquals("Tiệm E2E được duyệt", changed.profile.name)
        assertEquals(StoreChangeStatus.APPROVED, changed.profileChanges.single { it.id == validChange.id }.status)
        val withPayout = stores.updatePayout(StorePayoutAccount("VCB", "Chu E2E", "0123456789"))
        assertEquals("CHU E2E", withPayout.payout!!.holder); assertTrue(withPayout.payout!!.number.endsWith("6789"))

        val ops = owner.http.create<com.foodrescue.app.feature.staff.data.remote.StoreOpsApi>()
        val menu = RemoteMenuRepository(api(), ops, context, uploader)
        val item = menu.save(MenuDraft(name = "Bánh mì bơ tỏi", category = MenuCategory.BAKERY, price = "30000", description = "Bột mì, bơ, tỏi")).items.single()
        assertEquals(30_000L, item.price)
        val repriced = menu.save(item.toDraft().copy(price = "32000")).items.single()
        assertEquals(32_000L, repriced.price); assertTrue(repriced.updatedAtMillis > item.updatedAtMillis)
        assertEquals(MenuStatus.INACTIVE, menu.setStatus(item.id, MenuStatus.INACTIVE).items.single().status)
        menu.setStatus(item.id, MenuStatus.ACTIVE)
        assertEquals(1, menu.addDocument(MenuAsset("a", "bang-gia.pdf", "application/pdf", 1, "", "content://bang-gia")).documents.size)

        val boxes = RemoteOwnerBoxRepository(api(), ops, context)
        val template = boxes.saveTemplate(BoxTemplateDraft(name = "Hộp bánh chủ tiệm", category = BoxCategory.BAKERY, description = "Bánh trong ngày",
            allergens = "Có gluten", minimumValue = "60000", price = "30000")).templates.single()
        val zone = ZoneId.of("Asia/Ho_Chi_Minh"); val day = LocalDate.now(zone).plusDays(1)
        fun at(h: Int) = day.atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
        val batch = boxes.saveBatch(SaleBatchDraft(templateId = template.id, quantity = "3", salesEnd = at(9), pickupStart = at(10), pickupEnd = at(12))).batches.single()
        assertEquals(BatchControl.DRAFT, batch.control)
        val noBoxes = runCatching { boxes.operate(batch.id, BatchAction.PUBLISH) }.exceptionOrNull()?.apiErrorOrNull()
        assertTrue("publishing without packed boxes is refused: $noBoxes", noBoxes is ApiError.Conflict)
        E2e.sql("""insert into physical_box(id,created_at,version,updated_at,store_id,current_batch_id,box_code,packed_by_id,packed_at,total_listed_value,safe_until,storage_instructions,safety_warnings,status)
            select gen_random_uuid(),now(),0,now(),'$storeId','${batch.id}','BX-'||substr(md5(random()::text),1,8),id,now(),70000,now()+interval '3 days','Ngăn mát','Có gluten','AVAILABLE'
            from account where login_identifier='${E2e.s("owner")}'""")
        assertEquals(BatchControl.PUBLISHED, boxes.operate(batch.id, BatchAction.PUBLISH).batches.single().control)

        val staff = RemoteEmployeeRepository(api(), context)
        val invited = staff.save(EmployeeDraft(name = "Nhân viên E2E", email = E2e.s("helper"), permissions = setOf(EmployeePermission.PREPARE_BOXES)))
        assertEquals(setOf(EmployeePermission.PREPARE_BOXES), invited.permissions)
        val widened = staff.save(invited.toDraft().copy(permissions = setOf(EmployeePermission.PREPARE_BOXES, EmployeePermission.HAND_OVER)))
        assertTrue(EmployeePermission.HAND_OVER in widened.permissions)
        assertEquals(EmployeeStatus.REVOKED, staff.changeAccess(invited.id, 0, EmployeeStatus.REVOKED, "Hết hợp đồng thời vụ").status)

        val catalog = RemoteCatalogRepository(customer.http.create()); catalog.refresh(force = true)
        val orderId = E2e.placeAndPay(customer, batch.id, catalog.at(0).version)
        val orders = RemoteOwnerOrderRepository(api(), context, RemoteCustomerOrderGateway(owner.http.create(), catalog))
        val paid = orders.load().single { it.id == orderId }
        assertEquals(OrderStatus.WAITING_PICKUP, paid.statusAt(System.currentTimeMillis()))
        val after = orders.requestCancellation(OwnerCancellationDraft(orderId, OwnerCancellationReason.STORE_CLOSED, "Cửa hàng đóng cửa đột xuất")).single { it.id == orderId }
        assertEquals(OrderStatus.CANCELLED, after.statusAt(System.currentTimeMillis()))
        assertNull(after.ownerCancellation)

        val revenue = RemoteRevenueRepository(api(), context).load()
        assertEquals("CHU E2E", revenue.payout!!.holder)
    }
}
