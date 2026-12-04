package com.foodrescue.app.feature.order.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.foodrescue.app.feature.discovery.domain.CatalogRepository
import com.foodrescue.app.feature.order.domain.*
import com.foodrescue.app.feature.payment.domain.*
import com.foodrescue.app.feature.refund.domain.*
import com.foodrescue.app.feature.surprisebox.domain.CatalogBox
import com.foodrescue.app.feature.finance.domain.*
import java.util.UUID
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import java.net.URLDecoder
import java.net.URLEncoder

internal data class BookingUiState(
    val catalog: List<CatalogBox>,
    val nowMillis: Long,
    val draft: BookingDraft? = null,
    val reservations: List<BoxReservation> = emptyList(),
    val issue: BookingIssue? = null,
    val orderFilter: OrderFilter = OrderFilter.ALL,
    val cancellationDraft: CancellationDraft? = null,
    val cancellationIssue: CancellationIssue? = null,
    val dataError: String? = null,
    val financialTerms: FinancialTerms = FinancialTerms(),
    /** Remote: server answer for the order on the cancel page (immediate / reviewed request / blocked). */
    val cancellationOutlook: CancellationOutlook? = null,
    val cancellationLoading: Boolean = false,
    val cancellationError: String? = null,
    val preview: BookingPreview? = null, val previewLoading: Boolean = false, val previewError: String? = null,
) {
    val visibleOrders: List<BoxReservation> get() = orderFilter.select(reservations, nowMillis)
    val box: CatalogBox? get() = catalog.firstOrNull { it.id == draft?.boxId }
    val available: Int get() = draft?.let { draft ->
        box?.let { availableQuantity(it, draft.pickup, reservations, nowMillis) }
    } ?: 0
    val total: Long get() = bookingTotal(box?.price ?: 0, draft?.quantity ?: 0)
    val canConfirm: Boolean get() = !previewLoading && previewError == null && dataError == null && draft?.let { bookingIssue(it, box, reservations, nowMillis) == null } == true
    fun activeFor(boxId: Int) = reservations.firstOrNull { it.boxId == boxId && it.isActive(nowMillis) }
}

