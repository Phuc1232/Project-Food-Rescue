// AC-06,12,13,14,17,24: PasswordRecoveryService responsibility.
package com.foodrescue.backend.auth.service

import com.foodrescue.backend.account.AccountStatus
import com.foodrescue.backend.account.repository.AccountRepository
import com.foodrescue.backend.auth.*
import com.foodrescue.backend.common.security.validatePassword
import com.foodrescue.backend.common.exception.ApiException
import com.foodrescue.backend.middleware.ratelimit.*
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Clock

@Service
class PasswordRecoveryService(
    private val accounts: AccountRepository,
    private val normalizer: EmailIdentifierNormalizer,
    private val mail: EmailVerificationService,
    private val sessions: SessionService,
    private val encoder: PasswordEncoder,
    private val clock: Clock,
    private val limits: RateLimitService,
    private val tx: TransactionTemplate,
    private val codes: ActionCodeVerifier
) {
    fun forgot(email: String) {
        val normalized = normalizer.normalize(email)
        limits.check(RateLimitPolicy.FORGOT_IDENTIFIER, normalized)
        tx.executeWithoutResult {
            val a = accounts.findEmailForUpdate(normalized) ?: return@executeWithoutResult
            if (a.status == AccountStatus.ACTIVE && a.emailVerifiedAt != null) mail.issue(a, TokenPurpose.RESET_PASSWORD)
        }
    }

    // Commits on ApiException so that a wrong code is counted (ActionCodeVerifier).
    @Transactional(noRollbackFor = [ApiException::class])
    fun reset(email: String, code: String, password: String) {
        validatePassword(password)
        val a = accounts.findEmailForUpdate(normalizer.normalize(email)) ?: invalid()
        val token = codes.match(a, setOf(TokenPurpose.RESET_PASSWORD, TokenPurpose.SET_PASSWORD), code)
        when (token.purpose) {
            TokenPurpose.RESET_PASSWORD -> if (a.status != AccountStatus.ACTIVE || a.emailVerifiedAt == null) invalid()
            // T3.4 (D01): a staff account created by an owner proves its email by using the setup code.
            TokenPurpose.SET_PASSWORD -> {
                if (a.status != AccountStatus.PENDING_VERIFICATION && !(a.status == AccountStatus.ACTIVE && a.emailVerifiedAt == null)) invalid()
                a.status = AccountStatus.ACTIVE; a.emailVerifiedAt = clock.instant()
            }
            else -> invalid()
        }
        token.consumedAt = clock.instant(); a.passwordHash = requireNotNull(encoder.encode(password)); sessions.revokeAll(a, "PASSWORD_RESET")
    }

    private fun invalid(): Nothing = ActionCodeVerifier.invalid()
}
