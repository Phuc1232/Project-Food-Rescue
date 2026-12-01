package com.foodrescue.app.feature.finance.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.finance.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

private val ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

/** Lower bound of a preset period, in the business time zone (null = no bound). */
internal fun periodStart(days: Long?, monthStart: Boolean, now: Long): Long? = when {
    monthStart -> Instant.ofEpochMilli(now).atZone(ZONE).toLocalDate().withDayOfMonth(1).atStartOfDay(ZONE).toInstant().toEpochMilli()
    days != null -> now - days * 86_400_000L
    else -> null
}

internal data class FinanceStatisticsUiState(val period: StatsPeriod = StatsPeriod.DAYS_30, val storeId: String? = null,
    val stores: List<SettlementStoreOption> = emptyList(), val statistics: FinanceStatistics? = null,
    val loading: Boolean = false, val error: String? = null)

/** UC-79: defaults to the last 30 days for all stores. */
internal class FinanceStatisticsViewModel(private val repository: FinanceStatisticsRepository,
    private val clock: () -> Long = System::currentTimeMillis) : ViewModel() {
    var state by mutableStateOf(FinanceStatisticsUiState())
        private set
    private var work: Job? = null

    fun refresh() {
        work?.cancel()
        state = state.copy(loading = true, error = null)
        val period = state.period; val store = state.storeId
        work = viewModelScope.launch {
            try {
                val stores = if (state.stores.isEmpty()) runCatching { repository.stores() }.getOrDefault(emptyList()) else state.stores
                val stats = repository.statistics(store, periodStart(period.days, period == StatsPeriod.THIS_MONTH, clock()))
                state = state.copy(statistics = stats, stores = stores, loading = false)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                state = state.copy(loading = false, error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa tải được thống kê tài chính.")
            }
        }
    }
    fun period(value: StatsPeriod) { if (value != state.period) { state = state.copy(period = value); refresh() } }
    fun store(id: String?) { if (id != state.storeId) { state = state.copy(storeId = id); refresh() } }
    fun clear() { work?.cancel(); state = FinanceStatisticsUiState() }
}

internal data class AdminPaymentsUiState(val bucket: PaymentBucket = PaymentBucket.NEEDS_ACTION, val payments: List<AdminPayment> = emptyList(),
    val selectedId: String? = null, val orderCode: String = "", val note: String = "", val loading: Boolean = false,
    val busy: Boolean = false, val error: String? = null, val notice: String? = null, val loaded: Boolean = false,
    val detailLoading: Boolean = false, val money: PaymentOrderMoney? = null, val ledger: OrderLedger? = null,
    val linkReviews: List<PaymentLinkReview> = emptyList()) {
    val selected: AdminPayment? get() = payments.firstOrNull { it.id == selectedId }
    val canAssign: Boolean get() = !busy && !detailLoading && selected?.assignable == true && orderCode.trim().length in 1..64 && note.trim().length in 10..1000
}

/** BR-30: payments that need an administrator (no matching order / under review), assign or reconcile now. */
internal class AdminPaymentsViewModel(private val repository: AdminPaymentRepository) : ViewModel() {
    val supportsLedgerReconciliation: Boolean get() = repository.supportsLedgerReconciliation
    private var detailWork: Job? = null
    var state by mutableStateOf(AdminPaymentsUiState())
        private set
    private var work: Job? = null

    fun refresh() {
        if (state.busy) return
        work?.cancel()
        state = state.copy(loading = true, error = null)
        val bucket = state.bucket
        work = viewModelScope.launch {
            state = try {
                val payments = repository.list(bucket)
                val reviews = if (bucket in setOf(PaymentBucket.ALL, PaymentBucket.NEEDS_ACTION)) repository.linkReviews() else emptyList()
                state.copy(payments = payments, linkReviews = reviews, loading = false, loaded = true)
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { state.copy(loading = false, error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa tải được danh sách giao dịch.") }
        }
    }
    fun bucket(value: PaymentBucket) { if (value != state.bucket) { state = state.copy(bucket = value, selectedId = null); refresh() } }
    fun open(id: String) {
        if (state.busy) return
        detailWork?.cancel()
        state = state.copy(selectedId = id, orderCode = "", note = "", error = null, money = null, ledger = null, detailLoading = true)
        detailWork = viewModelScope.launch {
            try {
                val detail = repository.inspect(id)
                if (state.selectedId == id) state = state.copy(payments = state.payments.map { if (it.id == id) detail.payment else it }, money = detail.money, ledger = detail.ledger)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { if (state.selectedId == id) state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa tải được chi tiết giao dịch và sổ cái.") }
            finally { if (state.selectedId == id) state = state.copy(detailLoading = false) }
        }
    }
    fun back() { if (!state.busy) { detailWork?.cancel(); state = state.copy(selectedId = null, error = null, detailLoading = false, money = null, ledger = null) } }
    fun orderCode(value: String) { if (!state.busy) state = state.copy(orderCode = value.take(64)) }
    fun note(value: String) { if (!state.busy) state = state.copy(note = value.take(1000)) }
    fun consumeNotice() { state = state.copy(notice = null) }

    fun assign() {
        val payment = state.selected ?: return
        if (!state.canAssign) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val updated = repository.assign(payment.id, state.orderCode, state.note)
                state = state.copy(payments = state.payments.map { if (it.id == updated.id) updated else it }, orderCode = "", note = "",
                    notice = "Đã gán giao dịch cho đơn ${updated.orderCode ?: state.orderCode.trim()}. Khoản tiền được chuyển sang hàng chờ hoàn tiền.")
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: PaymentAlreadyAssigned) {
                state = state.copy(error = "Giao dịch đã được gán hoặc không còn chờ kiểm tra. Danh sách đã được tải lại.")
            } catch (failure: Exception) {
                state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa gán được giao dịch. Kiểm tra mã đơn và thử lại.")
            } finally { state = state.copy(busy = false) }
            refresh()
        }
    }

    fun reconcile() {
        if (state.busy) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val r = repository.reconcile()
                state = state.copy(notice = "Đã kiểm tra ${r.checked} yêu cầu · ${r.expiredRequests} yêu cầu hết hạn · ${r.ordersReleased} đơn trả hộp về kho · ${r.missingWebhook} khoản thiếu thông báo thanh toán" +
                    (if (r.providerErrors > 0) " · ${r.providerErrors} lỗi từ payOS" else ""))
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa đối soát được với payOS.")
            } finally { state = state.copy(busy = false) }
            if (state.error == null) refresh()
        }
    }
    fun resolveForeignLink(id: String, note: String) {
        if (state.busy || note.trim().length !in 10..1000) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                repository.resolveForeignLink(id, note.trim())
                state = state.copy(notice = "Đã ghi nhận kết quả đối chiếu.")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { state = state.copy(error = e.apiErrorOrNull()?.userMessage() ?: "Chưa lưu được kết quả đối chiếu.") }
            finally { state = state.copy(busy = false) }
            if (state.error == null) refresh()
        }
    }

    fun reconcileLedger() {
        if (state.busy || !supportsLedgerReconciliation) return
        state = state.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                val result = repository.reconcileLedger()
                state = state.copy(notice = "Đã kiểm tra ${result.scanned} sự kiện · ghi ${result.created} bút toán · ${result.skipped} đã được ghi trước đó")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa đối chiếu được sổ cái.") }
            finally { state = state.copy(busy = false) }
            if (state.error == null) refresh()
        }
    }
    fun clear() { work?.cancel(); detailWork?.cancel(); state = AdminPaymentsUiState() }
}

