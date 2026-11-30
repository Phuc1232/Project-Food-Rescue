// AC-02,05 (T9.2): Live database gauges without user or transaction identifiers in metric labels.
package com.foodrescue.backend.monitoring

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component

@Component
class BusinessMetrics(private val jdbc: JdbcTemplate, registry: MeterRegistry) {
    init {
        QUERIES.forEach { (name, query) ->
            Gauge.builder(name, this) { it.jdbc.queryForObject(query, Long::class.java)!!.toDouble() }
                .description("Current database count; shared across replicas, do not sum replicas")
                .strongReference(true).register(registry)
        }
    }
    private companion object {
        val QUERIES = mapOf(
            "foodrescue.payments.pending_requests" to """SELECT count(*) FROM payment_request p JOIN customer_order o ON o.id=p.order_id WHERE p.status IN ('PENDING','READY') AND o.status='PENDING_PAYMENT'""",
            "foodrescue.payments.requires_review" to "SELECT count(*) FROM payment WHERE status='REQUIRES_REVIEW'",
            "foodrescue.refund_requests.pending" to "SELECT count(*) FROM refund_request WHERE status IN ('PENDING','APPROVED')",
            "foodrescue.notifications.failed" to "SELECT count(*) FROM notification WHERE status='FAILED'"
        )
    }
}
