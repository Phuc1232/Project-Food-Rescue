package com.foodrescue.app.feature.account.data.remote

import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.account.domain.*
import com.foodrescue.app.feature.complaint.domain.*
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.menu.domain.StoreMenu
import com.foodrescue.app.feature.order.data.remote.RemoteCustomerOrderGateway
import com.foodrescue.app.feature.refund.domain.*
import com.foodrescue.app.feature.staff.data.remote.SaleBatchDto
import com.foodrescue.app.feature.staff.data.remote.StoreOpsApi
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping
import com.foodrescue.app.feature.staff.data.remote.boxDetails
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toMenuItem
import com.foodrescue.app.feature.store.data.remote.optional
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.surprisebox.domain.OwnerBoxCatalog
import com.foodrescue.app.feature.surprisebox.domain.SaleBatch
import com.foodrescue.app.feature.surprisebox.domain.PackedBox
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Every store the admin can see (all pages). */
private suspend fun allStores(api: AdminApi) = allPages(key = AdminStoreSummaryDto::id) { api.stores(page = it) }
private fun at(value: String?) = parseInstantMillisOrNull(value) ?: 0L
private fun note(text: String?, fallback: String) = (text?.trim()?.takeIf { it.length >= 10 } ?: fallback).take(500)
private fun profileOf(sub: com.foodrescue.app.feature.store.data.remote.SubmissionDto, contact: String, email: String): OwnerStoreProfile {
    val parts = sub.address.split(',').map(String::trim).filter(String::isNotBlank)
    val hours = sub.openingHours.firstOrNull()
    return OwnerStoreProfile(sub.storeName, "Tiệm bánh", contact, sub.contactPhone, parts.firstOrNull() ?: sub.address,
        parts.getOrNull(1) ?: "TP. Hồ Chí Minh", sub.businessDescription.orEmpty(), hours?.opensAt ?: "07:00", hours?.closesAt ?: "21:00",
        GeoPoint(sub.latitude, sub.longitude, 0f), email)
}

/** T3.2 partner applications: approve or ask for more information. */
internal class RemoteStoreApplicationRepository(private val api: AdminApi) : StoreApplicationRepository {
    override suspend fun applications(): List<StoreApplication> = coroutineScope {
        allPages(key = AdminApplicationSummaryDto::id) { api.applications(page = it) }.map { s -> async { map(apiCall { api.application(s.id) }, s.storeId) } }.awaitAll()
    }

    override suspend fun review(accountKey: String, expectedRevision: Long, action: StoreReviewAction, note: String): StoreApplication {
        val current = apiCall { api.application(accountKey) }
        if (current.revision.toLong() != expectedRevision || current.status != "SUBMITTED") throw StaleStoreApplication()
        val decision = if (action == StoreReviewAction.APPROVED) DecisionDto("APPROVE", note.trim().ifBlank { null })
            else DecisionDto("REQUEST_INFO", note.trim().ifBlank { "Vui lòng bổ sung thông tin hồ sơ." })
        val storeId = allPages(key = AdminApplicationSummaryDto::id) { api.applications(page = it) }.firstOrNull { it.id == accountKey }?.storeId ?: accountKey
        return try { map(apiCall { api.decideApplication(accountKey, decision) }, storeId) }
        catch (failure: ApiException) { if (failure.error is ApiError.Conflict) throw StaleStoreApplication() else throw failure }
    }

    private fun map(d: AdminApplicationDetailDto, storeId: String): StoreApplication {
        val status = when (d.status) { "APPROVED" -> StoreReviewStatus.APPROVED; "SUBMITTED" -> StoreReviewStatus.PENDING; else -> StoreReviewStatus.CHANGES_REQUIRED }
        val profile = profileOf(d.submission, d.applicant.displayName, d.applicant.email.orEmpty())
        val history = buildList {
            add(StoreReviewEvent(StoreReviewAction.SUBMITTED, at(d.submittedAt), d.applicant.displayName.ifBlank { "Chủ cửa hàng" }, submittedProfile = profile))
            if (status != StoreReviewStatus.PENDING) add(StoreReviewEvent(if (status == StoreReviewStatus.APPROVED) StoreReviewAction.APPROVED
                else StoreReviewAction.CHANGES_REQUESTED, maxOf(at(d.reviewedAt), at(d.submittedAt)), "Quản trị viên", d.reviewReason.orEmpty()))
        }
        return StoreApplication(d.id, stableIntId(storeId), OwnerStore(profile, status, at(d.submittedAt), d.reviewReason.orEmpty(),
            revision = d.revision.toLong(), reviewHistory = if (d.history.isEmpty()) history else d.history.flatMap { h ->
                buildList {
                    add(StoreReviewEvent(StoreReviewAction.SUBMITTED, at(h.submittedAt), d.applicant.displayName, submittedProfile = profile))
                    h.reviewedAt?.let { add(StoreReviewEvent(if (h.status == "APPROVED") StoreReviewAction.APPROVED else StoreReviewAction.CHANGES_REQUESTED,
                        at(it), "Quản trị viên", h.reviewReason.orEmpty())) }
                }
            }), documents = d.documents.map { com.foodrescue.app.feature.menu.domain.MenuAsset(it.fileId, it.originalName, it.mimeType,
                it.sizeBytes, if (it.mimeType == "application/pdf") "" else "server:${it.fileId}", "server:${it.fileId}") })
    }
}

