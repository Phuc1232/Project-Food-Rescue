// FE-BE integration: 6-digit codes for email verification and password reset.
package com.foodrescue.backend

import com.foodrescue.backend.auth.TokenPurpose
import com.foodrescue.backend.auth.service.ActionCodeVerifier
import com.foodrescue.backend.support.AuthTestFixtures
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class AuthOtpTests : AuthTestFixtures() {
    private fun verify(email: String, code: String) = call("/api/v1/auth/verify-email", "POST", mapOf("email" to email, "code" to code))
    private fun wrong(code: String) = ((code.toInt() + 1) % 1_000_000).toString().padStart(6, '0')

    @Test fun `mailed credential is a six digit code and only its hash is stored`() {
        register(verify = false)
        val code = mail.token("user@example.test", TokenPurpose.VERIFY_EMAIL)
        assertTrue(code.matches(Regex("\\d{6}")), code)
        val stored = jdbc.queryForObject("select token_hash from account_action_token", String::class.java)!!
        assertFalse(stored.contains(code)); assertEquals(64, stored.length)
        assertEquals(204, verify(" User@Example.test ", code).statusCode())
        assertEquals("ACTIVE", jdbc.queryForObject("select status from account", String::class.java))
    }

    @Test fun `wrong codes are counted and the fifth burns the code`() {
        register(verify = false)
        val code = mail.token("user@example.test", TokenPurpose.VERIFY_EMAIL)
        repeat(ActionCodeVerifier.MAX_FAILED_ATTEMPTS - 1) {
            val r = verify("user@example.test", wrong(code)); assertEquals(400, r.statusCode()); assertEquals("INVALID_ACTION_TOKEN", json(r)["code"].asString())
        }
        assertEquals(ActionCodeVerifier.MAX_FAILED_ATTEMPTS - 1, jdbc.queryForObject("select failed_attempts from account_action_token", Int::class.java))
        assertEquals(400, verify("user@example.test", wrong(code)).statusCode())
        assertEquals(1, jdbc.queryForObject("select count(*) from account_action_token where consumed_at is not null", Int::class.java))
        assertEquals(400, verify("user@example.test", code).statusCode())
        assertEquals("PENDING_VERIFICATION", jdbc.queryForObject("select status from account", String::class.java))
        // a resend issues a fresh code that works
        assertEquals(202, call("/api/v1/auth/resend-verification", "POST", mapOf("email" to "user@example.test")).statusCode())
        assertEquals(204, verify("user@example.test", mail.token("user@example.test", TokenPurpose.VERIFY_EMAIL)).statusCode())
    }

    @Test fun `a code only works for the account it was sent to`() {
        register("a@example.test", verify = false); register("b@example.test", verify = false)
        val codeA = mail.token("a@example.test", TokenPurpose.VERIFY_EMAIL)
        val codeB = mail.token("b@example.test", TokenPurpose.VERIFY_EMAIL)
        if (codeA != codeB) assertEquals(400, verify("b@example.test", codeA).statusCode())
        assertEquals(400, verify("missing@example.test", codeA).statusCode())
        assertEquals(204, verify("a@example.test", codeA).statusCode())
        assertEquals(204, verify("b@example.test", codeB).statusCode())
    }

    @Test fun `malformed codes are rejected by validation`() {
        register(verify = false)
        for (code in listOf("12345", "1234567", "12a456", "")) assertEquals(400, verify("user@example.test", code).statusCode(), code)
        assertEquals(400, call("/api/v1/auth/verify-email", "POST", mapOf("token" to "legacy-link-token")).statusCode())
        assertEquals(0, jdbc.queryForObject("select failed_attempts from account_action_token", Int::class.java))
    }

    @Test fun `wrong reset codes do not change the password and are counted`() {
        register(); call("/api/v1/auth/forgot-password", "POST", mapOf("email" to "user@example.test"))
        val code = mail.token("user@example.test", TokenPurpose.RESET_PASSWORD)
        val body = mapOf("email" to "user@example.test", "code" to wrong(code), "newPassword" to "Replacement-password-123")
        assertEquals(400, call("/api/v1/auth/reset-password", "POST", body).statusCode())
        assertEquals(1, jdbc.queryForObject("select failed_attempts from account_action_token where purpose='RESET_PASSWORD'", Int::class.java))
        login()
        assertEquals(204, call("/api/v1/auth/reset-password", "POST", body + ("code" to code)).statusCode())
        login(passwordValue = "Replacement-password-123")
    }
}
