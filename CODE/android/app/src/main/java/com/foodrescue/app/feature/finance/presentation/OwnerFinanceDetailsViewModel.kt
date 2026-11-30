package com.foodrescue.app.feature.finance.presentation

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.feature.finance.domain.*
import kotlinx.coroutines.*

internal data class OwnerFinanceDetailsState(val index: OwnerFinanceIndex? = null, val ledger: OrderLedger? = null,
    val settlement: OwnerSettlementDetail? = null, val history: List<OwnerHistoryEvent>? = null,
    val loading: Boolean = false, val error: String? = null)
internal class OwnerFinanceDetailsViewModel(private val repository: OwnerFinanceDetailsRepository) : ViewModel() {
    var state by mutableStateOf(OwnerFinanceDetailsState()); private set
    private var work: Job? = null
    private var generation = 0
    fun refresh() = load({ repository.index() }) { state = state.copy(index = it) }
    fun ledger(id: String) = load({ repository.ledger(id) }) { state = state.copy(ledger = it) }
    fun settlement(id: String) = load({ repository.settlement(id) }) { state = state.copy(settlement = it, ledger = null) }
    fun history() = load({ repository.history() }) { state = state.copy(history = it) }
    private fun <T> load(fetch: suspend () -> T, apply: (T) -> Unit) {
        work?.cancel()
        val request = ++generation
        state = state.copy(loading = true, error = null)
        work = viewModelScope.launch {
            try { val result = fetch(); ensureActive(); if (request == generation) apply(result) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { if (request == generation) state = state.copy(error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa tải được dữ liệu. Vui lòng thử lại.") }
            finally { if (request == generation) state = state.copy(loading = false) }
        }
    }
    fun back() {
        generation++; work?.cancel()
        state = if (state.ledger != null) state.copy(ledger = null, loading = false, error = null) else state.copy(settlement = null, loading = false, error = null)
    }
    fun clear() { generation++; work?.cancel(); state = OwnerFinanceDetailsState() }
}
