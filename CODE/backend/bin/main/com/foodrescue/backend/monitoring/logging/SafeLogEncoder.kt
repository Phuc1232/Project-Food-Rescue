// AC-04,05 (T9.2): Encode application logs with bounded diagnostic data and no raw exception messages.
package com.foodrescue.backend.monitoring.logging

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.classic.spi.IThrowableProxy
import ch.qos.logback.core.encoder.EncoderBase
import tools.jackson.databind.json.JsonMapper
import java.nio.charset.StandardCharsets
import java.time.Instant

class SafeLogEncoder : EncoderBase<ILoggingEvent>() {
    var json: Boolean = true
    private val mapper = JsonMapper.builder().build()

    override fun headerBytes(): ByteArray? = null
    override fun footerBytes(): ByteArray? = null
    override fun encode(event: ILoggingEvent): ByteArray {
        val fields = linkedMapOf<String, Any?>(
            "timestamp" to Instant.ofEpochMilli(event.timeStamp).toString(),
            "level" to event.level.toString(), "logger" to event.loggerName,
            "thread" to event.threadName, "requestId" to event.mdcPropertyMap["requestId"],
            "message" to LogRedactor.redact(event.formattedMessage)
        )
        event.throwableProxy?.let { fields["exception"] = diagnostic(it) }
        val line = if (json) mapper.writeValueAsString(fields) else
            "${fields["timestamp"]} ${fields["level"]} ${fields["logger"]} [requestId=${fields["requestId"] ?: "none"}] ${fields["message"]}" +
                (fields["exception"]?.let { " exception=${mapper.writeValueAsString(it)}" } ?: "")
        return (line + "\n").toByteArray(StandardCharsets.UTF_8)
    }

    private fun diagnostic(error: IThrowableProxy, depth: Int = 0): Map<String, Any?> = linkedMapOf<String, Any?>(
        "type" to error.className,
        "frames" to error.stackTraceElementProxyArray.orEmpty().take(20).map { it.stackTraceElement.toString() }
    ).apply {
        // Messages, suppressed messages and SQL parameter values are deliberately not serialized.
        if (depth < 5) error.cause?.takeUnless { it.isCyclic }?.let { put("cause", diagnostic(it, depth + 1)) }
    }
}
