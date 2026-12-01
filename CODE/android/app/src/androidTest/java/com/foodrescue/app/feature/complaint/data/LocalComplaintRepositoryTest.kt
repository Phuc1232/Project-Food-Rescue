package com.foodrescue.app.feature.complaint.data

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.foodrescue.app.feature.complaint.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class LocalComplaintRepositoryTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver get() = context.contentResolver
    private val order = ComplaintOrder("order", "FR123456789ABC", "Tiệm bánh Ban Mai", "Hộp bánh", 2, 78_000, 1_000)

    private fun imageUri(name: String): Uri {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        return requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FoodRescueChecks")
        }))
    }

    @Test fun selectedImageSurvivesSourceRemovalAndAccountScopedPendingHistoryRoundTrips() = runBlocking {
        val email = "evidence-${UUID.randomUUID()}@example.com"
        val store = LocalEvidenceStore(context, email)
        val uri = imageUri("foodrescue-evidence-check-${UUID.randomUUID()}.png")
        var item: ComplaintEvidence? = null
        var sourceRemoved = false
        try {
            val bitmap = Bitmap.createBitmap(1800, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(0, 102, 94)) }
            resolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            val imported = store.import(uri.toString())
            assertTrue(imported is EvidenceImportResult.Added)
            item = (imported as EvidenceImportResult.Added).evidence
            resolver.delete(uri, null, null)
            sourceRemoved = true
            assertTrue(store.isAvailable(item))
            val repo = LocalComplaintRepository(context, email, store) { true }
            val draft = ComplaintDraft("KNTEST", order.id, ComplaintReason.FOOD_QUALITY,
                "Thực phẩm trong hộp cần được kiểm tra lại.", listOf(item))
            repo.saveDraft(draft)
            assertEquals(draft, LocalComplaintRepository(context, " ${email.uppercase()} ", store).loadDraft())
            val complaint = CustomerComplaint(draft.id, order, draft.reason!!, draft.description, draft.evidence,
                ComplaintStatus.PENDING, 2_000, 2_000)
            assertTrue(repo.submit(complaint))
            assertTrue(repo.submit(complaint))
            assertEquals(listOf(complaint), repo.load())
            assertNull(repo.loadDraft())
            assertNull(repo.load().single().response)
            assertEquals(ComplaintStatus.PENDING, repo.load().single().status)
            val otherStore = LocalEvidenceStore(context, "other-$email")
            assertTrue(LocalComplaintRepository(context, "other-$email", otherStore).load().isEmpty())
            assertFalse(otherStore.isAvailable(item))
            assertEquals("", otherStore.restore(item.id, item.name, item.mimeType, item.sizeBytes).previewUri)
        } finally {
            if (!sourceRemoved) resolver.delete(uri, null, null)
            item?.let { store.remove(it) }
            context.getSharedPreferences("customer_complaints_" + complaintAccountKey(email), 0).edit().clear().commit()
        }
    }

    @Test fun oversizedAndInvalidImagesAreRejectedWithoutAnAttachment() = runBlocking {
        val store = LocalEvidenceStore(context, "reject-${UUID.randomUUID()}@example.com")
        val large = imageUri("oversized-${UUID.randomUUID()}.png")
        val invalid = imageUri("invalid-${UUID.randomUUID()}.png")
        try {
            resolver.openOutputStream(large)!!.use { it.write(ByteArray(MAX_EVIDENCE_BYTES.toInt() + 1)) }
            resolver.openOutputStream(invalid)!!.use { it.write("not an image".toByteArray()) }
            assertEquals(EvidenceImportResult.Failed(EvidenceIssue.TOO_LARGE), store.import(large.toString()))
            assertEquals(EvidenceImportResult.Failed(EvidenceIssue.UNSUPPORTED), store.import(invalid.toString()))
            assertEquals(EvidenceImportResult.Failed(EvidenceIssue.UNSUPPORTED), store.import("file:///sdcard/unknown.png"))
        } finally { resolver.delete(large, null, null); resolver.delete(invalid, null, null) }
    }

    @Test fun offlineFailureKeepsDraftAndRetryIsIdempotent() {
        val email = "offline-${UUID.randomUUID()}@example.com"
        val store = LocalEvidenceStore(context, email)
        var online = false
        val repo = LocalComplaintRepository(context, email, store) { online }
        try {
            val draft = ComplaintDraft("KNRETRY", order.id, ComplaintReason.PAYMENT_REFUND, "Khoản hoàn tiền cần được kiểm tra lại.")
            repo.saveDraft(draft)
            val complaint = CustomerComplaint(draft.id, order, draft.reason!!, draft.description, emptyList(), ComplaintStatus.PENDING, 2_000, 2_000)
            assertFalse(repo.submit(complaint))
            assertEquals(draft, repo.loadDraft())
            assertTrue(repo.load().isEmpty())
            online = true
            assertTrue(repo.submit(complaint))
            assertTrue(repo.submit(complaint))
            assertEquals(1, repo.load().size)
            assertFalse(repo.submit(complaint.copy(id = "KNDUPLICATE")))
        } finally { context.getSharedPreferences("customer_complaints_" + complaintAccountKey(email), 0).edit().clear().commit() }
    }
}
