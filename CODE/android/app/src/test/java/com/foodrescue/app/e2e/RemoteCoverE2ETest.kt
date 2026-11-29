package com.foodrescue.app.e2e

import com.foodrescue.app.core.network.ApiImage
import com.foodrescue.app.feature.discovery.data.remote.RemoteCatalogRepository
import com.foodrescue.app.feature.staff.data.remote.StoreOpsApi
import com.foodrescue.app.feature.store.data.remote.*
import com.foodrescue.app.feature.surprisebox.domain.toDraft
import com.foodrescue.app.feature.surprisebox.domain.BatchAction
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in: upload, keep a template cover while editing, then fetch it with the app's authenticated HTTP client. */
class RemoteCoverE2ETest {
    @Test fun `owner uploads a cover and customer downloads the protected offer image`() = runBlocking {
        assumeTrue("requires setup_staff.py", E2e.baseUrl != null && E2e.setup?.containsKey("staff") == true)
        val owner = E2e.login(E2e.s("owner")); val customer = E2e.login(E2e.s("customer"))
        val files = E2e.ImageUploader(owner.http.create())
        val boxes = RemoteOwnerBoxRepository(owner.http.create(), owner.http.create(), OwnerContext(owner.http.create()) { owner.session }, files)
        val template = boxes.load().templates.single()
        val uploaded = boxes.saveTemplate(template.toDraft().copy(coverUri = "content://cover/1")).templates.single()
        assertNotNull(uploaded.coverFileId); assertEquals(1, files.count)
        val edited = boxes.saveTemplate(uploaded.toDraft().copy(name = "Hộp có ảnh bìa")).templates.single()
        assertEquals(uploaded.coverFileId, edited.coverFileId); assertEquals(1, files.count)

        // Publish a genuine packed batch so the protected cover is visible to a customer.
        val staff = E2e.login(E2e.s("staff"))
        val ops = staff.http.create<StoreOpsApi>()
        val packing = com.foodrescue.app.feature.staff.data.remote.RemoteStaffPackingRepository(ops,
            com.foodrescue.app.feature.staff.data.remote.RemoteStoreContext(ops) { staff.session })
        val workspace = packing.load(); val batch = workspace.batches.single { it.id == E2e.s("batch") }; val item = workspace.menu.first()
        packing.complete(com.foodrescue.app.feature.surprisebox.domain.PackingDraft(java.util.UUID.randomUUID().toString(), batch.id,
            listOf(com.foodrescue.app.feature.surprisebox.domain.PackingSelection(item.id, "3", item.price,
                com.foodrescue.app.feature.menu.domain.MenuUnit.PORTION, item.updatedAtMillis)), batch.pickupEnd + 86400000,
            com.foodrescue.app.feature.surprisebox.domain.BoxStorage.CHILLED, true, true, true))
        boxes.operate(batch.id, BatchAction.PUBLISH)
        val catalog = RemoteCatalogRepository(customer.http.create()); catalog.refresh(true)
        val image = ApiImage(catalog.getBoxes().single { it.batchId == batch.id }.coverPath!!)
        val url = customer.http.retrofit.baseUrl().resolve(image.path)!!
        customer.http.client.newCall(Request.Builder().url(url).build()).execute().use {
            assertEquals(200, it.code); assertTrue(it.header("Content-Type")!!.startsWith("image/png"))
            assertArrayEquals(files.bytes, it.body.bytes())
        }
        assertEquals(401, E2e.raw("GET", image.path, null).first)
    }
}
