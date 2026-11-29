// AC-06,13,20,24: CredentialGenerator responsibility.
package com.foodrescue.backend.auth

import java.security.SecureRandom
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import org.springframework.stereotype.Component
@Component
class CredentialGenerator {
    private val random = SecureRandom()
    fun generate(): String = ByteArray(32).also(random::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** FE-BE integration: 6-digit one-time code typed into the Android app (verify email, reset/set password). */
    fun generateOtp(): String = random.nextInt(1_000_000).toString().padStart(OTP_LENGTH, '0')
    /** Salted with the account id, so equal codes of different accounts never share a hash. */
    fun hashOtp(accountId: UUID, code: String): String = hash("$accountId:$code")

    companion object { const val OTP_LENGTH = 6 }
}
