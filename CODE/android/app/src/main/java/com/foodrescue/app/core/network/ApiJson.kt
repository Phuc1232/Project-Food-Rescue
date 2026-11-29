package com.foodrescue.app.core.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.Instant

/** Shared JSON settings: tolerant on read, omits nulls on write (request DTOs are strict on the server). */
val ApiJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

/** VND amounts: the server sends integers (or BigDecimal like 60000.00); the app keeps whole dong as Long. */
object MoneySerializer : KSerializer<Long> {
    override val descriptor = PrimitiveSerialDescriptor("Money", PrimitiveKind.LONG)
    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeLong(value)
    override fun deserialize(decoder: Decoder): Long {
        val content = (decoder as? JsonDecoder)?.decodeJsonElement()?.jsonPrimitive?.content ?: return decoder.decodeLong()
        return BigDecimal(content).setScale(0, java.math.RoundingMode.UNNECESSARY).longValueExact()
    }
}

/** ISO-8601 UTC timestamp → epoch millis (the domain layer keeps millis). */
fun parseInstantMillis(value: String): Long = Instant.parse(value).toEpochMilli()
fun parseInstantMillisOrNull(value: String?): Long? = value?.let { runCatching { parseInstantMillis(it) }.getOrNull() }
fun formatInstant(millis: Long): String = Instant.ofEpochMilli(millis).toString()
