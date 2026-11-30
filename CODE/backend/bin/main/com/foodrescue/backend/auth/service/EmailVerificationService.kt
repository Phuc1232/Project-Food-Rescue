// AC-13,23,24: EmailVerificationService responsibility.
package com.foodrescue.backend.auth.service

import com.foodrescue.backend.account.AccountStatus
import com.foodrescue.backend.account.entity.Account
import com.foodrescue.backend.account.repository.AccountRepository
import com.foodrescue.backend.auth.*
import com.foodrescue.backend.auth.entity.AccountActionToken
import com.foodrescue.backend.auth.repository.AccountActionTokenRepository
import com.foodrescue.backend.auth.mail.AuthMailSender
import com.foodrescue.backend.audit.AuthAuditService
import com.foodrescue.backend.common.exception.*
import com.foodrescue.backend.middleware.ratelimit.*
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.*
import java.time.Clock
import org.slf4j.LoggerFactory

@Service
class EmailVerificationService(
    private val accounts: AccountRepository,
    private val tokens: AccountActionTokenRepository,
    private val credentials: CredentialGenerator,
    private val clock: Clock,
    private val properties: AuthProperties,
    private val mail: AuthMailSender,
    private val normalizer: EmailIdentifierNormalizer,
    private val limits: RateLimitService,
    private val audit: AuthAuditService,
    private val tx: TransactionTemplate,
    private val codes: ActionCodeVerifier
) {
    // Called only inside the account-locked caller transaction (or for a newly inserted account).
    fun issue(account: Account, purpose: TokenPurpose) {
        val now = clock.instant()
        tokens.findAllByAccountIdAndPurposeAndConsumedAtIsNull(account.id!!, purpose).forEach { it.consumedAt = now }
        tokens.flush()
        val raw = credentials.generateOtp()
        val ttl = when (purpose) {
            TokenPurpose.VERIFY_EMAIL -> properties.verifyTtl
            TokenPurpose.RESET_PASSWORD -> properties.resetTtl
            TokenPurpose.SET_PASSWORD -> properties.setupTtl
        }
        tokens.save(AccountActionToken(account, purpose, credentials.hashOtp(account.id!!, raw), now.plus(ttl)))
        val email = account.loginIdentifier
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCommit() {
                try { mail.send(email, purpose, raw) }
                catch (_: Exception) { LoggerFactory.getLogger(EmailVerificationService::class.java).warn("Auth mail delivery failed; request resend") }
            }
        })
    }

    // Commits on ApiException so that a wrong code is counted (ActionCodeVerifier).
    @Transactional(noRollbackFor = [ApiException::class])
    fun verify(email: String, code: String) {
        val account = accounts.findEmailForUpdate(normalizer.normalize(email)) ?: ActionCodeVerifier.invalid()
        if (account.status !in setOf(AccountStatus.PENDING_VERIFICATION, AccountStatus.ACTIVE)) ActionCodeVerifier.invalid()
        val token = codes.match(account, setOf(TokenPurpose.VERIFY_EMAIL), code)
        token.consumedAt = clock.instant(); account.emailVerifiedAt = clock.instant(); account.status = AccountStatus.ACTIVE
        audit.record(account, "EMAIL_VERIFIED")
    }

    fun resend(email: String) {
        val normalized = normalizer.normalize(email)
        limits.check(RateLimitPolicy.RESEND_IDENTIFIER, normalized)
        tx.executeWithoutResult {
            val a = accounts.findEmailForUpdate(normalized) ?: return@executeWithoutResult
            if (a.emailVerifiedAt == null && a.status in setOf(AccountStatus.ACTIVE, AccountStatus.PENDING_VERIFICATION))
                issue(a, TokenPurpose.VERIFY_EMAIL)
        }
    }

}
