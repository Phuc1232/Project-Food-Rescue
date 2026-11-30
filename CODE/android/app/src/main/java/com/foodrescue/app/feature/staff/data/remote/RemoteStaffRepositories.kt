package com.foodrescue.app.feature.staff.data.remote

import com.foodrescue.app.core.network.*
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toMenuItem
import com.foodrescue.app.feature.staff.data.remote.StoreOpsMapping.toPackedBox
import com.foodrescue.app.feature.staff.domain.*
import com.foodrescue.app.feature.surprisebox.domain.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** T4.4 packing: menu + batches + packed boxes; one POST per box with the draft id as requestKey (safe to retry). */
internal class RemoteStaffPackingRepository(private val api: StoreOpsApi, private val context: RemoteStoreContext,
    private val clock: () -> Long = System::currentTimeMillis) : StaffPackingRepository {
    override suspend fun load(): StaffWorkspace = coroutineScope {
        val ctx = context.current()
        val menu = async { apiCall { api.menu(ctx.storeId) }.map { it.toMenuItem() } }
        val batches = api.storeBatches(ctx.storeId).filter { it.control != BatchControl.ENDED || it.sold > 0 }
        val boxes = batches.filter { it.control != BatchControl.ENDED }.map { batch ->
            async { apiCall { api.boxes(ctx.storeId, batch.id) }.map { it.id } to batch }
        }.awaitAll()
        val details = api.boxDetails(ctx.storeId, boxes.flatMap { it.first })
        StaffWorkspace(ctx.access, menu.await(), batches,
            boxes.flatMap { (ids, batch) -> ids.mapNotNull { details[it]?.toPackedBox(ctx.storeKey, batch) } })
    }

    override suspend fun prefill(boxId: String): Map<String, Int> =
        apiCall { api.prefill(context.current().storeId, boxId) }.filter { it.status == "ACTIVE" }.associate { it.menuItemId to it.quantity }

    override suspend fun complete(draft: PackingDraft): PackedBox {
        val ctx = context.current()
        val quantities = draft.selections.map { StoreOpsMapping.wholeQuantity(it.quantity) }
        if (quantities.any { it == null }) throw PackingException(setOf(PackingIssue.ITEMS))
        val body = BoxPackDto(draft.id, draft.selections.zip(quantities).map { (s, q) ->
            BoxPackItemDto(s.itemId, q!!, formatInstant(draft.expiresAt), s.unitPrice) },
            draft.storage?.name ?: BoxStorage.AMBIENT.name, draft.foodChecked && draft.packagingChecked && draft.allergensChecked)
        val detail = try { apiCall { api.pack(ctx.storeId, draft.batchId, body) } } catch (failure: ApiException) {
            throw when {
                failure.error.code.contains("PRICE") -> PackingException(setOf(PackingIssue.MENU_CHANGED))
                failure.error.code.contains("VALUE") -> PackingException(setOf(PackingIssue.VALUE))
                failure.error.code.contains("SAFE") || failure.error.code.contains("EXPIR") -> PackingException(setOf(PackingIssue.EXPIRY))
                else -> failure
            }
        }
        val batch = api.storeBatches(ctx.storeId).firstOrNull { it.id == draft.batchId }
        return detail.toPackedBox(ctx.storeKey, batch)
    }
}

