package com.foodrescue.backend.payment.service

import com.foodrescue.backend.payment.gateway.PayOsProperties
import org.springframework.stereotype.Component
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Clock
import java.util.HexFormat

/** Append-only high-water marks outside the order database. All hosts serving a merchant
 * must mount the same durable, file-lock-capable directory. An incomplete write fails closed. */
@Component
class PaymentCodeRegistry(private val properties: PayOsProperties, private val clock: Clock) {
    @Synchronized
    fun allocate(databaseMaximum: Long): Long {
        val directory = Files.createDirectories(Path.of(properties.codeRegistryDir))
        val channel = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(properties.clientId.toByteArray()))
        RandomAccessFile(directory.resolve("$channel.codes").toFile(), "rw").use { file ->
            file.channel.lock().use {
                val end = file.length()
                check(end % Long.SIZE_BYTES == 0L) { "Incomplete payment code registry" }
                val previous = if (end == 0L) 0L else {
                    file.seek(end - Long.SIZE_BYTES)
                    file.readLong().also { check(it in 1..MAX_CODE) { "Invalid payment code registry" } }
                }
                val next = maxOf(clock.instant().epochSecond * 10, previous + 1, databaseMaximum + 1)
                check(next in 1..MAX_CODE) { "Payment code range exhausted" }
                file.seek(end)
                file.writeLong(next)
                file.channel.force(true)
                return next
            }
        }
    }

    companion object { private const val MAX_CODE = 78_364_164_095L } // 36^7 - 1, fits the transfer description
}