internal data class StoreEntitlementsUiState(val status: EntitlementStatus = EntitlementStatus.ALL, val period: StatsPeriod = StatsPeriod.DAYS_30,
    val data: StoreEntitlements? = null, val loading: Boolean = false, val error: String? = null)

/** UC-48: the owner's entitlements, held amounts and reasons. */
internal class StoreEntitlementsViewModel(private val repository: StoreEntitlementRepository,
    private val clock: () -> Long = System::currentTimeMillis) : ViewModel() {
    var state by mutableStateOf(StoreEntitlementsUiState())
        private set
    private var work: Job? = null

    fun refresh() {
        work?.cancel()
        state = state.copy(loading = true, error = null)
        val status = state.status; val period = state.period
        work = viewModelScope.launch {
            state = try { state.copy(data = repository.load(status, periodStart(period.days, period == StatsPeriod.THIS_MONTH, clock())), loading = false) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { state.copy(loading = false, error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa tải được khoản cửa hàng được nhận.") }
        }
    }
    fun status(value: EntitlementStatus) { if (value != state.status) { state = state.copy(status = value); refresh() } }
    fun period(value: StatsPeriod) { if (value != state.period) { state = state.copy(period = value); refresh() } }
    fun clear() { work?.cancel(); state = StoreEntitlementsUiState() }
}
