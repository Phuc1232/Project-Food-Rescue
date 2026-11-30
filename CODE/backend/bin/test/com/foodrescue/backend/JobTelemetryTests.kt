// AC-03,05 (T9.2): Every scheduled wrapper preserves invocation/failure semantics and records bounded metrics.
package com.foodrescue.backend

import com.foodrescue.backend.monitoring.JobTelemetry
import com.foodrescue.backend.order.service.*
import com.foodrescue.backend.pickup.service.*
import com.foodrescue.backend.payment.service.*
import com.foodrescue.backend.finance.service.*
import com.foodrescue.backend.notification.service.*
import com.foodrescue.backend.notification.NotificationProperties
import com.foodrescue.backend.notification.dto.NotificationDispatchReport
import com.foodrescue.backend.middleware.ratelimit.*
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.slf4j.MDC
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class JobTelemetryTests {
    @Test fun `AC-03 all seven wrappers count success and error without swallowing failures or MDC`() {
        val registry=SimpleMeterRegistry();val telemetry=JobTelemetry(registry)
        val clock=Clock.fixed(Instant.parse("2026-11-29T00:00:00Z"),ZoneOffset.UTC)
        val expiry=mock(OrderExpiryService::class.java);val overdue=mock(NoShowOverdueService::class.java);val compensation=mock(NoShowCompensationService::class.java)
        val reconciliation=mock(PaymentReconciliationService::class.java);val ledger=mock(LedgerPostingService::class.java)
        val dispatch=mock(NotificationDispatchService::class.java);val limits=mock(RateLimitStore::class.java)
        `when`(dispatch.dispatchDue(clock.instant(),50)).thenReturn(NotificationDispatchReport(0,0,0,0))
        val runs=linkedMapOf<String,()->Unit>(
            "OrderExpiryJob" to { OrderExpiryJob(expiry,clock,telemetry).run() },
            "NoShowOverdueJob" to { NoShowOverdueJob(overdue,clock,telemetry).run() },
            "NoShowCompensationJob" to { NoShowCompensationJob(compensation,clock,telemetry).run() },
            "PaymentReconciliationJob" to { PaymentReconciliationJob(reconciliation,telemetry).run() },
            "LedgerPostingJob" to { LedgerPostingJob(ledger,telemetry).run() },
            "NotificationDispatchJob" to { NotificationDispatchJob(dispatch,NotificationProperties(),clock,telemetry).run() },
            "RateLimitCleanupJob" to { RateLimitCleanupJob(limits,telemetry).cleanup() })
        MDC.put("requestId","outer")
        try {
            runs.forEach { (job,run) -> run();assertEquals(1.0,registry.get("foodrescue.jobs.executions").tags("job",job,"outcome","success").counter().count()) }
            val failure=IllegalStateException("SIMULATED_SECRET")
            doThrow(failure).`when`(expiry).expireDue(clock.instant())
            doThrow(failure).`when`(overdue).markOverdue(clock.instant())
            doThrow(failure).`when`(compensation).releaseEligible(clock.instant())
            doThrow(failure).`when`(reconciliation).run()
            doThrow(failure).`when`(ledger).postPendingEvents()
            doThrow(failure).`when`(dispatch).dispatchDue(clock.instant(),50)
            doThrow(failure).`when`(limits).cleanup()
            runs.forEach { (job,run) ->
                assertSame(failure,assertThrows(IllegalStateException::class.java) { run() })
                assertEquals(1.0,registry.get("foodrescue.jobs.executions").tags("job",job,"outcome","error").counter().count())
                assertEquals(1.0,registry.get("foodrescue.jobs.executions").tags("job",job,"outcome","success").counter().count())
                assertEquals(2L,registry.get("foodrescue.jobs.duration").tag("job",job).timer().count())
                assertEquals("outer",MDC.get("requestId"))
            }
        } finally {MDC.remove("requestId");registry.close()}
    }
}
