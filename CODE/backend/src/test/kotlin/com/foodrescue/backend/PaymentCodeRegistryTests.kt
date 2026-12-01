package com.foodrescue.backend

import com.foodrescue.backend.payment.gateway.PayOsProperties
import com.foodrescue.backend.payment.service.PaymentCodeRegistry
import com.foodrescue.backend.payment.service.PaymentRequestService
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class PaymentCodeRegistryTests {
    @Test fun `same merchant after restore keeps its high water mark`(@TempDir directory: Path) {
        val settings = PayOsProperties().apply { clientId = "fixture"; codeRegistryDir = directory.toString() }
        val clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC)
        val first = PaymentCodeRegistry(settings, clock).allocate(100006)
        val afterRestore = PaymentCodeRegistry(settings, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)).allocate(0)
        assertEquals(first + 1, afterRestore)
        assertTrue(PaymentRequestService.description(afterRestore).length <= 9)
    }
}
