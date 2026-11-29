// FE-BE integration: ActionCodeVerifier responsibility.
package com.foodrescue.backend.auth.service

import com.foodrescue.backend.account.entity.Account
import com.foodrescue.backend.auth.CredentialGenerator
import com.foodrescue.backend.auth.TokenPurpose
import com.foodrescue.backend.auth.entity.AccountActionToken
import com.foodrescue.backend.auth.repository.AccountActionTokenRepository
import com.foodrescue.backend.common.exception.ApiException
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.time.Clock

/**
 * Matches a 6-digit code against the account's current (unconsumed, unexpired) token of the given purposes.
 * The caller must hold the account row lock and run in a transaction that commits on [ApiException],
 * so that a wrong code is counted; after [MAX_FAILED_ATTEMPTS] wrong codes the token is burned.
 */
@Component
class ActionCodeVerifier(
    private val tokens: AccountActionTokenRepository,
    private val credentials: CredentialGenerator,
    private val clock: Clock
) {
    fun match(account: Account, purposes: Set<TokenPurpose>, code: String): AccountActionToken {
        val now = clock.instant()
        val current = purposes.flatMap { tokens.findAllByAccountIdAndPurposeAndConsumedAtIsNull(account.id!!, it) }
            .filter { it.expiresAt.isAfter(now) }
        if (current.isEmpty()) invalid()
        val expected = credentials.hashOtp(account.id!!, code).toByteArray(Charsets.US_ASCII)
        val hit = current.firstOrNull { MessageDigest.isEqual(it.tokenHash.toByteArray(Charsets.US_ASCII), expected) }
        if (hit == null) {
            current.forEach { token ->
                token.failedAttempts += 1
                if (token.failedAttempts >= MAX_FAILED_ATTEMPTS) token.consumedAt = now
            }
            tokens.flush()
            invalid()
        }
        return hit
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        fun invalid(): Nothing = throw ApiException(400, "INVALID_ACTION_TOKEN", "Invalid or expired code")
    }
}
