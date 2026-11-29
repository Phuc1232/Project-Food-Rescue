package com.foodrescue.app.core.util

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun percentageRate(basisPoints: Int): String = BigDecimal(basisPoints).movePointLeft(2)
    .stripTrailingZeros().toPlainString().replace('.', ',') + "%"

internal fun vietnamTimestamp(millis: Long): String =
    SimpleDateFormat("HH:mm · dd/MM/yyyy", Locale.forLanguageTag("vi-VN")).apply {
        timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
    }.format(Date(millis))

/** Inverse of [vietnamTimestamp] for typed input: "HH:mm dd/MM/yyyy" (the "·" is optional), Vietnam time. */
internal fun parseVietnamTimestamp(text: String): Long? = runCatching {
    val normalized = text.replace('·', ' ').trim().split(Regex("\\s+")).joinToString(" ")
    java.time.LocalDateTime.parse(normalized, java.time.format.DateTimeFormatter.ofPattern("HH:mm dd/MM/uuuu")
        .withResolverStyle(java.time.format.ResolverStyle.STRICT))
        .atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant().toEpochMilli()
}.getOrNull()