/** T7.1/T7.2 handover: the server verifies the customer's code, then a pickup session is started and completed. */
internal class RemoteStaffHandoverRepository(private val api: StoreOpsApi, private val context: RemoteStoreContext,
    private val clock: () -> Long = System::currentTimeMillis) : StaffHandoverRepository {
    override suspend fun load(): HandoverWorkspace = coroutineScope {
        val ctx = context.current()
        val orders = async { apiCall { api.pickupOrders(ctx.storeId, includeCompleted = true) } }
        val overdue = async { if (ctx.canConfirmNoShow) apiCall { api.overdue(ctx.storeId) } else emptyList() }
        val batches = api.storeBatches(ctx.storeId)
        val list = orders.await()
        val overdueOrders = overdue.await()
        val activeBoxes = list.filter { it.status != "COMPLETED" }.flatMap { it.boxes }
        val overdueBoxes = overdueOrders.filter { it.status != "NO_SHOW" }.flatMap { it.boxes }
        val details = api.boxDetails(ctx.storeId, (activeBoxes + overdueBoxes).map { it.boxId })
        val byBatch = batches.associateBy { it.id }
        val scheduledOrders = list.map { o ->
            val batch = o.boxes.firstNotNullOfOrNull { details[it.boxId]?.box?.batchId }?.let(byBatch::get)
            StoreOpsMapping.storeOrder(o.orderId, o.orderCode, o.status, o.quantity, o.pickupStartsAt, o.pickupEndsAt, o.money, ctx.storeKey, batch)
                .copy(collectedAtMillis = o.completedAt?.let(::parseInstantMillis))
        }
        val pastDue = overdueOrders.map { o ->
            val batch = o.boxes.firstNotNullOfOrNull { details[it.boxId]?.box?.batchId }?.let(byBatch::get)
            o.toReservation(ctx.storeKey, batch)
        }
        HandoverWorkspace(ctx.access, (pastDue + scheduledOrders).distinctBy { it.id },
            details.values.map { it.toPackedBox(ctx.storeKey, it.box.batchId?.let(byBatch::get)) })
    }

    override suspend fun verifyCode(order: BoxReservation, code: String): Boolean {
        val ctx = context.current()
        return verifiedOrder(ctx.storeId, code)?.orderId == order.id
    }

    private suspend fun verifiedOrder(store: String, code: String): PickupVerificationDto? = try {
        apiCall { api.verify(store, PickupVerifyDto(normalizePickupCode(code))) }
    } catch (failure: ApiException) {
        if (failure.error is ApiError.Validation || failure.error is ApiError.NotFound) null else throw failure
    }

    override suspend fun complete(draft: HandoverDraft): BoxReservation {
        val ctx = context.current()
        // Completed orders leave the pickup list, so read the order first.
        val order = load().orders.firstOrNull { it.id == draft.orderId } ?: throw HandoverException(setOf(HandoverIssue.ORDER))
        val verified = verifiedOrder(ctx.storeId, draft.code)
        if (verified == null || verified.orderId != draft.orderId) throw HandoverException(setOf(HandoverIssue.CODE))
        val session = apiCall { api.startSession(ctx.storeId, draft.orderId, draft.requestId) }
        // The server binds one Idempotency-Key to the whole session (start + complete).
        apiCall { api.completeSession(ctx.storeId, session.id, draft.requestId) }
        val now = clock().coerceAtLeast(order.createdAtMillis)
        val boxIds = verified.boxes.map { it.boxId }.takeIf { it.size == order.quantity } ?: draft.boxIds
        return order.copy(collectedAtMillis = now, serverStatus = "COMPLETED",
            handover = HandoverReceipt(draft.requestId, boxIds, ctx.access.employee.id, ctx.access.employee.name, now))
    }

    override suspend fun recordFailure(draft: HandoverFailureDraft): BoxReservation {
        val ctx = context.current()
        val reason = draft.reason ?: HandoverFailureReason.OTHER
        val incident = apiCall { api.incident(ctx.storeId, draft.orderId, IncidentDto(
            listOf(reason.name, draft.note.trim()).filter(String::isNotBlank).joinToString(": ").take(1000),
            customerArrived = true)) }
        val order = load().orders.first { it.id == draft.orderId }
        return order.copy(handoverFailures = order.handoverFailures + HandoverFailure(draft.id, reason, draft.note.trim(),
            ctx.access.employee.id, ctx.access.employee.name, parseInstantMillis(incident.occurredAt)))
    }
}

private fun OverdueOrderDto.toReservation(storeKey: Int, batch: SaleBatch?): BoxReservation {
    val failures = if (customerArrivedIncident) incidents.map {
        HandoverFailure(it.id, HandoverFailureReason.OTHER, it.reason.take(500), it.actorId.ifBlank { "store" }, "Cửa hàng", parseInstantMillis(it.occurredAt))
    } else emptyList()
    val order = StoreOpsMapping.storeOrder(orderId, orderCode, status, quantity, pickupStartsAt, pickupEndsAt, money, storeKey, batch, failures)
    val receipt = noShowCase ?: return order
    return order.copy(noShow = NoShowReceipt(receipt.id, boxes.map { it.boxId }.distinct(), receipt.evidence.take(500), receipt.verifiedById, "Cửa hàng", parseInstantMillis(receipt.verifiedAt)))
}