/** T3.3/T7.5 store supervision: suspend/reactivate a store, block a sale batch (blocking is permanent on the server). */
internal class RemoteStoreSupervisionRepository(private val api: AdminApi, private val ops: StoreOpsApi,
    private val clock: () -> Long = System::currentTimeMillis) : StoreSupervisionRepository {
    override suspend fun stores(): List<SupervisedStore> = allStores(api).filter { it.status != "PENDING_APPROVAL" }.map { s ->
        SupervisedStore(s.id, stableIntId(s.id), OwnerStore(OwnerStoreProfile(name = s.name, contactName = s.owner.displayName,
            contactEmail = s.owner.email.orEmpty()), StoreReviewStatus.APPROVED, at(s.createdAt), revision = 0,
            governance = governance(s.status, null, s.statusChangedAt)))
    }

    override suspend fun detail(accountKey: String): StoreSupervisionDetail = coroutineScope {
        val d = apiCall { api.store(accountKey) }
        val menu = async { runCatching { apiCall { ops.menu(accountKey) }.map { it.toMenuItem() } }.getOrDefault(emptyList()) }
        val audits = async { runCatching { priceAudits(accountKey) }.getOrDefault(emptyMap()) }
        val p = d.profile
        val parts = p.address.split(',').map(String::trim)
        val hours = p.openingHours.firstOrNull()
        val entry = SupervisedStore(accountKey, stableIntId(accountKey), OwnerStore(OwnerStoreProfile(p.name, "Tiệm bánh", d.owner.displayName, "",
            parts.firstOrNull() ?: p.address, parts.getOrNull(1) ?: "TP. Hồ Chí Minh", p.description.orEmpty(), hours?.opensAt ?: "07:00",
            hours?.closesAt ?: "21:00", GeoPoint(p.latitude, p.longitude, 0f), d.owner.email.orEmpty()), StoreReviewStatus.APPROVED,
            revision = p.version, governance = governance(p.status, p.statusReason, null)))
        val count = { key: String -> d.orderCounts?.get(key)?.toString()?.toIntOrNull() ?: 0 }
        val (batches, boxes) = batchesAndBoxes(accountKey)
        val blocked = batches.filter { (dto, _) -> dto.status == "BLOCKED" }.map { (dto, batch) ->
            StoreRestrictionEvent("blocked:${dto.id}", StoreRestrictionAction.STOP_BATCH, dto.id, batch.template.name,
                note(dto.statusReason?.let { "Đã chặn: $it" }, "Đợt bán đã bị quản trị viên chặn."), "Quản trị viên", 0)
        }
        val supervised = entry.copy(store = entry.store.copy(governance = StoreGovernance(blocked + entry.store.governance.events)))
        StoreSupervisionDetail(supervised, StoreMenu(menu.await()), OwnerBoxCatalog(batches = batches.map { it.second }), boxes,
            d.recentHistory.mapIndexed { i, h -> StoreActivity("h$i", at(h.occurredAt), activityTitle(h.action), h.actorRole) },
            paidOrders = count("CONFIRMED"), activeHolds = count("PENDING_PAYMENT"), loadedAt = clock(), priceAudits = audits.await())
    }

    /**
     * Sale batches of the store (ADMIN may read them through the store endpoints) and the packed boxes of the most recent
     * [BOX_BATCHES] batches that are still running or blocked, newest packing first.
     */
    private suspend fun batchesAndBoxes(store: String): Pair<List<Pair<SaleBatchDto, SaleBatch>>, List<PackedBox>> = coroutineScope {
        val batches = apiCall { ops.batches(store) }.map { dto -> async {
            dto to with(StoreOpsMapping) { dto.toSaleBatch(apiCall { ops.counts(store, dto.id) }, forPacking = false) }
        } }.awaitAll().sortedByDescending { it.second.pickupStart }
        val recent = batches.filter { (dto, _) -> dto.status != "ENDED" }.take(BOX_BATCHES)
        val ids = recent.map { (dto, batch) -> async { apiCall { ops.boxes(store, dto.id) }.map { it.id to batch } } }.awaitAll().flatten()
        val details = ops.boxDetails(store, ids.map { it.first })
        val storeKey = stableIntId(store)
        batches to ids.mapNotNull { (id, batch) -> with(StoreOpsMapping) { details[id]?.toPackedBox(storeKey, batch) } }
            .sortedByDescending { it.packedAt }
    }

    override suspend fun decide(accountKey: String, draft: StoreRestrictionDraft): SupervisedStore {
        val reason = draft.note.trim()
        try {
            when (draft.action) {
                StoreRestrictionAction.SUSPEND_STORE -> apiCall { api.storeStatus(accountKey, StoreStatusDto("SUSPEND", reason, draft.existingOrderHandling)) }
                StoreRestrictionAction.RESTORE_STORE -> apiCall { api.storeStatus(accountKey, StoreStatusDto("REACTIVATE", reason)) }
                StoreRestrictionAction.STOP_BATCH -> apiCallNoContent { api.blockBatch(checkNotNull(draft.batch).id, ReasonBodyDto(reason)) }
                StoreRestrictionAction.RELEASE_BATCH -> throw ApiException(ApiError.Conflict("BATCH_BLOCKED_PERMANENTLY",
                    "Đợt bán đã bị chặn không thể mở lại; cửa hàng cần tạo đợt mới.", null))
            }
        } catch (failure: ApiException) { if (failure.error.code == "STALE" || failure.error is ApiError.Conflict && draft.action != StoreRestrictionAction.RELEASE_BATCH) throw StaleStoreSupervision() else throw failure }
        return stores().first { it.accountKey == accountKey }
    }

    override suspend fun blockBox(accountKey: String, boxId: String, reason: String, key: String): StoreSupervisionDetail {
        try { apiCall { api.blockBox(boxId, key, BoxBlockDto(reason.trim().take(2000))) } }
        catch (failure: ApiException) { if (failure.error is ApiError.Conflict) throw StaleStoreSupervision() else throw failure }
        return detail(accountKey)
    }

    override val supportsAuditLog: Boolean get() = true

    override suspend fun history(accountKey: String, filter: AuditFilter, nowMillis: Long): List<StoreAuditEntry> {
        val from = filter.period.days?.let { formatInstant(nowMillis - it * 86_400_000L) }
        val actor = filter.actor.trim().lowercase()
        return allPages(maxPages = 5, key = AuditLogDto::id) { api.auditLogs(accountKey, filter.target.entityType, from, page = it) }
            .map { StoreAuditEntry(it.id, at(it.occurredAt), it.action, it.entityType,
                it.actorDisplayName ?: it.actorLoginIdentifier ?: "Hệ thống", it.actorRole) }
            .filter { actor.isEmpty() || actor in it.actorName.lowercase() }
            .sortedByDescending { it.atMillis }
    }

    /** UC-75: price history and packed-box price snapshots of every menu item of the store. */
    private suspend fun priceAudits(store: String): Map<String, MenuPriceAudit> {
        val items = mutableListOf<MenuItemPriceAuditDto>()
        var page = 0
        do { val next = apiCall { api.menuPriceAudit(store, page) }.items; items += next.content; page++ } while (!next.isLast && page < 5)
        return items.associate { a -> a.item.id to MenuPriceAudit(a.item.id,
            a.priceHistory.map { MenuPriceChange(it.previousPrice, it.newPrice, at(it.changedAt), it.changedByDisplayName.ifBlank { "Cửa hàng" }, it.reason) }
                .sortedByDescending { it.atMillis },
            a.packedBoxPriceSummary.map { PackedPrice(it.unitPriceSnapshot, it.boxCount, it.totalQuantity, at(it.lastPackedAt),
                it.differsFromCurrentListedPrice, it.priceDeltaFromCurrentListedPrice) }, a.hasPackedPriceMismatch) }
    }

    private companion object { const val BOX_BATCHES = 10 }

    private fun governance(status: String, reason: String?, changedAt: String?) = StoreGovernance(
        if (status == "SUSPENDED") listOf(StoreRestrictionEvent("suspended", StoreRestrictionAction.SUSPEND_STORE, null, null,
            note(reason?.let { "Tạm khóa: $it" }, "Cửa hàng đang bị tạm khóa bởi quản trị viên."), "Quản trị viên", at(changedAt))) else emptyList())

    private fun activityTitle(action: String) = when (action) {
        "STORE_SUSPENDED" -> "Cửa hàng bị tạm khóa"; "STORE_REACTIVATED" -> "Cửa hàng được mở lại"
        "STORE_PROFILE_UPDATED" -> "Cập nhật hồ sơ"; "STORE_CHANGE_REQUESTED" -> "Yêu cầu đổi thông tin"
        "STORE_CHANGE_APPROVED" -> "Duyệt đổi thông tin"; "STORE_CHANGE_REJECTED" -> "Từ chối đổi thông tin"
        "STAFF_INVITED", "STAFF_ACCOUNT_CREATED", "STAFF_INVITATION_ACCEPTED" -> "Nhân viên mới"; "STAFF_REVOKED" -> "Thu hồi quyền nhân viên"
        else -> action
    }
}

