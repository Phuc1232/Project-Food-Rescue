package com.foodrescue.app.feature.account.remote

import com.foodrescue.app.feature.account.data.remote.*
import com.foodrescue.app.feature.finance.presentation.PolicyDraft
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class AdminIntegrationContractTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val policy = PolicyDto("policy", 1, "ACTIVE", "2026-01-01T00:00:00Z", .2, .8,
        cancellationTerms = "Điều khoản hủy hiện hành", refundTerms = "Hoàn bằng chuyển khoản")

    @Test fun policyPublishesEditedTermsInsteadOfReusingPreviousText() = runBlocking {
        var written: PolicyWriteDto? = null
        val api = Proxy.newProxyInstance(AdminApi::class.java.classLoader, arrayOf(AdminApi::class.java)) { _, method, args ->
            when (method.name) {
                "policies" -> listOf(policy)
                "publishPolicy" -> { written = args[0] as PolicyWriteDto; policy }
                else -> error(method.name)
            }
        } as AdminApi
        val repository = RemoteFinancialPolicyRepository(api) { 1_800_000_000_000 }
        val terms = repository.load().versions.single().terms
        assertTrue(terms.serverManaged)
        assertEquals(policy.cancellationTerms, terms.cancellationTerms)
        val draft = PolicyDraft.from(terms).copy(cancellationTerms = "Điều khoản hủy mới", refundTerms = "Điều khoản hoàn mới")
        repository.publish(1, requireNotNull(draft.terms()), 1_800_000_000_000, "Điều chỉnh điều khoản")
        assertEquals("Điều khoản hủy mới", written?.cancellationTerms)
        assertEquals("Điều khoản hoàn mới", written?.refundTerms)
        assertEquals(48, written?.disputeWindowHours)
    }

    @Test fun applicationRetainsDocumentsAndRevisionHistory() {
        val dto = json.decodeFromString<AdminApplicationDetailDto>("""{
          "id":"a","status":"SUBMITTED","submittedAt":"2026-11-01T00:00:00Z",
          "applicant":{"id":"u","displayName":"Chủ cửa hàng"},
          "submission":{"storeName":"Store","address":"Address","latitude":10.0,"longitude":106.0,"contactPhone":"0901234567"},
          "documents":[{"fileId":"f","type":"BUSINESS_LICENSE","originalName":"license.pdf","mimeType":"application/pdf","sizeBytes":1024}],
          "history":[{"id":"h","revision":1,"status":"SUBMITTED","submittedAt":"2026-11-01T00:00:00Z"}]
        }""")
        assertEquals("f", dto.documents.single().fileId)
        assertEquals(1, dto.history.single().revision)
    }

    @Test fun complaintRetainsEvidenceAndRefundObligations() {
        val dto = json.decodeFromString<AdminComplaintDetailDto>("""{
          "complaint":{"id":"c","orderId":"o","type":"NO_SHOW","status":"OPEN","createdAt":"2026-11-01T00:00:00Z"},
          "order":{"id":"o","orderCode":"ORDER","status":"NO_SHOW","storeId":"s","storeName":"Store","batchId":"b","quantity":1,"unitPrice":10000,"totalAmount":10000,"pickupStartsAt":"2026-11-01T00:00:00Z","pickupEndsAt":"2026-11-01T01:00:00Z","holdExpiresAt":"2026-11-01T00:00:00Z","acceptedAt":"2026-11-01T00:00:00Z"},
          "money":{"orderId":"o"},
          "boxes":[{"allocation":{"boxId":"box"},"box":{"box":{"id":"box","boxCode":"BOX","status":"BLOCKED","totalListedValue":10000,"safeUntil":"2026-11-02T00:00:00Z","packedAt":"2026-11-01T00:00:00Z"}}}],
          "handover":{"sessions":[{"id":"session","status":"STARTED","actorId":"staff","startedAt":"2026-11-01T00:00:00Z"}],"incidents":[]},
          "noShowCase":{"id":"n","verifiedAt":"2026-11-01T02:00:00Z","evidence":"Khách không đến","compensationStatus":"HELD"},
          "refundRequests":[{"id":"r","orderId":"o","status":"PENDING","requestedAmount":2000.00,"createdAt":"2026-11-01T02:00:00Z"}],
          "history":[{"action":"OPENED"}]
        }""")
        assertEquals("box", dto.boxes.single().box.box.id)
        assertEquals("session", dto.handover.sessions.single().id)
        assertEquals(2000L, dto.refundRequests.single().requestedAmount)
        assertEquals("HELD", dto.noShowCase?.compensationStatus)
        assertEquals(1, dto.history.size)
    }
}