/** Local UI state only; a future server adapter owns authoritative reservations. */
internal class BookingViewModel(
    private val saved: SavedStateHandle,
    private val catalog: CatalogRepository,
    private val payments: PaymentRepository,
    private val history: OrderHistoryStore? = null,
    private val refunds: RefundRepository = RefundRepository { RefundResult.UNAVAILABLE },
    private val policies: FinancialTermsSource = FinancialTermsSource { FinancialTerms() },
    /** Remote mode: the server owns holds, payment and cancellation; this VM only mirrors it. */
    private val remote: CustomerOrderGateway? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    /** Route to open once an async server action finished ("reservation:<id>", "payment:<id>", "refund:<id>"). */
    var pendingOpen by mutableStateOf<String?>(null)
        private set
    /** Message from the last server action (conflict, network, …). */
    var notice by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private val checking = mutableSetOf<String>()
    private val inFlight = mutableSetOf<String>()
    private var lastSync = 0L
    /** True when the server owns orders (remote API); the cancel page then asks the server how to cancel. */
    val remoteOrders: Boolean get() = remote != null
    // Only recently placed holds or a pending payment explicitly opened on this device may celebrate.
    private fun trackCheckout(id: String) {
        val pending = saved.get<ArrayList<String>>("checkout.awaitingConfirmation").orEmpty()
        saved["checkout.awaitingConfirmation"] = ArrayList((pending.filterNot { it == id } + id).takeLast(32))
    }

    fun consumeCelebration(order: BoxReservation): Boolean {
        if (order.serverStatus != "CONFIRMED") return false
        val pending = saved.get<ArrayList<String>>("checkout.awaitingConfirmation") ?: return false
        if (order.id !in pending) return false
        saved["checkout.awaitingConfirmation"] = ArrayList(pending.filterNot { it == order.id })
        return true
    }

    fun consumePendingOpen() { pendingOpen = null }
    fun dismissNotice() { notice = null }

    private var initialError: String? = null
    var state by mutableStateOf(BookingUiState(
        catalog = try { catalog.getBoxes() } catch (_: Exception) { initialError = READ_ERROR; emptyList() },
        nowMillis = clock(),
        draft = saved.get<ArrayList<String>>(DRAFT)?.let(::restoreDraft),
        reservations = try { initialReservations() } catch (_: Exception) { initialError = READ_ERROR; emptyList() },
        orderFilter = saved.get<String>(FILTER)?.let { runCatching { OrderFilter.valueOf(it) }.getOrNull() } ?: OrderFilter.ALL,
        cancellationDraft = saved.get<ArrayList<String>>(CANCEL_DRAFT)?.let { parts -> runCatching {
            require(parts.size >= 3)
            CancellationDraft(parts[0], parts[1].takeIf(String::isNotBlank)?.let(CancellationReason::valueOf), parts[2], parts.drop(3))
        }.getOrNull() },
        dataError = initialError,
    ))
        private set

    fun prepare(boxId: Int, reset: Boolean = false): String? {
        if (!refreshCatalog()) return null
        state.activeFor(boxId)?.let { return it.id }
        val box = state.catalog.firstOrNull { it.id == boxId }
        if (box == null) {
            update(state.copy(draft = null, issue = BookingIssue.BOX_UNAVAILABLE))
            return null
        }
        val previous = state.draft?.takeIf { draft ->
            !reset && draft.boxId == boxId && state.reservations.none { it.boxId == boxId && it.pickup == draft.pickup }
        }
        update(state.copy(draft = previous ?: BookingDraft(boxId, 1, pickupWindowFor(box, state.nowMillis)), issue = null, preview = null, previewError = null))
        return null
    }

    private var previewGeneration = 0
    fun loadPreview() {
        val remote = remote ?: return
        val draft = state.draft ?: return
        val box = state.box ?: return
        val generation = ++previewGeneration
        state = state.copy(preview = null, previewLoading = true, previewError = null)
        viewModelScope.launch {
            try {
                val preview = remote.preview(box, draft.quantity)
                if (generation != previewGeneration || state.draft?.boxId != draft.boxId || state.draft?.quantity != draft.quantity) return@launch
                if (preview != null) {
                    val changed = preview.terms.version != state.financialTerms.version || preview.unitPrice != box.price || preview.pickup != draft.pickup
                    update(state.copy(preview = preview, financialTerms = preview.terms,
                        catalog = state.catalog.map { if (it.id == box.id) it.copy(price = preview.unitPrice, minimumValue = preview.minimumValue,
                            remaining = preview.available, allergens = preview.safetyWarnings) else it },
                        draft = state.draft?.copy(pickup = preview.pickup, accepted = if (changed) false else state.draft?.accepted == true)))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (generation == previewGeneration) state = state.copy(previewError = "Chưa kiểm tra được giá và điều kiện đặt hộp. Vui lòng thử lại.") }
            finally { if (generation == previewGeneration) state = state.copy(previewLoading = false) }
        }
    }
    fun changeQuantity(delta: Int) {
        if (!refreshCatalog()) return
        val draft = state.draft ?: return
        val quantity = (draft.quantity + delta.coerceIn(-1, 1)).coerceIn(1, state.available.coerceAtLeast(1))
        update(state.copy(draft = draft.copy(quantity = quantity), issue = null))
    }

    fun acceptPolicy(value: Boolean) {
        val draft = state.draft ?: return
        update(state.copy(draft = draft.copy(accepted = value), issue = null))
    }

    fun chooseNextPickup() {
        val boxId = state.draft?.boxId ?: return
        prepare(boxId, reset = true)
    }

    fun confirm(): String? {
        if (remote != null) { remoteConfirm(remote); return null }
        if (!refreshCatalog()) return null
        val draft = state.draft ?: return null
        state.activeFor(draft.boxId)?.let { return it.id }
        val issue = bookingIssue(draft, state.box, state.reservations, state.nowMillis)
        if (issue != null) {
            update(state.copy(issue = issue))
            return null
        }
        val reservation = BoxReservation(
            UUID.randomUUID().toString(), draft.boxId, draft.quantity, draft.pickup,
            state.nowMillis, holdDeadline(state.nowMillis, draft.pickup),
            unitPrice = requireNotNull(state.box).price, boxSnapshot = state.box?.takeIf { it.batchId != null },
            financialTerms = state.financialTerms,
        )
        val reserved = try { history?.reserve(reservation) != false } catch (_: Exception) {
            state = state.copy(dataError = WRITE_ERROR)
            return null
        }
        if (!reserved) {
            refreshCatalog()
            update(state.copy(issue = BookingIssue.QUANTITY))
            return null
        }
        return reservation.id.takeIf { update(state.copy(reservations = listOf(reservation) + state.reservations, issue = null)) }
    }

    fun release(id: String) {
        if (remote != null) { remoteAction(id) { remote.cancel(id, "Khách hủy giữ hộp trước khi thanh toán", java.util.UUID.randomUUID().toString()) }; return }
        refreshTime()
        if (state.dataError != null) return
        val reservation = state.reservations.firstOrNull { it.id == id } ?: return
        if (!reservation.isActive(state.nowMillis) || reservation.payment?.status == PaymentStatus.PROCESSING) return
        update(state.copy(
            reservations = state.reservations.map { if (it.id == id) it.copy(cancelledAtMillis = state.nowMillis) else it },
            draft = state.draft?.takeUnless { it.boxId == reservation.boxId },
            issue = null, nowMillis = clock(),
        ))
    }

    fun openPayment(id: String): Boolean {
        if (remote != null) {
            val order = state.reservations.firstOrNull { it.id == id } ?: return false
            if (order.serverStatus == "PENDING_PAYMENT") trackCheckout(order.id)
            if (order.payment?.linkCheck != null) {
                remoteAction(id, open = "payment:$id") { remote.refresh(id) }
                return false
            }
            if (order.payment?.status == PaymentStatus.SUCCEEDED || order.payment?.qrPayload != null || order.payment?.checkoutUrl != null) return true
            remoteAction(id, open = "payment:$id") { remote.requestPayment(id) }
            return false
        }
        refreshTime()
        if (state.dataError != null) return false
        val reservation = state.reservations.firstOrNull { it.id == id } ?: return false
        if (reservation.cancelledAtMillis != null) return false
        if (reservation.payment != null) return true
        if (reservation.total <= 0) return false
        return replace(reservation.copy(payment = QrPayment(
            reservation.reference, reservation.total,
            if (reservation.isActive(state.nowMillis)) PaymentStatus.READY else PaymentStatus.EXPIRED,
            state.nowMillis,
        )))
    }

    fun checkPayment(id: String) {
        if (remote != null) {
            val payment = state.reservations.firstOrNull { it.id == id }?.payment
            if (payment?.linkCheck == LinkCheck.UNDER_REVIEW || payment?.linkCheck == LinkCheck.VERIFYING_PAYMENT) {
                remoteAction(id) { remote.refresh(id) }
                return
            }
            if (payment?.linkCheck != null || payment?.status == PaymentStatus.FAILED) {
                remoteAction(id) { remote.requestPayment(id) }
                return
            }
            checking += id
            state.reservations.firstOrNull { it.id == id }?.let { order -> order.payment?.let { mirror(order.copy(payment = it.copy(status = PaymentStatus.PROCESSING))) } }
            poll(remote, id); return
        }
        refreshTime()
        if (state.dataError != null) return
        val reservation = state.reservations.firstOrNull { it.id == id } ?: return
        val payment = reservation.payment ?: return
        if (!reservation.isActive(state.nowMillis) || payment.status !in listOf(PaymentStatus.READY, PaymentStatus.FAILED)) return
        replace(reservation.copy(payment = payment.copy(status = PaymentStatus.PROCESSING, updatedAtMillis = state.nowMillis)))
    }

    fun prepareCancellation(id: String) {
        refreshTime()
        update(state.copy(cancellationDraft = state.cancellationDraft?.takeIf { it.orderId == id } ?: CancellationDraft(id),
            cancellationIssue = null))
    }

    fun chooseCancellationReason(reason: CancellationReason?) {
        val draft = state.cancellationDraft ?: return
        update(state.copy(cancellationDraft = draft.copy(reason = reason), cancellationIssue = null))
    }

    fun changeCancellationNote(note: String) {
        val draft = state.cancellationDraft ?: return
        update(state.copy(cancellationDraft = draft.copy(note = note.take(500)), cancellationIssue = null))
    }

    fun cancelPaidOrder(id: String): Boolean {
        if (remote != null) {
            val draft = state.cancellationDraft?.takeIf { it.orderId == id }
            if (draft?.reason == null) { update(state.copy(cancellationIssue = CancellationIssue.REASON_REQUIRED)); return false }
            val reason = listOf(draft.reason.label, draft.note.trim()).filter(String::isNotBlank).joinToString(": ")
            val key = saved.get<String>(CANCEL_KEY) ?: java.util.UUID.randomUUID().toString().also { saved[CANCEL_KEY] = it }
            remoteAction(id, open = "refund:$id", after = { saved.remove<String>(CANCEL_KEY); update(state.copy(cancellationDraft = null, cancellationIssue = null)) }) {
                remote.cancel(id, reason, key)
            }
            return false
        }
        restoreHistory()
        if (state.dataError != null) return false
        val order = state.reservations.firstOrNull { it.id == id }
        val draft = state.cancellationDraft?.takeIf { it.orderId == id }
        val quote = order?.let { cancellationQuote(it, state.nowMillis) }
        val issue = when {
            order == null -> CancellationIssue.ORDER_UNAVAILABLE
            quote?.issue != null -> quote.issue
            draft?.reason == null -> CancellationIssue.REASON_REQUIRED
            draft.note.length > 500 -> CancellationIssue.NOTE_TOO_LONG
            else -> null
        }
        if (issue != null) {
            update(state.copy(cancellationIssue = issue))
            return false
        }
        val cancelled = requireNotNull(order).copy(cancelledAtMillis = state.nowMillis,
            cancellationReason = requireNotNull(draft).reason, cancellationNote = draft.note.trim(),
            refund = requireNotNull(quote).amount.takeIf { it > 0 }?.let {
                OrderRefund(it, RefundStatus.PROCESSING, state.nowMillis, state.nowMillis) })
        val stored = update(state.copy(reservations = state.reservations.map { if (it.id == id) cancelled else it },
            cancellationDraft = null, cancellationIssue = null))
        return stored && state.reservations.any { it.id == id && it.cancelledAtMillis != null }
    }

    fun retryRefund(id: String) {
        if (remote != null) { poll(remote, id); return }
        refreshTime()
        if (state.dataError != null) return
        val order = state.reservations.firstOrNull { it.id == id } ?: return
        val refund = order.refund ?: return
        if (refund.status != RefundStatus.FAILED) return
        replace(order.copy(refund = refund.copy(status = RefundStatus.PROCESSING, updatedAtMillis = state.nowMillis)))
    }

    fun refreshTime() {
        if (remote != null) {
            val now = clock(); state = state.copy(nowMillis = now)
            if (now - lastPoll >= POLL_MILLIS) {
                lastPoll = now
                state.reservations.filter { it.id in checking || (it.serverStatus == "PENDING_PAYMENT" && it.payment != null) ||
                    it.refund?.status == RefundStatus.PROCESSING }.forEach { poll(remote, it.id) }
            }
            return
        }
        if (state.dataError != null) return
        val now = clock()
        val reservations = state.reservations.map { reservation ->
            if (reservation.cancelledAtMillis != null) return@map reservation
            val payment = reservation.payment ?: return@map reservation
            val status = when {
                reservation.isPaid -> PaymentStatus.SUCCEEDED
                now >= reservation.expiresAtMillis -> PaymentStatus.EXPIRED
                payment.status == PaymentStatus.PROCESSING && now - payment.updatedAtMillis >= 2_000 ->
                    when (payments.check(payment)) {
                        PaymentResult.CONFIRMED -> PaymentStatus.SUCCEEDED
                        PaymentResult.UNAVAILABLE -> PaymentStatus.FAILED
                    }
                else -> payment.status
            }
            if (status == payment.status) reservation
            else reservation.copy(payment = payment.copy(status = status, updatedAtMillis = now))
        }.map { order ->
            val refund = order.refund ?: return@map order
            if (refund.status != RefundStatus.PROCESSING || now - refund.updatedAtMillis < 2_000) return@map order
            val status = when (refunds.check(refund)) {
                RefundResult.COMPLETED -> RefundStatus.COMPLETED
                RefundResult.UNAVAILABLE -> RefundStatus.FAILED
            }
            order.copy(refund = refund.copy(status = status, updatedAtMillis = now))
        }
        val next = state.copy(nowMillis = now, reservations = reservations)
        if (reservations == state.reservations) state = next else update(next)
    }

    private fun replace(reservation: BoxReservation): Boolean =
        update(state.copy(reservations = state.reservations.map { if (it.id == reservation.id) reservation else it }))

    private fun refreshCatalog(): Boolean {
        if (state.dataError != null) return false
        return try {
            val now = clock()
            val preview = state.preview?.takeIf { it.boxId == state.draft?.boxId && it.quantity == state.draft?.quantity }
            val terms = preview?.terms ?: policies.at(now)
            val boxes = catalog.getBoxes().map { box -> if (preview != null && box.id == preview.boxId)
                box.copy(price = preview.unitPrice, minimumValue = preview.minimumValue, remaining = preview.available, allergens = preview.safetyWarnings) else box }
            state = state.copy(catalog = boxes, nowMillis = now, financialTerms = terms,
                draft = if (terms != state.financialTerms) state.draft?.copy(accepted = false) else state.draft)
            true
        }
        catch (_: Exception) { state = state.copy(dataError = READ_ERROR); false }
    }

    fun selectFilter(filter: OrderFilter) {
        state = state.copy(orderFilter = filter)
        saved[FILTER] = filter.name
    }

    fun restoreHistory() {
        if (remote != null) {
            val now = clock()
            if (now - lastSync < SYNC_MILLIS && state.reservations.isNotEmpty() || ORDERS in inFlight) return
            lastSync = now; inFlight += ORDERS
            viewModelScope.launch {
                try {
                    val orders = remote.orders()
                    state = state.copy(reservations = orders.map { order -> keepChecking(order) }, catalog = catalog.getBoxes(), dataError = null)
                } catch (cancelled: CancellationException) { throw cancelled
                } catch (failure: Exception) {
                    if (state.reservations.isEmpty()) state = state.copy(dataError = failure.apiErrorOrNull()?.userMessage() ?: READ_ERROR)
                    else notice = failure.apiErrorOrNull()?.userMessage()
                } finally { inFlight -= ORDERS }
            }
            return
        }
        try {
            val boxes = catalog.getBoxes()
            val orders = history?.load() ?: state.reservations
            state = state.copy(catalog = boxes, reservations = orders, dataError = null)
        } catch (_: Exception) { state = state.copy(dataError = READ_ERROR); return }
        refreshTime()
    }

    private fun initialReservations(): List<BoxReservation> {
        val stored = history?.load().orEmpty()
        if (stored.isNotEmpty()) return stored
        val restored = saved.get<ArrayList<String>>(HOLDS)
            ?.mapNotNull { restoreReservation(it, catalog.getBoxes()) }.orEmpty()
        if (restored.isNotEmpty()) history?.save(restored)
        return restored
    }

    private var lastPoll = 0L

    private fun remoteConfirm(remote: CustomerOrderGateway) {
        if (busy || state.previewLoading || state.previewError != null || !refreshCatalog()) return
        val draft = state.draft ?: return
        state.activeFor(draft.boxId)?.let { pendingOpen = "reservation:${it.id}"; return }
        val issue = bookingIssue(draft, state.box, state.reservations, state.nowMillis)
        if (issue != null) { update(state.copy(issue = issue)); return }
        val box = requireNotNull(state.box)
        // One key per booking intent: a retry after a timeout replays the same request instead of booking twice.
        val key = saved.get<String>(PLACE_KEY) ?: java.util.UUID.randomUUID().toString().also { saved[PLACE_KEY] = it }
        busy = true; notice = null
        viewModelScope.launch {
            try {
                val order = remote.place(box, draft.quantity, state.financialTerms.version, key)
                trackCheckout(order.id)
                saved.remove<String>(PLACE_KEY)
                update(state.copy(reservations = listOf(order) + state.reservations.filterNot { it.id == order.id }, draft = null, issue = null))
                pendingOpen = "reservation:${order.id}"
                launch { runCatching { catalog.refresh(force = true) }; state = state.copy(catalog = catalog.getBoxes()) }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                val error = failure.apiErrorOrNull()
                if (error !is ApiError.Network && error !is ApiError.Server) saved.remove<String>(PLACE_KEY)
                when {
                    error is ApiError.Conflict && error.code.contains("POLICY") -> {
                        runCatching { catalog.refresh(force = true) }
                        state = state.copy(preview = null)
                        refreshCatalog(); update(state.copy(draft = state.draft?.copy(accepted = false), issue = BookingIssue.POLICY_REQUIRED))
                        notice = "Chính sách đã thay đổi. Vui lòng đọc và xác nhận lại."
                    }
                    error is ApiError.Conflict -> {
                        runCatching { catalog.refresh(force = true) }
                        refreshCatalog(); update(state.copy(issue = BookingIssue.SOLD_OUT)); notice = error.userMessage()
                    }
                    error is ApiError.Network || error is ApiError.Server ->
                        notice = "Chưa rõ kết quả đặt hộp. Bấm xác nhận lại để kiểm tra (yêu cầu cũ được giữ nguyên, không đặt trùng)."
                    else -> notice = error?.userMessage() ?: WRITE_ERROR
                }
            } finally { busy = false }
        }
    }

    /** Remote: reads whether the order is cancellable now or needs a reviewed request (cancel page). */
    fun loadCancellation(id: String) {
        val remote = remote ?: return
        state = state.copy(cancellationLoading = true, cancellationError = null,
            cancellationOutlook = state.cancellationOutlook?.takeIf { it.orderId == id })
        viewModelScope.launch {
            state = try { state.copy(cancellationOutlook = remote.cancellationOutlook(id), cancellationLoading = false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { state.copy(cancellationLoading = false,
                cancellationError = failure.apiErrorOrNull()?.userMessage() ?: "Chưa kiểm tra được điều kiện hủy của đơn.") }
        }
    }

    /** Remote: sends the chosen reason (+ note) for administrator review; the order stays valid until a decision. */
    fun addCancellationEvidence(uris: List<String>) {
        if (busy) return
        val draft = state.cancellationDraft ?: return
        update(state.copy(cancellationDraft = draft.copy(evidenceUris = (draft.evidenceUris + uris).distinct().take(5))))
    }
    fun removeCancellationEvidence(uri: String) {
        if (busy) return
        val draft = state.cancellationDraft ?: return
        update(state.copy(cancellationDraft = draft.copy(evidenceUris = draft.evidenceUris - uri)))
    }
    fun requestCancellationReview(id: String) {
        val remote = remote ?: return
        val draft = state.cancellationDraft?.takeIf { it.orderId == id }
        if (draft?.reason == null) { update(state.copy(cancellationIssue = CancellationIssue.REASON_REQUIRED)); return }
        val reason = listOf(draft.reason.label, draft.note.trim()).filter(String::isNotBlank).joinToString(": ")
        val key = saved.get<String>(REVIEW_KEY) ?: UUID.randomUUID().toString().also { saved[REVIEW_KEY] = it }
        reviewAction(id, "Đã gửi yêu cầu hủy. Quản trị viên sẽ xem xét và thông báo kết quả.", clearDraft = true) {
            remote.requestCancellationWithEvidence(id, reason, key, draft.evidenceUris).also { saved.remove<String>(REVIEW_KEY) }
        }
    }

    /** Remote: answers the administrator's request for more information with the note typed on the page. */
    fun supplementCancellation(id: String) {
        val remote = remote ?: return
        val request = state.cancellationOutlook?.takeIf { it.orderId == id }?.open ?: return
        val note = state.cancellationDraft?.takeIf { it.orderId == id }?.note?.trim().orEmpty()
        if (!validCancellationRequestReason(note)) { notice = "Vui lòng nhập thông tin bổ sung (ít nhất 10 ký tự)."; return }
        reviewAction(id, "Đã gửi thông tin bổ sung cho yêu cầu hủy.", clearDraft = true) {
            remote.supplementCancellationWithEvidence(id, request.id, note, state.cancellationDraft?.evidenceUris.orEmpty())
        }
    }

    /** Remote: withdraws the open request; the order keeps its current status. */
    fun withdrawCancellation(id: String) {
        val remote = remote ?: return
        val request = state.cancellationOutlook?.takeIf { it.orderId == id }?.open ?: return
        reviewAction(id, "Đã rút yêu cầu hủy. Đơn hàng vẫn giữ nguyên.") { remote.withdrawCancellation(id, request.id) }
    }

    private fun reviewAction(id: String, success: String, clearDraft: Boolean = false, block: suspend () -> CancellationOutlook) {
        if (busy) return
        busy = true; notice = null
        viewModelScope.launch {
            try {
                state = state.copy(cancellationOutlook = block(), cancellationError = null)
                if (clearDraft) update(state.copy(cancellationDraft = CancellationDraft(id), cancellationIssue = null))
                notice = success
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                val error = failure.apiErrorOrNull()
                if (error !is ApiError.Network && error !is ApiError.Server) saved.remove<String>(REVIEW_KEY)
                notice = when {
                    error?.code == "IMMEDIATE_CANCELLATION_AVAILABLE" -> "Đơn vẫn có thể hủy ngay mà không cần xét duyệt."
                    error?.code == "INVALID_REQUEST_STATUS" || error?.code == "CONFLICT" -> "Yêu cầu hủy đã thay đổi trạng thái. Đã tải lại."
                    error is ApiError.Network || error is ApiError.Server -> "Chưa rõ kết quả. Bấm gửi lại để kiểm tra (không tạo yêu cầu trùng)."
                    error != null -> error.userMessage()
                    else -> WRITE_ERROR
                }
                runCatching { state = state.copy(cancellationOutlook = checkNotNull(remote).cancellationOutlook(id)) }
            } finally { busy = false }
            runCatching { mirror(checkNotNull(remote).refresh(id)) }
        }
    }

    /** Runs one server action for an order, mirrors the returned order and optionally opens a page afterwards. */
    private fun remoteAction(id: String, open: String? = null, after: () -> Unit = {}, block: suspend () -> BoxReservation) {
        if (busy) return
        busy = true; notice = null
        viewModelScope.launch {
            try { mirror(block()); after(); if (open != null) pendingOpen = open }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                val error = failure.apiErrorOrNull()
                notice = when {
                    error?.code == "CANCELLATION_REQUIRES_REVIEW" -> { loadCancellation(id)
                        "Đã tới giờ nhận hộp nên không thể hủy ngay. Hãy gửi yêu cầu hủy bên dưới để được xét duyệt." }
                    error != null -> error.userMessage()
                    else -> WRITE_ERROR
                }
                runCatching { mirror(checkNotNull(remote).refresh(id)) }
            } finally { busy = false }
        }
    }

    private fun poll(remote: CustomerOrderGateway, id: String) {
        if (id in inFlight) return
        inFlight += id
        viewModelScope.launch {
            try { mirror(keepChecking(remote.refresh(id))) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* keep showing "đang xác minh"; never assume success */ }
            finally { inFlight -= id }
        }
    }

    /** After "Kiểm tra thanh toán" the order stays "đang xác nhận" until the server confirms or the hold ends. */
    private fun keepChecking(order: BoxReservation): BoxReservation {
        val payment = order.payment
        if (order.id !in checking || payment == null) return order
        if (order.serverStatus != "PENDING_PAYMENT" || payment.status != PaymentStatus.READY) { checking -= order.id; return order }
        return order.copy(payment = payment.copy(status = PaymentStatus.PROCESSING))
    }

    private fun mirror(order: BoxReservation) {
        state = state.copy(reservations = if (state.reservations.any { it.id == order.id })
            state.reservations.map { if (it.id == order.id) order else it } else listOf(order) + state.reservations)
    }

    fun clear() {
        saved.remove<ArrayList<String>>("checkout.awaitingConfirmation")
        saved.remove<ArrayList<String>>(DRAFT)
        saved.remove<ArrayList<String>>(HOLDS)
        saved.remove<String>(FILTER)
        saved.remove<ArrayList<String>>(CANCEL_DRAFT)
        state = BookingUiState(state.catalog, clock())
    }

    private fun update(next: BookingUiState): Boolean {
        if (state.dataError != null) return false
        try {
            if (next.reservations != state.reservations) history?.save(next.reservations)
            state = if (next.reservations != state.reservations && history != null) next.copy(reservations = history.load()) else next
        } catch (_: Exception) { state = state.copy(dataError = WRITE_ERROR); return false }
        if (next.cancellationDraft == null) saved.remove<ArrayList<String>>(CANCEL_DRAFT)
        else saved[CANCEL_DRAFT] = next.cancellationDraft.let { arrayListOf(it.orderId, it.reason?.name.orEmpty(), it.note).apply { addAll(it.evidenceUris) } }
        if (next.draft == null) saved.remove<ArrayList<String>>(DRAFT)
        else saved[DRAFT] = next.draft.let {
            arrayListOf(it.boxId.toString(), it.quantity.toString(), it.pickup.startMillis.toString(),
                it.pickup.endMillis.toString(), it.accepted.toString())
        }
        // Dynamic orders restore only from durable history, which owns their immutable snapshots.
        saved[HOLDS] = ArrayList(state.reservations.filter { it.boxSnapshot?.batchId == null }.map {
            (listOf(it.id, it.boxId, it.quantity, it.pickup.startMillis, it.pickup.endMillis,
                it.createdAtMillis, it.expiresAtMillis, it.unitPrice) +
                (it.payment?.let { payment -> listOf(payment.reference, payment.amount, payment.status.name, payment.updatedAtMillis) }
                    ?: listOf("", "", "", "")) +
                listOf(it.cancelledAtMillis ?: "", it.collectedAtMillis ?: "", it.cancellationReason?.name.orEmpty(),
                    URLEncoder.encode(it.cancellationNote, "UTF-8")) +
                (it.refund?.let { refund -> listOf(refund.amount, refund.status.name, refund.requestedAtMillis, refund.updatedAtMillis) }
                    ?: listOf("", "", "", "")) +
                (it.financialTerms?.let { terms -> listOf(terms.version, terms.commissionBps, terms.cancellationMinutes,
                    terms.cancellationRefundBps, terms.noShowGraceMinutes, terms.noShowRefundBps) } ?: emptyList())).joinToString("|")
        })
        return true
    }

    private companion object {
        const val READ_ERROR = "Chưa đọc được dữ liệu đặt hộp. Vui lòng thử lại."
        const val WRITE_ERROR = "Chưa lưu được thay đổi. Vui lòng tải lại để kiểm tra trạng thái đơn."
        const val DRAFT = "booking.draft.v1"
        const val HOLDS = "booking.holds.v1"
        const val FILTER = "orders.filter.v1"
        const val CANCEL_DRAFT = "orders.cancellation.draft.v1"
        const val PLACE_KEY = "booking.idempotency.v1"
        const val CANCEL_KEY = "orders.cancel.idempotency.v1"
        const val REVIEW_KEY = "orders.cancel.review.idempotency.v1"
        const val ORDERS = "orders"
        const val SYNC_MILLIS = 15_000L
        const val POLL_MILLIS = 5_000L
        fun restoreDraft(parts: List<String>): BookingDraft? = runCatching {
            require(parts.size == 5 && parts[1].toInt() > 0)
            BookingDraft(parts[0].toInt(), parts[1].toInt(), PickupWindow(parts[2].toLong(), parts[3].toLong()), parts[4].toBooleanStrict())
        }.getOrNull()
        fun restoreReservation(row: String, boxes: List<CatalogBox>): BoxReservation? = runCatching {
            val parts = row.split('|')
            require(parts.size in listOf(7, 12, 14, 20, 26))
            require(parts[1].toInt() >= 0) // Negative IDs belong to durable, batch-backed orders.
            val price = if (parts.size == 7) boxes.firstOrNull { it.id == parts[1].toInt() }?.price ?: 0 else parts[7].toInt()
            val payment = if (parts.size >= 12 && parts[8].isNotBlank()) {
                QrPayment(parts[8], parts[9].toLong(), PaymentStatus.valueOf(parts[10]), parts[11].toLong())
            } else null
            BoxReservation(parts[0], parts[1].toInt(), parts[2].toInt(), PickupWindow(parts[3].toLong(), parts[4].toLong()),
                parts[5].toLong(), parts[6].toLong(), price, payment,
                parts.getOrNull(12)?.takeIf { it.isNotBlank() }?.toLong(),
                parts.getOrNull(13)?.takeIf { it.isNotBlank() }?.toLong(),
                parts.getOrNull(14)?.takeIf(String::isNotBlank)?.let(CancellationReason::valueOf),
                parts.getOrNull(15)?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty(),
                if (parts.size >= 20 && parts[16].isNotBlank()) OrderRefund(parts[16].toLong(),
                    RefundStatus.valueOf(parts[17]), parts[18].toLong(), parts[19].toLong()) else null,
                financialTerms = if (parts.size == 26) FinancialTerms(parts[20].toLong(), parts[21].toInt(), parts[22].toInt(),
                    parts[23].toInt(), parts[24].toInt(), parts[25].toInt()) else null)
        }.getOrNull()
    }
}