/** T3.5 accounts: lock/unlock (locking revokes sessions; open orders need a plan → 409 OUTSTANDING_WORK). */
internal class RemoteAccountManagementRepository(private val api: AdminApi) : AccountManagementRepository {
    private val ids = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun keyOf(id: String) = MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).joinToString("") { "%02x".format(it) }.also { ids[it] = id }

    override suspend fun accounts(): List<ManagedAccount> = coroutineScope {
        allPages(key = AdminAccountSummaryDto::id) { api.accounts(page = it) }.map { s -> async { map(apiCall { api.account(s.id) }) } }.awaitAll()
    }

    override suspend fun decide(key: String, decision: AccountDecision): ManagedAccount {
        val id = ids[key] ?: throw StaleAccountDecision()
        val current = map(apiCall { api.account(id) })
        if (current.protected) throw ProtectedAccount()
        if (current.record.revision != decision.expectedRevision) throw StaleAccountDecision()
        val action = if (decision.status == AccountStatus.SUSPENDED) "LOCK" else "UNLOCK"
        return map(apiCall { api.accountStatus(id, AccountStatusDto(action, decision.reason.trim(), decision.outstandingPlan.trim().ifBlank { null })) })
    }

    private fun map(d: AdminAccountDetailDto): ManagedAccount {
        val a = d.account
        val events = if (a.status == "LOCKED" || a.status == "DISABLED") listOf(AccountStatusEvent("locked", AccountStatus.SUSPENDED,
            note(d.statusReason, "Tài khoản đang bị khóa bởi quản trị viên."), "Quản trị viên", at(d.statusChangedAt))) else emptyList()
        val roles = buildSet {
            add(AccountRole.CUSTOMER); if ("ADMIN" in a.roles) add(AccountRole.ADMIN)
            if (d.stores.any { it.relation == "OWNER" }) add(AccountRole.OWNER); if (d.stores.any { it.relation == "STAFF" }) add(AccountRole.STAFF)
        }
        return ManagedAccount(AccountRecord(keyOf(a.id), CustomerProfile(a.displayName, a.email), at(a.createdAt), null, events.size.toLong(), events),
            a.displayName, a.email, "", roles, d.stores.map { s ->
                AccountRelationship(if (s.relation == "OWNER") AccountRole.OWNER else AccountRole.STAFF, stableIntId(s.storeId), s.storeName,
                    s.assignmentStatus ?: s.storeStatus, s.permissions)
            }, pendingOrders = d.outstandingCustomerOrders + d.outstandingStoreOrders)
    }
}

