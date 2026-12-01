package com.foodrescue.app.feature.complaint.domain

internal interface ComplaintRepository {
    val requiresConfirmation: Boolean get() = false
    fun load(): List<CustomerComplaint>
    fun loadDraft(): ComplaintDraft?
    fun saveDraft(draft: ComplaintDraft?)
    fun submit(complaint: CustomerComplaint): Boolean
    suspend fun refresh(): List<CustomerComplaint> = load()
    suspend fun submitRecipient(complaintId: String, requestId: String, version: Long, account: RefundAccountInput): CustomerComplaint =
        throw UnsupportedOperationException()
    suspend fun submitConfirmed(complaint: CustomerComplaint): CustomerComplaint {
        check(submit(complaint)); return complaint
    }
    suspend fun supplement(id: String, description: String, evidence: List<ComplaintEvidence>): CustomerComplaint =
        error("Supplement is unavailable in the offline demo")
}

internal enum class EvidenceIssue { UNSUPPORTED, TOO_LARGE, UNREADABLE, LIMIT_REACHED }
internal sealed interface EvidenceImportResult {
    data class Added(val evidence: ComplaintEvidence) : EvidenceImportResult
    data class Failed(val issue: EvidenceIssue) : EvidenceImportResult
}

internal interface ComplaintEvidenceStore {
    suspend fun import(sourceUri: String): EvidenceImportResult
    suspend fun remove(evidence: ComplaintEvidence)
    fun isAvailable(evidence: ComplaintEvidence): Boolean
}
