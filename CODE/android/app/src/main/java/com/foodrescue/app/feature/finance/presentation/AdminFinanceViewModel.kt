package com.foodrescue.app.feature.finance.presentation

import androidx.compose.runtime.*
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.ApiException
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.core.util.vietnamTimestamp
import com.foodrescue.app.feature.finance.domain.*
import kotlinx.coroutines.*

internal class AdminFinanceViewModel(private val saved: SavedStateHandle,
    private val repository: AdminSettlementRepository, private val clock: () -> Long = System::currentTimeMillis) : ViewModel() {
    var state by mutableStateOf(AdminFinanceState(query = saved["finance.query"] ?: "",
        selectedKey = saved["finance.selected"], filter = SettlementStatus.entries.find { it.name == saved.get<String>("finance.filter") },
        canCreate = repository.canCreateDrafts))
        private set
    private var work: Job? = null
    private var generation = 0
    fun refresh() {
        if (state.busy || state.decision != null || state.draft != null) return
        run { val snapshot = repository.load(); currentCoroutineContext().ensureActive(); state = state.copy(snapshot = snapshot,
            selectedKey = state.selectedKey?.takeIf { key -> snapshot.settlements.any { it.key == key } }) }
    }
    fun search(value: String) { state = state.copy(query = value.take(100)); saved["finance.query"] = state.query }
    fun filter(value: SettlementStatus?) { state = state.copy(filter = value); saved["finance.filter"] = value?.name }
    fun open(key: String) {
        if (state.busy) return
        state = state.copy(selectedKey = key, error = null); saved["finance.selected"] = key; refresh()
    }
    fun back() {
        if (state.busy) return
        if (state.draft != null) state = state.copy(draft = null, error = null)
        else if (state.decision != null) state = state.copy(decision = null, confirming = false, attempted = false)
        else { state = state.copy(selectedKey = null, error = null); saved.remove<String>("finance.selected") }
    }
    fun prepare(action: SettlementAction) {
        if (state.busy || state.error != null || action !in state.selected?.actions.orEmpty()) return
        state = state.copy(decision = SettlementDecision(action), attempted = false, confirming = false,
            transferredAt = vietnamTimestamp(clock()), evidenceName = null)
    }
    fun transferredAt(value: String) { if (!state.busy) state = state.copy(transferredAt = value.take(20), confirming = false) }
    fun evidence(uri: String, name: String?) { if (!state.busy) state = state.copy(decision = state.decision?.copy(evidenceUri = uri),
        evidenceName = name ?: uri.substringAfterLast('/'), confirming = false) }
    fun reason(value: String) { if (!state.busy) state = state.copy(decision = state.decision?.copy(reason = value.take(500)), confirming = false) }
    fun reference(value: String) { if (!state.busy) state = state.copy(decision = state.decision?.copy(transferReference = value.take(80)), confirming = false) }
    fun review() { if (!state.busy) state = state.copy(attempted = true, confirming = state.decisionValid) }
    fun dismiss() { if (!state.busy) state = state.copy(confirming = false) }
    fun confirm() {
        val expected = state.selected ?: return
        val decision = state.decision?.let { if (state.needsEvidence) it.copy(transferredAtMillis = state.transferredAtMillis) else it } ?: return
        if (state.busy || !state.confirming || !state.decisionValid) return
        run {
            val updated = repository.decide(expected, decision)
            currentCoroutineContext().ensureActive()
            state = state.copy(decision = null, confirming = false, attempted = false,
                selectedKey = updated.key, snapshot = state.snapshot?.copy(settlements = state.snapshot!!.settlements.map {
                    if (it.key == expected.key) updated else it
                }), notice = "Đã lưu ${updated.record.status.label.lowercase()}")
            saved["finance.selected"] = updated.key
            // A committed receipt remains visible even if a subsequent refresh fails.
            val snapshot = repository.load(); currentCoroutineContext().ensureActive()
            state = state.copy(snapshot = snapshot)
        }
    }
    /** Server mode: pick a store and a period (default: the last 7 days, today included). */
    fun startDraft() {
        if (state.busy || !state.canCreate) return
        run {
            val stores = repository.draftStores(); currentCoroutineContext().ensureActive()
            val day = 86_400_000L; val now = clock()
            state = state.copy(draft = SettlementDraftForm(stores, state.selected?.serverStoreId ?: stores.singleOrNull()?.storeId,
                SettlementDraftForm.text(now - 6 * day), SettlementDraftForm.text(now)))
        }
    }
    fun draftStore(id: String) { if (!state.busy) state = state.copy(draft = state.draft?.copy(storeId = id)) }
    fun draftStart(value: String) { if (!state.busy) state = state.copy(draft = state.draft?.copy(start = value.take(10), attempted = false)) }
    fun draftEnd(value: String) { if (!state.busy) state = state.copy(draft = state.draft?.copy(end = value.take(10), attempted = false)) }
    fun submitDraft() {
        val form = state.draft ?: return
        if (state.busy) return
        if (!form.valid) { state = state.copy(draft = form.copy(attempted = true)); return }
        draft(checkNotNull(form.storeId), checkNotNull(form.window), "Đã lập bảng đối soát")
    }
    /** UC-42/UC-82: verify the store's current payout account version so payouts can be recorded. */
    fun verifyAccount(note: String) {
        val item = state.selected ?: return
        if (state.busy || item.unverifiedAccount == null) return
        run {
            val updated = repository.verifyPayoutAccount(item, note); currentCoroutineContext().ensureActive()
            val others = state.snapshot?.settlements.orEmpty().filterNot { it.key == updated.key }
            state = state.copy(notice = "Đã xác minh tài khoản nhận tiền. Có thể ghi nhận chi trả.",
                snapshot = (state.snapshot ?: AdminFinanceSnapshot()).copy(settlements = others + updated))
        }
    }
    /** Re-snapshot a DRAFT after the ledger changed (complaint closed, refund done…), then review it again. */
    fun rebuild() {
        val item = state.selected ?: return
        if (state.busy || !item.canRebuild) return
        draft(checkNotNull(item.serverStoreId), item.record.period, "Đã lập lại số liệu đối soát")
    }
    private fun draft(storeId: String, period: RevenueWindow, message: String) = run {
        val created = repository.createDraft(storeId, period); currentCoroutineContext().ensureActive()
        val others = state.snapshot?.settlements.orEmpty().filterNot { it.key == created.key }
        state = state.copy(draft = null, selectedKey = created.key, notice = message,
            snapshot = (state.snapshot ?: AdminFinanceSnapshot()).copy(settlements = others + created))
        saved["finance.selected"] = created.key
        val snapshot = repository.load(); currentCoroutineContext().ensureActive()
        state = state.copy(snapshot = snapshot)
    }
    private fun run(block: suspend () -> Unit) {
        val request = ++generation; state = state.copy(busy = true, error = null)
        work = viewModelScope.launch {
            try { block(); ensureActive() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: SettlementPeriodConflict) { if (request == generation) state = state.copy(
                error = "Kỳ này trùng hoặc nằm trước kỳ đã xác nhận của cửa hàng. Chọn ngày bắt đầu sau kỳ trước.") }
            catch (failure: ApiException) { if (request == generation) state = state.copy(confirming = false,
                error = failure.error.userMessage()) }
            catch (_: StaleFinanceData) { if (request == generation) state = state.copy(decision = null, confirming = false,
                error = "Dữ liệu đối soát đã thay đổi. Tải lại và kiểm tra trước khi xác nhận.") }
            catch (_: Exception) { if (request == generation) state = state.copy(confirming = false,
                error = "Chưa hoàn tất thao tác. Tải lại để kiểm tra trạng thái trước khi tiếp tục.") }
            finally { if (request == generation) state = state.copy(busy = false) }
        }
    }
    fun consumeNotice() { state = state.copy(notice = null) }
    fun clear() {
        generation++; work?.cancel(); work = null
        listOf("query", "selected", "filter").forEach { saved.remove<String>("finance.$it") }
        state = AdminFinanceState()
    }
}