/** T8.1 complaint review: request information, reject, resolve, or decide with a refund allocation. */
internal class RemoteComplaintReviewRepository(private val api: AdminApi, private val orders: RemoteCustomerOrderGateway) : ComplaintReviewRepository {
    override suspend fun load(): List<ComplaintReviewCase> = coroutineScope {
        allPages(key = AdminComplaintSummaryDto::id) { api.complaints(page = it) }.map { s -> async { map(apiCall { api.complaint(s.id) }) } }.awaitAll()
    }

    override suspend fun review(expected: ComplaintReviewCase, action: ComplaintReviewAction, note: String, refundAmount: Long,
        liability: ComplaintLiability?): ComplaintReviewCase {
        val responsibility = if (action.requiresLiability) requireNotNull(liability).name else "NONE"
        val id = expected.complaint.id
        val detail = apiCall { api.complaint(id) }
        if (complaintStatus(detail.complaint) != expected.complaint.status) throw StaleComplaintReview()
        val reason = note.trim().ifBlank { "Quyết định của quản trị viên" }
        val key = UUID.nameUUIDFromBytes("$id:$action:$responsibility:$refundAmount:$reason".toByteArray()).toString()
        val result = when (action) {
            ComplaintReviewAction.RECEIVED -> apiCall { api.receiveComplaint(id) }
            ComplaintReviewAction.INFO_REQUESTED -> apiCall { api.requestInfo(id, NoteDto(note.trim())) }
            ComplaintReviewAction.REJECTED -> apiCall { api.decideComplaint(id, key, ComplaintDecisionDto("REJECTED", "NONE", reason)) }
            ComplaintReviewAction.RESOLVED -> apiCall { api.decideComplaint(id, key, ComplaintDecisionDto("APPROVED", responsibility, reason)) }
            ComplaintReviewAction.REFUND_REQUESTED -> {
                if (refundAmount <= 0 || refundAmount > detail.payments.sumOf { it.refundableAmount }) throw ChangedComplaintOrder()
                var remaining = refundAmount
                val allocations = detail.payments.filter { it.status == "VERIFIED" && it.refundableAmount > 0 }.mapNotNull { payment ->
                    val amount = minOf(remaining, payment.refundableAmount)
                    if (amount <= 0) null else AllocationDto(payment.id, amount).also { remaining -= amount }
                }
                if (remaining != 0L) throw ChangedComplaintOrder()
                val outcome = if (refundAmount >= detail.money.verifiedPaid) "APPROVED" else "PARTIAL"
                apiCall { api.decideComplaint(id, key, ComplaintDecisionDto(outcome, responsibility, reason, allocations)) }
            }
        }
        return map(result)
    }

    override suspend fun close(expected: ComplaintReviewCase): ComplaintReviewCase = try {
        map(apiCall { api.closeComplaint(expected.complaint.id) })
    } catch (failure: ApiException) {
        when {
            failure.error.code == "REFUND_PENDING" -> throw ComplaintRefundPending()
            failure.error is ApiError.Conflict -> throw StaleComplaintReview()
            else -> throw failure
        }
    }

    private fun complaintStatus(c: ComplaintDetailDto) = when (c.status) {
        "OPEN" -> ComplaintStatus.PENDING
        "INVESTIGATING", "AWAITING_EVIDENCE" -> ComplaintStatus.IN_REVIEW
        else -> if (c.outcome == "REJECTED") ComplaintStatus.REJECTED else ComplaintStatus.RESOLVED
    }

