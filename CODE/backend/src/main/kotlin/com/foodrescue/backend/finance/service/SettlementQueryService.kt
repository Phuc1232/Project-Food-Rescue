// AC-01..12 (T8.4): SettlementQueryService responsibility.
package com.foodrescue.backend.finance.service
import com.foodrescue.backend.finance.dto.*
import com.foodrescue.backend.finance.entity.*
import com.foodrescue.backend.finance.repository.*
import com.foodrescue.backend.finance.*
import com.foodrescue.backend.common.security.StoreAuthorizationService
import com.foodrescue.backend.common.validation.PageQuery
import com.foodrescue.backend.common.response.PageResponse
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.security.access.prepost.PreAuthorize
import tools.jackson.databind.ObjectMapper
import java.math.BigDecimal
import java.time.Instant
import java.sql.Timestamp
import java.util.UUID
@Service
@Transactional(readOnly=true)
class SettlementQueryService(private val settlements: SettlementRepository,private val lines: SettlementLineRepository,
    private val payouts: StorePayoutRepository,private val authorization: StoreAuthorizationService,
    private val jdbc: NamedParameterJdbcTemplate,private val mapper: ObjectMapper) {
    fun carriedRecovery(s: Settlement): BigDecimal {
        val chain=mutableListOf<Settlement>();val seen=mutableSetOf<UUID>();var previous=s.previousSettlement
        while(previous!=null) {
            if(!seen.add(previous.id!!)) settlementConflict("Invalid settlement recovery chain")
            chain.add(previous);previous=previous.previousSettlement
        }
        // Each confirmed positive period consumes earlier debt once, regardless of its cash payout progress.
        return chain.asReversed().fold(BigDecimal.ZERO) { debt,p -> (debt-p.totalAmount).max(BigDecimal.ZERO) }.setScale(0)
    }
    fun payableCap(s: Settlement)=(s.totalAmount-carriedRecovery(s)).max(BigDecimal.ZERO).setScale(0)
    fun payoutView(p: StorePayout)=StorePayoutView(p.id!!,p.settlement.id!!,p.payoutAccount.id!!,p.payoutAccount.accountVersion,p.recipientSnapshot,p.amount.setScale(0),p.transferReference,p.status.name,p.transferredAt,p.confirmedAt,p.failureReason,p.note,
        jdbc.queryForList("SELECT file_id FROM attachment WHERE payout_id=:id ORDER BY id",mapOf("id" to p.id),UUID::class.java).filterNotNull())
    /** Settlement lines are store entitlements. Commission belongs to the companion entries;
     * a refund is attributed once, after the previous snapshot that included this order. */
    fun orderBreakdown(s: Settlement, asOf: Instant): List<SettlementOrderView> {
        val args = mapOf("id" to s.id, "end" to Timestamp.from(s.periodEndsAt), "asOf" to Timestamp.from(asOf))
        return jdbc.query("""
            WITH included AS (
                SELECT e.order_id, l.event_id, l.type, sl.amount
                FROM settlement_line sl JOIN ledger_entry l ON l.id = sl.ledger_entry_id
                JOIN financial_event e ON e.id = l.event_id WHERE sl.settlement_id = :id
            ), amounts AS (
                SELECT order_id, bool_or(type = 'STORE_PAYABLE') AS sale,
                    coalesce(sum(amount) FILTER (WHERE type = 'NO_SHOW_COMPENSATION'), 0) AS no_show,
                    coalesce(sum(amount) FILTER (WHERE type = 'ADJUSTMENT'), 0) AS adjustment,
                    sum(amount) AS store_amount FROM included GROUP BY order_id
            )
            SELECT o.id, o.order_code, o.quantity, a.sale, o.commission_rate,
                CASE WHEN a.sale THEN o.total_amount ELSE 0 END AS gross,
                a.no_show, a.adjustment, a.store_amount, money.commission, money.refunded
            FROM amounts a JOIN customer_order o ON o.id = a.order_id
            LEFT JOIN LATERAL (
                SELECT p.period_ends_at, coalesce(p.snapshot_taken_at, p.confirmed_at, p.period_ends_at) AS taken
                FROM settlement p JOIN settlement_line sl ON sl.settlement_id = p.id
                JOIN ledger_entry l ON l.id = sl.ledger_entry_id JOIN financial_event e ON e.id = l.event_id
                WHERE e.order_id = o.id AND p.status <> 'DRAFT' AND p.period_ends_at < :end
                ORDER BY p.period_ends_at DESC LIMIT 1
            ) prev ON true
            CROSS JOIN LATERAL (
                SELECT coalesce(sum(l.amount) FILTER (WHERE l.type = 'PLATFORM_COMMISSION'
                    OR (l.type = 'ADJUSTMENT' AND orig.type = 'PLATFORM_COMMISSION')), 0) AS commission,
                    coalesce(-sum(l.amount) FILTER (WHERE l.type = 'CUSTOMER_REFUND'), 0) AS refunded
                FROM ledger_entry l JOIN financial_event e ON e.id = l.event_id
                LEFT JOIN ledger_entry orig ON orig.id = l.original_entry_id
                WHERE e.order_id = o.id AND (
                    EXISTS (SELECT 1 FROM included i WHERE i.event_id = l.event_id)
                    OR (l.occurred_at < :end AND l.occurred_at <= :asOf
                        AND (prev.taken IS NULL OR l.occurred_at > prev.taken OR l.occurred_at >= prev.period_ends_at)
                        AND (l.type = 'CUSTOMER_REFUND' OR (orig.type = 'PLATFORM_COMMISSION' AND NOT EXISTS (
                            SELECT 1 FROM ledger_entry peer JOIN ledger_entry base ON base.id = peer.original_entry_id
                            WHERE peer.event_id = e.id AND base.type IN ('STORE_PAYABLE','NO_SHOW_COMPENSATION')
                        ))))
                )
            ) money ORDER BY o.order_code, o.id
        """.trimIndent(), args) { row, _ ->
            SettlementOrderView(row.getObject("id", UUID::class.java), row.getString("order_code"),
                row.getInt("quantity"), row.getBoolean("sale"), row.getBigDecimal("gross").setScale(0),
                row.getBigDecimal("commission_rate").movePointRight(4).intValueExact(),
                row.getBigDecimal("commission").setScale(0), row.getBigDecimal("refunded").setScale(0),
                row.getBigDecimal("no_show").setScale(0), row.getBigDecimal("adjustment").setScale(0),
                row.getBigDecimal("store_amount").setScale(0))
        }
    }
    fun detail(s: Settlement): SettlementDetailView {
        val payments=payouts.findAllBySettlementIdOrderByCreatedAtAscIdAsc(s.id!!)
        val paid=payments.filter { it.status==PayoutStatus.VERIFIED }.fold(BigDecimal.ZERO) { sum,p -> sum+p.amount }.setScale(0)
        val pending=payments.filter { it.status==PayoutStatus.PENDING }.fold(BigDecimal.ZERO) { sum,p -> sum+p.amount }.setScale(0)
        val snapshot=s.heldExceptionsSnapshot?.let { mapper.readValue(it,SettlementSnapshotView::class.java) } ?: SettlementSnapshotView(emptyList(),emptyList())
        val lineViews=lines.findAllBySettlementIdOrderByCreatedAtAscIdAsc(s.id!!).map { line ->
            val e=line.ledgerEntry;val originalSettlement=e.originalEntry?.id?.let { id -> lines.findAllByLedgerEntryIdIn(listOf(id)).firstOrNull()?.settlement?.id }
            SettlementLineView(line.id!!,e.id!!,e.event.order.id!!,e.event.order.orderCode,e.type.name,line.amount.setScale(0),e.originalEntry?.id,originalSettlement)
        }
        val cap=payableCap(s)
        return SettlementDetailView(s.id!!,s.store.id!!,s.settlementCode,s.periodStartsAt,s.periodEndsAt,s.status.name,s.totalAmount.setScale(0),cap,s.totalAmount.negate().max(BigDecimal.ZERO).setScale(0),carriedRecovery(s),paid,pending,(cap-paid-pending).max(BigDecimal.ZERO),s.confirmedAt,s.previousSettlement?.id,s.snapshotTakenAt,lineViews,snapshot.heldItems,snapshot.unresolvedExceptions,payments.map(::payoutView),
            snapshot.orders ?: orderBreakdown(s, s.snapshotTakenAt ?: s.confirmedAt ?: s.periodEndsAt))
    }
    private fun summary(s: Settlement): SettlementSummaryView {
        val d=detail(s)
        return SettlementSummaryView(d.id,d.storeId,d.settlementCode,d.periodStartsAt,d.periodEndsAt,d.status,d.totalAmount,d.payableAmount,d.recoveryAmount,d.carriedOverRecoveryAmount,d.verifiedPaidAmount,d.pendingPayoutAmount,d.remainingPayableAmount,d.confirmedAt)
    }
    fun detailForOwner(actor: UUID,store: UUID,id: UUID): SettlementDetailView {
        authorization.requirePermission(actor,store,"STORE_PROFILE_MANAGE");return detail(settlements.findByIdAndStoreId(id,store) ?: settlementMissing())
    }
    @PreAuthorize("hasRole('ADMIN')")
    fun detailForAdmin(id: UUID)=detail(settlements.findById(id).orElse(null) ?: settlementMissing())
    fun listForOwner(actor: UUID,store: UUID,from: Instant?,to: Instant?,status: SettlementStatus?,page: Int,size: Int,sort: String): PageResponse<SettlementSummaryView> {
        authorization.requirePermission(actor,store,"STORE_PROFILE_MANAGE");return list(store,from,to,status,page,size,sort)
    }
    @PreAuthorize("hasRole('ADMIN')")
    fun listForAdmin(store: UUID?,from: Instant?,to: Instant?,status: SettlementStatus?,page: Int,size: Int,sort: String)=list(store,from,to,status,page,size,sort)
    private fun list(store: UUID?,from: Instant?,to: Instant?,status: SettlementStatus?,page: Int,size: Int,sort: String): PageResponse<SettlementSummaryView> {
        PageQuery().pageable(page,size,"createdAt")
        if(from!=null && to!=null && from>to) settlementInvalid("from must not be after to")
        val column=mapOf("periodEndsAt" to "period_ends_at","confirmedAt" to "confirmed_at","createdAt" to "created_at")[sort] ?: settlementInvalid("Invalid sort")
        val where=""" WHERE (cast(:store AS uuid) IS NULL OR store_id=:store) AND (cast(:status AS text) IS NULL OR status=:status)
            AND (cast(:from AS timestamptz) IS NULL OR period_ends_at>=:from) AND (cast(:to AS timestamptz) IS NULL OR period_ends_at<=:to)"""
        val args=mapOf("store" to store,"status" to status?.name,"from" to from?.let(Timestamp::from),"to" to to?.let(Timestamp::from),"limit" to size,"offset" to page.toLong()*size)
        val count=jdbc.queryForObject("SELECT count(*) FROM settlement$where",args,Long::class.java)!!
        val ids=jdbc.queryForList("SELECT id FROM settlement$where ORDER BY $column DESC NULLS LAST,id LIMIT :limit OFFSET :offset",args,UUID::class.java).filterNotNull()
        return PageResponse(ids.map { summary(settlements.findById(it).orElseThrow()) },page,size,count,((count+size-1)/size).toInt())
    }
}