/** T7.4 no-show: overdue orders; confirmation carries the draft request id as Idempotency-Key. */
internal class RemoteStaffNoShowRepository(private val api: StoreOpsApi, private val context: RemoteStoreContext,
    private val clock: () -> Long = System::currentTimeMillis) : StaffNoShowRepository {
    override suspend fun load(): HandoverWorkspace = coroutineScope {
        val ctx = context.current()
        val overdue = async { apiCall { api.overdue(ctx.storeId) } }
        val byBatch = api.storeBatches(ctx.storeId).associateBy { it.id }
        val list = overdue.await()
        val details = api.boxDetails(ctx.storeId, list.flatMap { o -> o.boxes.map { it.boxId } })
        HandoverWorkspace(ctx.access, list.map { o ->
            val batch = o.boxes.firstNotNullOfOrNull { details[it.boxId]?.box?.batchId }?.let(byBatch::get)
            o.toReservation(ctx.storeKey, batch)
        }, details.values.map { it.toPackedBox(ctx.storeKey, it.box.batchId?.let(byBatch::get)) })
    }

    override suspend fun confirm(draft: NoShowDraft): BoxReservation {
        val ctx = context.current()
        val order = load().orders.firstOrNull { it.id == draft.orderId } ?: throw NoShowException(setOf(NoShowIssue.ORDER))
        val case = apiCall { api.noShow(ctx.storeId, draft.orderId, draft.requestId, NoShowConfirmDto(draft.storeReady,
            draft.customerAbsent && draft.storeReady, draft.note.trim().ifBlank { "Khách không đến nhận trong khung giờ" })) }
        val at = maxOf(parseInstantMillis(case.verifiedAt), order.pickup.endMillis)
        return order.copy(serverStatus = "NO_SHOW", noShow = NoShowReceipt(draft.requestId, draft.boxIds, draft.note.trim(),
            ctx.access.employee.id, ctx.access.employee.name, at))
    }
}

/** T7.4/T7.5 box condition: re-check of no-show boxes, or marking a box unfit (blocks it, may cancel its order). */
internal class RemoteStaffBoxConditionRepository(private val api: StoreOpsApi, private val context: RemoteStoreContext,
    private val clock: () -> Long = System::currentTimeMillis) : StaffBoxConditionRepository {
    override suspend fun load(): BoxConditionWorkspace = coroutineScope {
        val ctx = context.current()
        val awaiting = async { apiCall { api.awaiting(ctx.storeId) } }
        val batches = api.storeBatches(ctx.storeId)
        val byBatch = batches.associateBy { it.id }
        val open = batches.filter { it.control != BatchControl.ENDED }.map { b -> async { apiCall { api.boxes(ctx.storeId, b.id) } } }.awaitAll().flatten()
        val waiting = awaiting.await()
        val details = api.boxDetails(ctx.storeId, open.filter { it.status in setOf("AVAILABLE", "RESERVED", "ALLOCATED") }.map { it.id } + waiting.map { it.box.id })
        val marks = waiting.associate { it.box.id to PackedBoxNoShow(it.sourceOrderId, it.sourceOrderCode, it.noShowCaseId,
            parseInstantMillisOrNull(it.noShowVerifiedAt) ?: 0) }
        BoxConditionWorkspace(ctx.access, details.values.map { it.toPackedBox(ctx.storeKey, it.box.batchId?.let(byBatch::get), marks[it.box.id]) })
    }

    override suspend fun inspect(draft: BoxInspectionDraft): PackedBox {
        val ctx = context.current()
        val box = load().boxes.firstOrNull { it.id == draft.boxId } ?: throw InspectionException(setOf(InspectionIssue.BOX))
        val notes = listOfNotNull(draft.reason?.name, draft.note.trim().ifBlank { null }).joinToString(": ").ifBlank { null }
        when {
            box.needsNoShowInspection() -> apiCall { api.recheck(ctx.storeId, box.id, RecheckDto(
                if (draft.result == InspectionResult.PASSED) "PASSED" else "FAILED", formatInstant(box.expiresAt), notes)) }
            draft.result == InspectionResult.REJECTED -> apiCall { api.unfit(ctx.storeId, box.id, draft.id,
                UnfitDto(draft.reason?.name ?: InspectionReason.OTHER.name, draft.note.trim().ifBlank { null })) }
            else -> Unit // a routine "passed" check has no server record; it is kept on the box view only
        }
        return box.inspect(ctx.access, draft.copy(noShowRequestId = draft.noShowRequestId ?: box.noShow?.requestId), clock())
    }
}