    private fun map(d: AdminComplaintDetailDto): ComplaintReviewCase {
        val c = d.complaint
        val order = orders.map(d.order, null, d.money, null)
        val created = at(c.createdAt)
        return ComplaintReviewCase(d.order.storeId, CustomerComplaint(c.id,
            ComplaintOrder(d.order.id, d.order.orderCode, d.order.storeName, order.boxSnapshot?.name ?: "Surprise Box", d.order.quantity, d.order.totalAmount, order.createdAtMillis),
            reasonOf(c.type), c.description, emptyList(), complaintStatus(c), created, maxOf(created, at(c.resolvedAt), at(c.closedAt)),
            c.decision ?: c.requestedInfoNote,
            server = ComplaintServerFacts(c.status, c.outcome, c.approvedRefundAmount ?: 0,
                (d.refundRequests + c.refundRequests).distinctBy { it.id }.sumOf { it.refundedAmount }, c.attachmentFileIds, c.responsibility)), order,
            packedBoxes = d.boxes.map { with(StoreOpsMapping) { it.box.toPackedBox(stableIntId(d.order.storeId), null) } },
            refundableAmount = d.payments.sumOf { it.refundableAmount },
            serverHandover = d.handover.sessions.map { "${it.startedAt} · ${it.status} · ${it.actorId}" } +
                d.handover.incidents.map { "${it.occurredAt} · ${it.reason} · Khách đã đến: ${it.customerArrived} · ${it.resolution.orEmpty()}" } +
                listOfNotNull(d.noShowCase?.let { "No-show ${it.verifiedAt} · ${it.evidence} · ${it.compensationStatus} · Hạn phản ánh: ${it.disputeDeadline.orEmpty()}" }),
            serverRefunds = d.refundRequests.map { "${it.createdAt} · ${it.status} · ${it.approvedAmount ?: it.requestedAmount} đ · ${it.reason}" },
            serverTimeline = d.history.map { h -> listOfNotNull(h["created_at"], h["action"]).joinToString(" · ") { it.toString().trim('"') } })
    }

    companion object {
        fun reasonOf(type: String) = when (type) {
            "FOOD_SAFETY" -> ComplaintReason.FOOD_QUALITY; "BOX_VALUE" -> ComplaintReason.MISSING_ITEMS
            "PICKUP", "NO_SHOW" -> ComplaintReason.PICKUP_ISSUE; "PAYMENT" -> ComplaintReason.PAYMENT_REFUND; else -> ComplaintReason.OTHER
        }
        fun typeOf(reason: ComplaintReason) = when (reason) {
            ComplaintReason.FOOD_QUALITY -> "FOOD_SAFETY"; ComplaintReason.MISSING_ITEMS -> "BOX_VALUE"
            ComplaintReason.STORE_UNAVAILABLE, ComplaintReason.PICKUP_ISSUE -> "PICKUP"; ComplaintReason.PAYMENT_REFUND -> "PAYMENT"
            ComplaintReason.OTHER -> "OTHER"
        }
    }
}

/**
 * T6.5 refunds (D3, two steps): approve the amount → the admin transfers by hand → `confirm` with the bank transaction id,
 * transfer time and an evidence file the admin uploaded (or `fail`, which keeps the obligation approved for a later confirm).
 */
internal class RemoteAdminRefundRepository(private val api: AdminApi, private val files: FileUploading) : AdminRefundRepository {
    /** One upload per chosen evidence file, so a retried confirmation does not upload it again. */
    private val evidence = java.util.concurrent.ConcurrentHashMap<String, String>()

    override suspend fun load(): List<RefundCase> = allPages(key = RefundRequestDto::id) { api.refunds(page = it) }.map(::map)

    override suspend fun recipient(requestId: String): RefundRecipient? =
        apiCall { api.refundRecipient(requestId) }.let { response ->
            response.account?.let { RefundRecipient(it.bank, it.holder, it.number, response.version) }
        }

    override suspend fun reviewRecipient(requestId: String, version: Long, accept: Boolean, note: String?) {
        apiCall { api.reviewRecipient(requestId, ReviewRecipientDto(accept, version, note)) }
    }

    override suspend fun decide(expected: RefundCase, approve: Boolean, note: String): RefundCase {
        if (!approve) throw ApiException(ApiError.Conflict("REFUND_CANNOT_BE_REJECTED",
            "Nghĩa vụ hoàn tiền không thể từ chối; hãy duyệt số tiền phù hợp.", null))
        return try { map(apiCall { api.approveRefund(expected.id, RefundApproveDto(expected.amount, note.trim().ifBlank { "Duyệt hoàn tiền" })) }) }
        catch (failure: ApiException) { if (failure.error is ApiError.Conflict) throw StaleRefund() else throw failure }
    }

    override suspend fun confirmTransfer(expected: RefundCase, transfer: RefundTransfer): RefundCase {
        current(expected)
        val fileId = evidence[transfer.evidenceUri] ?: files.upload(transfer.evidenceUri, "chung-tu-hoan-tien").id
            .also { evidence[transfer.evidenceUri] = it }
        val body = RefundConfirmDto(transfer.bankTransactionId.trim(), formatInstant(transfer.transferredAtMillis), fileId,
            transfer.note.trim().ifBlank { null }, expected.server?.version)
        return try { map(apiCall { api.confirmRefund(expected.id, body) }) }
        catch (failure: ApiException) {
            if (failure.error !is ApiError.Conflict) throw failure
            // Same status as when the admin opened the form → the only remaining 409 is a reused bank transaction id.
            val fresh = map(apiCall { api.refund(expected.id) })
            if (fresh.status != expected.status || fresh.server?.version != expected.server?.version || !fresh.destinationReady)
                throw StaleRefund()
            throw DuplicateBankTransaction()
        }
    }

    override suspend fun failTransfer(expected: RefundCase, note: String): RefundCase {
        current(expected)
        return try { map(apiCall { api.failRefund(expected.id, NoteDto(note.trim())) }) }
        catch (failure: ApiException) { if (failure.error is ApiError.Conflict) throw StaleRefund() else throw failure }
    }

    /** The obligation must still be in the state the admin reviewed (approved, not yet fulfilled). */
    private suspend fun current(expected: RefundCase) {
        val now = map(apiCall { api.refund(expected.id) })
        if (now.status != expected.status || now.server?.version != expected.server?.version || !now.canRecordTransfer) throw StaleRefund()
    }

