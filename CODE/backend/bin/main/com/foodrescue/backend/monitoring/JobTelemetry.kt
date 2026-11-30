// AC-03,05 (T9.2): Fixed-cardinality job metrics and diagnostic correlation without altering job failures.
package com.foodrescue.backend.monitoring

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class JobTelemetry(private val registry: MeterRegistry) {
    private val log = LoggerFactory.getLogger(javaClass)
    init {
        JOBS.forEach { job ->
            registry.counter("foodrescue.jobs.executions", "job", job, "outcome", "success")
            registry.counter("foodrescue.jobs.executions", "job", job, "outcome", "error")
            registry.timer("foodrescue.jobs.duration", "job", job)
        }
    }
    fun <T> run(job: String, action: () -> T): T {
        require(job in JOBS) { "Unknown monitored job" }
        val previous = MDC.get("requestId")
        MDC.put("requestId", UUID.randomUUID().toString())
        val sample = Timer.start(registry)
        try {
            val result = action()
            registry.counter("foodrescue.jobs.executions", "job", job, "outcome", "success").increment()
            log.info("Scheduled job completed: job={}", job)
            return result
        } catch (error: Exception) {
            registry.counter("foodrescue.jobs.executions", "job", job, "outcome", "error").increment()
            log.error("Scheduled job failed: job={}", job, error)
            throw error
        } finally {
            sample.stop(registry.timer("foodrescue.jobs.duration", "job", job))
            if (previous == null) MDC.remove("requestId") else MDC.put("requestId", previous)
        }
    }
    companion object {
        val JOBS = setOf("OrderExpiryJob", "NoShowOverdueJob", "NoShowCompensationJob", "PaymentReconciliationJob", "LedgerPostingJob", "NotificationDispatchJob", "RateLimitCleanupJob")
    }
}
