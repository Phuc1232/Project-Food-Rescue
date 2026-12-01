// AC-01..06 (T6.2): PaymentRequestRepository responsibility.
package com.foodrescue.backend.payment.repository

import com.foodrescue.backend.payment.PaymentRequestStatus
import com.foodrescue.backend.payment.entity.PaymentRequest
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface PaymentRequestRepository : JpaRepository<PaymentRequest, UUID> {
    fun findFirstByOrderIdAndStatusIn(orderId: UUID, statuses: Collection<PaymentRequestStatus>): PaymentRequest?
    fun findFirstByOrderIdOrderByCreatedAtDesc(orderId: UUID): PaymentRequest?
    fun findFirstByOrderIdAndLinkReviewTrueAndReviewResolvedFalseOrderByCreatedAtDesc(orderId: UUID): PaymentRequest?
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    fun findByProviderAndProviderOrderCode(provider: String, code: Long): PaymentRequest?
    fun findByLinkReviewTrueAndReviewResolvedFalse(page: org.springframework.data.domain.Pageable): org.springframework.data.domain.Page<PaymentRequest>
    fun findTop50ByStatusInOrderByCreatedAt(statuses: Collection<PaymentRequestStatus>): List<PaymentRequest>

    @Query(value = """select r.* from payment_request r join customer_order o on o.id=r.order_id
        where not r.link_review and (r.legacy_probe or
        (r.status in ('PENDING','READY') and o.status <> 'CONFIRMED' and coalesce(r.reconcile_note,'') not like 'MISSING_WEBHOOK:%'))
        order by r.reconciled_at nulls first, r.created_at, r.id limit 50""", nativeQuery = true)
    fun reconciliationCandidates(): List<PaymentRequest>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from PaymentRequest r where r.id = :id")
    fun findForUpdate(@Param("id") id: UUID): PaymentRequest?
}