    internal fun map(r: RefundRequestDto): RefundCase {
        val source = when {
            r.reasonCode?.contains("COMPLAINT") == true -> RefundSource.COMPLAINT
            r.reasonCode?.contains("NO_SHOW") == true -> RefundSource.NO_SHOW_POLICY
            else -> RefundSource.STORE_CANCELLATION
        }
        val created = at(r.createdAt)
        val reason = r.reason.ifBlank { "Hoàn tiền" }
        val amount = r.approvedAmount ?: r.requestedAmount
        val attempts = r.attempts.sortedBy { at(it.recordedAt) }
        val status = when (r.status) {
            "PENDING" -> AdminRefundStatus.PENDING
            "FULFILLED" -> AdminRefundStatus.COMPLETED
            "REJECTED" -> AdminRefundStatus.REJECTED
            else -> if (attempts.lastOrNull()?.status == "FAILED") AdminRefundStatus.FAILED else AdminRefundStatus.PROCESSING
        }
        val transaction = if (status == AdminRefundStatus.PENDING) null else {
            val events = mutableListOf<RefundEvent>()
            fun add(next: AdminRefundStatus, atMillis: Long, text: String) =
                events.add(RefundEvent(next, "Quản trị viên", maxOf(atMillis, events.lastOrNull()?.atMillis ?: created), note(text, "Cập nhật hoàn tiền")))
            add(AdminRefundStatus.PROCESSING, at(r.approvedAt), "Đã duyệt hoàn ${amount} đ; chờ chuyển khoản cho khách.")
            attempts.forEach { a ->
                if (a.status == "SUCCEEDED") add(AdminRefundStatus.COMPLETED, at(a.recordedAt),
                    "Đã chuyển khoản, mã giao dịch ${a.bankTransactionId.orEmpty()}" + (a.note?.let { ". $it" } ?: ""))
                else if (a.status == "FAILED") add(AdminRefundStatus.FAILED, at(a.recordedAt), a.note ?: "Chuyển khoản không thành công.")
            }
            if (events.last().status != status) add(status, events.last().atMillis, "Trạng thái hoàn tiền: ${r.status}")
            ManagedRefund(r.id, if (status == AdminRefundStatus.REJECTED) RefundSource.STORE_CANCELLATION else source, r.orderId, reason,
                amount, created, status, events)
        }
        return RefundCase(r.customerName ?: r.orderCode, r.orderId, r.id, source, r.orderId, reason, amount, created, null, transaction,
            server = RefundServerFacts(r.orderCode.ifBlank { r.orderId.take(8) }, r.customerName.orEmpty(),
                r.refundableFromPayment ?: 0, r.paymentAmount ?: 0, r.refundedAmount, r.paymentReference, r.recipientStatus, r.version))
    }
}

/**
 * T8.4 settlements: the admin drafts a period per store (server snapshots eligible ledger lines and held orders), confirms it,
 * records a PENDING payout with the bank reference, then verifies or fails it against the statement.
 */
