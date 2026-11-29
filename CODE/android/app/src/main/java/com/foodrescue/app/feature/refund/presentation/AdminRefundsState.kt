package com.foodrescue.app.feature.refund.presentation

import com.foodrescue.app.feature.refund.domain.*
import com.foodrescue.app.core.util.parseVietnamTimestamp
import com.foodrescue.app.feature.surprisebox.domain.boxSearchKey

internal enum class RefundFilter(val label: String) {
    ACTION("Cần xử lý"), PROCESSING("Đang xử lý"), COMPLETED("Đã hoàn"), REJECTED("Từ chối hủy"), ALL("Tất cả");
    fun matches(status: AdminRefundStatus) = when (this) {
        ACTION -> status == AdminRefundStatus.PENDING || status == AdminRefundStatus.FAILED
        PROCESSING -> status == AdminRefundStatus.PROCESSING
        COMPLETED -> status == AdminRefundStatus.COMPLETED
        REJECTED -> status == AdminRefundStatus.REJECTED
        ALL -> true
    }
}
internal data class AdminRefundsState(
    val cases: List<RefundCase> = emptyList(), val loading: Boolean = true, val busy: Boolean = false,
    val query: String = "", val filter: RefundFilter = RefundFilter.ACTION, val selectedKey: String? = null,
    val approve: Boolean? = null, val note: String = "", val attempted: Boolean = false,
    val confirming: Boolean = false, val error: String? = null, val notice: String? = null,
    val transferAction: RefundTransferAction? = null, val bankTransactionId: String = "", val transferredAt: String = "",
    val evidenceUri: String? = null, val evidenceName: String? = null,
) {
    val selected: RefundCase? get() = cases.singleOrNull { it.key == selectedKey }
    fun count(filter: RefundFilter) = cases.count { filter.matches(it.status) }
    val actionableAmount: Long get() = cases.filter { RefundFilter.ACTION.matches(it.status) }.sumOf { it.amount }
    val visible: List<RefundCase> get() = cases.filter { filter.matches(it.status) &&
        listOf(it.id, it.sourceId, it.reference, it.server?.customerName.orEmpty(), it.order?.boxSnapshot?.store.orEmpty())
            .any { value -> value.boxSearchKey().contains(query.boxSearchKey()) } }
        .sortedWith(compareBy<RefundCase> { if (it.status == AdminRefundStatus.FAILED) 0 else 1 }
            .thenBy { if (it.status == AdminRefundStatus.COMPLETED || it.status == AdminRefundStatus.REJECTED)
                -(it.transaction?.updatedAtMillis ?: 0) else it.requestedAtMillis })
    val noteError: String? get() = if (attempted && !validRefundNote(note)) "Nhập lý do từ 10 đến 500 ký tự hợp lệ." else null

    val transferredAtMillis: Long? get() = parseVietnamTimestamp(transferredAt)
    private val confirmingTransfer: Boolean get() = transferAction == RefundTransferAction.CONFIRM
    val bankTransactionError: String? get() = if (attempted && confirmingTransfer && !validBankTransactionId(bankTransactionId))
        "Mã giao dịch gồm 4–64 ký tự: chữ, số, dấu chấm, gạch dưới hoặc gạch ngang." else null
    val transferTimeError: String? get() = if (attempted && confirmingTransfer &&
        transferredAtMillis.let { it == null || it > System.currentTimeMillis() + 5 * 60_000 })
        "Nhập thời điểm chuyển dạng HH:mm dd/MM/yyyy, không ở tương lai." else null
    val evidenceError: String? get() = if (attempted && confirmingTransfer && evidenceUri == null)
        "Đính kèm ảnh hoặc PDF chứng từ chuyển khoản." else null
    val transferNoteError: String? get() = if (!attempted) null else when (transferAction) {
        RefundTransferAction.FAIL -> if (validRefundNote(note)) null else "Nhập lý do từ 10 đến 500 ký tự hợp lệ."
        else -> if (note.length <= 500 && note.none { it.isISOControl() && it != '\n' }) null else "Ghi chú tối đa 500 ký tự."
    }
    val transferValid: Boolean get() = copy(attempted = true).let { checked -> checked.transferAction != null &&
        listOf(checked.bankTransactionError, checked.transferTimeError, checked.evidenceError, checked.transferNoteError).all { it == null } }
}
