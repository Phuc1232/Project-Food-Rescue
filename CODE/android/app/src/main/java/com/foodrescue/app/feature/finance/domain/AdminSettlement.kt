package com.foodrescue.app.feature.finance.domain

import com.foodrescue.app.feature.store.domain.StorePayoutAccount

internal enum class SettlementAction { CONFIRM, START, COMPLETE, FAIL, VOID }
internal enum class SettlementIssue { STORE, BANK, ORDER_CHANGED, ADJUSTMENT, AMOUNT }
internal data class ManagedSettlement(val storeName: String, val record: RevenueSettlement,
    val payout: StorePayoutAccount?, val issues: Set<SettlementIssue> = emptySet(),
    /** Remote mode: server store id; payouts are recorded by hand (reference at START) and periods cannot be voided. */
    val serverStoreId: String? = null,
    /** Orders kept out of this period (open complaint, held no-show…) and problems that block confirmation. */
    val held: List<SettlementHold> = emptyList(), val blocking: List<SettlementHold> = emptyList(),
    /** Remote: the store's current payout account that an administrator has not verified yet (payouts are refused until then). */
    val unverifiedAccount: UnverifiedPayoutAccount? = null,
) {
    val key: String get() = "${record.storeId}:${record.id}"
    val manualPayout: Boolean get() = serverStoreId != null
    /** The action that needs the bank transfer reference. */
    val referenceAction: SettlementAction get() = if (manualPayout) SettlementAction.START else SettlementAction.COMPLETE
    val canRebuild: Boolean get() = manualPayout && record.status == SettlementStatus.PENDING
    fun needsEvidence(action: SettlementAction): Boolean = manualPayout && action == SettlementAction.COMPLETE
    val actions: List<SettlementAction> get() = allActions.filter { !manualPayout || it != SettlementAction.VOID }
    private val allActions: List<SettlementAction> get() = when (record.status) {
        SettlementStatus.PENDING -> if (issues.isEmpty()) listOf(SettlementAction.CONFIRM) else emptyList()
        SettlementStatus.READY, SettlementStatus.FAILED ->
            (if (issues.isEmpty()) listOf(SettlementAction.START) else emptyList()) + SettlementAction.VOID
        SettlementStatus.PROCESSING ->
            (if (issues.isEmpty()) listOf(SettlementAction.COMPLETE) else emptyList()) + SettlementAction.FAIL
        SettlementStatus.PAID, SettlementStatus.VOIDED -> emptyList()
    }
}
internal data class AdminFinanceSnapshot(val settlements: List<ManagedSettlement> = emptyList(),
    val entries: List<RevenueEntry> = emptyList(), val loadedAt: Long = 0)
internal data class SettlementDecision(val action: SettlementAction, val reason: String = "",
    val transferReference: String = "",
    /** Server payouts: verifying (COMPLETE) needs the transfer time and the bank statement / receipt file. */
    val transferredAtMillis: Long? = null, val evidenceUri: String? = null)
/** UC-42 A1 / UC-82 E1: a payout account version waiting for the administrator's check (number masked). */
internal data class UnverifiedPayoutAccount(val id: String, val version: Long, val bank: String, val holder: String, val maskedNumber: String)
internal data class SettlementHold(val orderId: String, val reason: String, val amount: Long, val detail: String = "")
internal data class SettlementStoreOption(val storeId: String, val name: String)
/** The previous period is confirmed up to a later instant: a new period cannot overlap or precede it. */
internal class SettlementPeriodConflict : IllegalStateException()

internal interface AdminSettlementRepository {
    suspend fun load(): AdminFinanceSnapshot
    suspend fun decide(expected: ManagedSettlement, decision: SettlementDecision): ManagedSettlement
    /** Server only: the admin drafts a period for one store; offline periods are generated automatically. */
    val canCreateDrafts: Boolean get() = false
    suspend fun draftStores(): List<SettlementStoreOption> = emptyList()
    /** Creates the store's DRAFT for [period], or rebuilds the existing DRAFT from current ledger data. */
    suspend fun createDraft(storeId: String, period: RevenueWindow): ManagedSettlement =
        throw UnsupportedOperationException("Settlement drafts are created on the server only")
    /** Server only: marks the store's current payout account version as checked; a newer version means the owner changed it. */
    suspend fun verifyPayoutAccount(expected: ManagedSettlement, note: String): ManagedSettlement =
        throw UnsupportedOperationException("Payout accounts are verified on the server only")
}
internal fun validTransferReference(value: String): Boolean = value.trim().matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]{5,79}"))
internal fun ManagedSettlement.decide(decision: SettlementDecision, actor: String, now: Long,
    newId: String): RevenueSettlement {
    require(decision.action in actions && validFinanceReason(decision.reason) && actor.isNotBlank())
    require(now >= (record.updatedAt ?: 0))
    val status = when (decision.action) {
        SettlementAction.CONFIRM -> if (record.net == 0L) SettlementStatus.PAID else SettlementStatus.READY
        SettlementAction.START -> SettlementStatus.PROCESSING
        SettlementAction.COMPLETE -> SettlementStatus.PAID
        SettlementAction.FAIL -> SettlementStatus.FAILED
        SettlementAction.VOID -> SettlementStatus.VOIDED
    }
    if (decision.action == SettlementAction.COMPLETE) require(validTransferReference(decision.transferReference))
    val destination = if (decision.action == SettlementAction.CONFIRM) requireNotNull(payout).let {
        SettlementDestination(it.bank, it.holder, it.number.takeLast(4), it.number)
    } else record.destination
    return record.copy(id = if (decision.action == SettlementAction.CONFIRM) newId else record.id,
        status = status, destination = destination, updatedAt = now,
        paidAt = now.takeIf { status == SettlementStatus.PAID },
        transferReference = if (status == SettlementStatus.PAID && record.net == 0L) "BT-$newId"
            else decision.transferReference.trim().takeIf { status == SettlementStatus.PAID },
        failureReason = decision.reason.trim().takeIf { status == SettlementStatus.FAILED },
        revision = record.revision + 1,
        history = record.history + SettlementEvent(status, actor, now, decision.reason.trim()))
}