internal class RemoteAdminSettlementRepository(private val api: AdminApi, private val files: FileUploading,
    private val clock: () -> Long = System::currentTimeMillis) : AdminSettlementRepository {
    override val canCreateDrafts: Boolean get() = true
    private val evidence = java.util.concurrent.ConcurrentHashMap<String, String>()

    override suspend fun load(): AdminFinanceSnapshot = coroutineScope {
        val directory = async { allStores(api) }
        val totals = async {
            val ledger = optional { api.financeStatistics(null, null) }?.ledger
            ledger?.let { SettlementSystemTotals(it.verifiedCollectedAmount, it.verifiedRefundedAmount,
                it.pendingRefundAmount, it.eligibleCommissionAmount) }
        }
        val list = allPages(key = AdminSettlementDto::id) { api.settlements(page = it) }
        val details = list.map { s -> async { apiCall { api.settlement(s.id) } } }
        val payouts = list.map { it.storeId }.distinct().map { id -> async { id to accounts(id) } }.awaitAll().toMap()
        val stores = directory.await()
        val storeNames = stores.associate { it.id to it.name }
        AdminFinanceSnapshot(details.awaitAll().map { d -> managed(d, storeNames[d.storeId] ?: "Cửa hàng", payouts[d.storeId]) },
            loadedAt = clock(), eligibleStores = eligibleStores(stores), systemTotals = totals.await())
    }

    override suspend fun draftStores(): List<SettlementStoreOption> = eligibleStores(allStores(api))

    private fun eligibleStores(stores: List<AdminStoreSummaryDto>) = stores
        .filter { it.status == "ACTIVE" || it.status == "SUSPENDED" }.map { SettlementStoreOption(it.id, it.name) }.sortedBy { it.name }

    override suspend fun createDraft(storeId: String, period: RevenueWindow): ManagedSettlement = coroutineScope {
        val name = async { runCatching { apiCall { api.store(storeId) }.profile.name }.getOrDefault("Cửa hàng") }
        val account = async { accounts(storeId) }
        val detail = try { apiCall { api.draftSettlement(SettlementDraftDto(storeId, formatInstant(period.start), formatInstant(period.endExclusive))) } }
        catch (failure: ApiException) {
            if (failure.error is ApiError.Conflict && failure.error.serverMessage.contains("overlap", true)) throw SettlementPeriodConflict() else throw failure
        }
        managed(detail, name.await(), account.await())
    }

    override suspend fun decide(expected: ManagedSettlement, decision: SettlementDecision): ManagedSettlement {
        val id = expected.record.id
        val detail = apiCall { api.settlement(id) }
        if (status(detail) != expected.record.status) throw StaleFinanceData()
        try {
            when (decision.action) {
                SettlementAction.CONFIRM -> apiCallNoContent { api.confirmSettlement(id) }
                SettlementAction.START -> {
                    val account = optional { api.payoutAccount(detail.storeId) } ?: throw ApiException(ApiError.Conflict("NO_PAYOUT_ACCOUNT", "Cửa hàng chưa có tài khoản nhận tiền.", null))
                    if (PayoutAccountVersion(account.id, account.accountVersion) != expected.recipientVersion) throw StaleFinanceData()
                    apiCall { api.createPayout(id, CreatePayoutDto(account.id, account.accountVersion, detail.remainingPayableAmount,
                        decision.transferReference.trim().ifBlank { throw ApiException(ApiError.Validation("TRANSFER_REFERENCE", "Nhập mã giao dịch chuyển khoản.", null, emptyList())) })) }
                }
                SettlementAction.COMPLETE -> {
                    val uri = checkNotNull(decision.evidenceUri) { "Payout evidence is required" }
                    val fileId = evidence[uri] ?: files.upload(uri, "chung-tu-chi-tra").id.also { evidence[uri] = it }
                    apiCall { api.verifyPayout(pendingPayout(detail), VerifyPayoutDto(formatInstant(checkNotNull(decision.transferredAtMillis)), fileId,
                        decision.reason.trim().ifBlank { null })) }
                }
                SettlementAction.FAIL -> apiCall { api.failPayout(pendingPayout(detail), ReasonBodyDto(decision.reason.trim().ifBlank { "Chuyển khoản thất bại" })) }
                SettlementAction.VOID -> throw ApiException(ApiError.Conflict("SETTLEMENT_VOID_UNSUPPORTED", "Không hủy được bảng đối soát đã lập.", null))
            }
        } catch (failure: ApiException) {
            // CONFIRM: the ledger changed since the draft snapshot → the admin rebuilds the draft and reviews it again.
            if (failure.error is ApiError.Conflict && decision.action == SettlementAction.CONFIRM) throw StaleFinanceData() else throw failure
        }
        return load().settlements.first { it.record.id == id }
    }

    /** Only the current masked recipient belongs in the settlement list. */
    private suspend fun accounts(storeId: String): MaskedPayoutAccountDto? =
        optional { api.payoutAccounts(storeId) }?.activeAccount?.takeIf { it.effectiveUntil == null }

    private fun pendingPayout(d: AdminSettlementDetailDto) = d.payouts.lastOrNull { it.status == "PENDING" }?.id
        ?: throw ApiException(ApiError.Conflict("NO_PENDING_PAYOUT", "Chưa có lệnh chi đang chờ xác nhận.", null))

    internal fun status(d: AdminSettlementDetailDto): SettlementStatus = when (d.status) {
        "DRAFT" -> SettlementStatus.PENDING
        "PAID" -> SettlementStatus.PAID
        else -> when {
            d.payouts.any { it.status == "PENDING" } -> SettlementStatus.PROCESSING
            d.payouts.lastOrNull()?.status == "FAILED" -> SettlementStatus.FAILED
            else -> SettlementStatus.READY
        }
    }

    internal fun managed(d: AdminSettlementDetailDto, storeName: String, account: MaskedPayoutAccountDto?): ManagedSettlement {
        val status = status(d)
        val start = at(d.periodStartsAt); val end = maxOf(at(d.periodEndsAt), start + 1)
        val confirmed = parseInstantMillisOrNull(d.confirmedAt)
        val lines = d.orders?.map { order ->
            val label = when {
                order.includesSale -> "Đơn đã giao"
                order.noShowAmount != 0L -> entryLabel("NO_SHOW_COMPENSATION")
                else -> entryLabel("ADJUSTMENT")
            }
            SettlementLine(order.orderId, order.orderCode, label, order.quantity, order.grossAmount,
                order.commissionBps, order.commissionAmount, order.refundedAmount, order.storeAmount,
                order.noShowAmount, order.storeAdjustmentAmount)
        } ?: d.lines.groupBy { it.orderId }.map { (id, entries) ->
            SettlementLine(id, entries.first().orderCode.ifBlank { id.take(8) }, "", 0, 0, 0, 0,
                storeAmount = revenueSum(entries.map { it.amount }))
        }
        val recovery = d.totalAmount - d.payableAmount
        // Logical order (confirm, then payouts as the server lists them); the transfer time may precede the confirmation.
        val history = mutableListOf<SettlementEvent>()
        fun add(status: SettlementStatus, time: Long?, note: String) = history.add(SettlementEvent(status, "Quản trị viên",
            maxOf(time ?: 0, history.lastOrNull()?.atMillis ?: confirmed ?: start), note))
        confirmed?.let { add(SettlementStatus.READY, it, "Đã xác nhận bảng đối soát") }
        d.payouts.forEach { p ->
            add(SettlementStatus.PROCESSING, parseInstantMillisOrNull(p.transferredAt), "Lệnh chi ${p.transferReference} · ${p.amount} đ")
            val decided = parseInstantMillisOrNull(p.confirmedAt)
            if (p.status == "VERIFIED") add(SettlementStatus.PAID, decided, p.note ?: "Đã đối chiếu sao kê")
            if (p.status == "FAILED") add(SettlementStatus.FAILED, decided, p.failureReason ?: "Chuyển khoản thất bại")
        }
        val last = d.payouts.lastOrNull()
        val record = RevenueSettlement(d.id, stableIntId(d.storeId), RevenueWindow(start, end), lines, status,
            account?.let { SettlementDestination(it.bankCode, it.accountHolderName, it.accountNumberMasked.takeLast(4), it.accountNumberMasked) },
            updatedAt = history.lastOrNull()?.atMillis ?: parseInstantMillisOrNull(d.snapshotTakenAt),
            paidAt = d.payouts.lastOrNull { it.status == "VERIFIED" }?.let { parseInstantMillisOrNull(it.confirmedAt) }.takeIf { status == SettlementStatus.PAID },
            transferReference = d.payouts.lastOrNull { it.status == "VERIFIED" || it.status == "PENDING" }?.transferReference,
            failureReason = last?.failureReason.takeIf { last?.status == "FAILED" }, history = history,
            balances = SettlementBalances(d.payableAmount, d.verifiedPaidAmount, d.pendingPayoutAmount,
                d.remainingPayableAmount, d.recoveryAmount, d.orders != null),
            adjustments = if (recovery > 0) listOf(SettlementAdjustment("Thu hồi kỳ trước", d.id, recovery)) else emptyList())
        val issues = buildSet {
            if (status == SettlementStatus.PENDING && d.unresolvedExceptions.isNotEmpty()) add(SettlementIssue.ORDER_CHANGED)
            if (status in setOf(SettlementStatus.READY, SettlementStatus.FAILED) && account == null) add(SettlementIssue.BANK)
            if (status in setOf(SettlementStatus.READY, SettlementStatus.FAILED) && d.remainingPayableAmount <= 0) add(SettlementIssue.AMOUNT)
        }
        fun hold(h: HeldItemDto) = SettlementHold(h.orderId, holdLabel(h.reason), h.amount, h.detail)
        return ManagedSettlement(storeName, record, account?.let { StorePayoutAccount(it.bankCode, it.accountHolderName, it.accountNumberMasked) },
            issues, serverStoreId = d.storeId, held = d.heldItems.map(::hold), blocking = d.unresolvedExceptions.map(::hold),
            recipientVersion = account?.let { PayoutAccountVersion(it.id, it.accountVersion) })
    }

    companion object {
        fun entryLabel(type: String) = when (type) {
            "STORE_PAYABLE" -> "Doanh thu đơn đã giao"; "NO_SHOW_COMPENSATION" -> "Bồi thường khách không đến"
            "ADJUSTMENT" -> "Điều chỉnh"; else -> type
        }
        fun holdLabel(reason: String) = when (reason) {
            "OPEN_COMPLAINT" -> "Đang có khiếu nại"; "OPEN_DISPUTE" -> "Khách đang phản ánh no-show"
            "NO_SHOW_HELD" -> "Bồi thường no-show đang giữ"; "MISSING_LEDGER_ENTRY" -> "Thiếu bút toán sổ cái"; "LEDGER_IMBALANCE" -> "Sổ cái lệch số"
            "PENDING_REFUND" -> "Đang chờ hoàn tiền"; else -> reason
        }
    }
}

