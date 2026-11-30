// AC-05 (T9.2): Defense in depth for accidental credential fields in formatted log messages.
package com.foodrescue.backend.monitoring.logging

object LogRedactor {
    private val pem = Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----")
    private val fields = Regex("""(?i)(["']?(?:password(?:hash)?|access[_-]?token|refresh[_-]?token|token|secret|private[_-]?key|api[_-]?key|checksum[_-]?key|account[_-]?number(?:ciphertext)?|bank[_-]?account|pickup[_-]?code|authorization)["']?\s*[:=]\s*)(?:"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|[^\s,;}\]]+)""")
    private val bearer = Regex("(?i)\\bBearer\\s+[^\\s,;\"']+")
    private val jwt = Regex("\\b[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]+\\b")
    private val email = Regex("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    fun redact(message: String?): String {
        var value = pem.replace(message.orEmpty(), "[REDACTED]")
        value = fields.replace(value) { it.groupValues[1] + "[REDACTED]" }
        value = bearer.replace(value, "Bearer [REDACTED]")
        value = jwt.replace(value, "[REDACTED]")
        value = email.replace(value, "[REDACTED]")
        return value.replace('\r', ' ').replace('\n', ' ')
    }
}
