// AC-02,05,08 (T5.2): CustomerOrderRepository responsibility.
package com.foodrescue.backend.order.repository

import com.foodrescue.backend.order.entity.CustomerOrder
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface CustomerOrderRepository : JpaRepository<CustomerOrder, UUID> {
    @EntityGraph(attributePaths = ["store", "policy"])
    fun findWithViewDetailsById(id: UUID): CustomerOrder?

    /** Must be called inside the same transaction as the dependent validation and writes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select entity from CustomerOrder entity where entity.id = :id")
    fun findForUpdate(@Param("id") id: UUID): CustomerOrder?

    fun findByCustomerIdAndIdempotencyKey(customerId: UUID, key: String): CustomerOrder?
    @Query("select o from CustomerOrder o where o.store.id = :storeId and o.status in :statuses and o.pickupStartsAt < :endsAt and o.pickupEndsAt > :startsAt order by o.pickupStartsAt, o.id")
    fun findPickupOrders(storeId: UUID, statuses: Collection<com.foodrescue.backend.order.OrderStatus>,
                         startsAt: java.time.Instant, endsAt: java.time.Instant): List<CustomerOrder>

    fun existsByOrderCode(code: String): Boolean
    fun findByStoreIdAndPickupCodeHash(storeId: UUID, pickupCodeHash: String): CustomerOrder?
}