/** T4.5 versioned financial policy (commission, no-show retention, dispute window 48 h). */
internal class RemoteFinancialPolicyRepository(private val api: AdminApi, private val clock: () -> Long = System::currentTimeMillis) : FinancialPolicyRepository {
    override suspend fun load(): FinancialPolicyBook {
        val list = apiCall { api.policies() }.sortedBy { it.version }
        var lastPublished = 0L
        return FinancialPolicyBook(list.mapIndexed { i, p ->
            val effective = at(p.effectiveFrom)
            val published = minOf(effective, maxOf(at(p.createdAt), lastPublished)).also { lastPublished = it }
            FinancialPolicy(FinancialTerms((i + 1).toLong(), (p.commissionRate * 10_000).roundToInt().coerceIn(0, 10_000),
                noShowRefundBps = (10_000 - (p.noShowRetentionRate * 10_000).roundToInt()).coerceIn(0, 10_000),
                cancellationTerms = p.cancellationTerms, refundTerms = p.refundTerms, serverManaged = true),
                effective, published, p.createdAt.ifBlank { "Hệ thống" }.let { "Quản trị viên" }, note(p.reason, "Chính sách tài chính phiên bản ${p.version}"))
        })
    }

    override suspend fun publish(expectedRevision: Long, terms: FinancialTerms, effectiveAt: Long, reason: String): FinancialPolicyBook {
        val latest = apiCall { api.policies() }.maxByOrNull { it.version } ?: throw StaleFinanceData()
        if (apiCall { api.policies() }.size.toLong() != expectedRevision) throw StaleFinanceData()
        require(terms.cancellationTerms.isNotBlank() && terms.refundTerms.isNotBlank())
        apiCall { api.publishPolicy(PolicyWriteDto(latest.version, terms.commissionBps / 10_000.0, 1 - terms.noShowRefundBps / 10_000.0, 48,
            terms.cancellationTerms.trim(), terms.refundTerms.trim(), formatInstant(maxOf(effectiveAt, clock())), reason.trim())) }
        return load()
    }
}
