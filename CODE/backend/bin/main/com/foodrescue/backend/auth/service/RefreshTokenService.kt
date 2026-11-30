// AC-09,21,22: RefreshTokenService responsibility.
package com.foodrescue.backend.auth.service

import com.foodrescue.backend.account.AccountStatus
import com.foodrescue.backend.account.repository.AccountRepository
import com.foodrescue.backend.auth.*
import com.foodrescue.backend.auth.entity.*
import com.foodrescue.backend.auth.dto.TokenPairResponse
import com.foodrescue.backend.auth.repository.*
import com.foodrescue.backend.audit.AuthAuditService
import com.foodrescue.backend.common.security.jwt.JwtTokenIssuer
import com.foodrescue.backend.middleware.ratelimit.*
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

@Service
class RefreshTokenService(
    private val tokens: RefreshTokenRepository,
    private val accounts: AccountRepository,
    private val credentials: CredentialGenerator,
    private val issuer: JwtTokenIssuer,
    private val clock: Clock,
    private val audit: AuthAuditService,
    private val limits: RateLimitService,
    private val em: EntityManager,
    private val tx: TransactionTemplate
) {
    fun issue(session: LoginSession): TokenPairResponse = issueWithId(session).first

    private fun issueWithId(session: LoginSession): Pair<TokenPairResponse, UUID> {
        val raw = credentials.generate()
        val saved = tokens.saveAndFlush(RefreshToken(session, credentials.hash(raw), session.expiresAt))
        val (jwt, expiry) = issuer.issue(session)
        return TokenPairResponse(jwt, expiry, raw, session.expiresAt) to saved.id!!
    }

    // Null is converted to 401 AFTER this transaction commits, preserving reuse revocation.
    fun refresh(raw: String): TokenPairResponse? {
        val hash = credentials.hash(raw)
        val sessionId = tokens.findSessionIdByTokenHash(hash) ?: return null
        // Check rate limit (REQUIRES_NEW) outside the locking DB transaction to avoid connection-pool deadlock.
        limits.check(RateLimitPolicy.REFRESH_SESSION, sessionId.toString())
        return tx.execute {
            val token = tokens.findByTokenHash(hash) ?: return@execute null
            val account = accounts.findForUpdate(token.session.account.id!!) ?: return@execute null
            val session = token.session; em.refresh(session); em.refresh(token)
            if (token.consumedAt != null) {
                if (session.revokedAt == null) { session.revokedAt = clock.instant(); audit.record(account, "REFRESH_REUSE", session.id!!) }
                return@execute null
            }
            if (session.revokedAt != null || !session.expiresAt.isAfter(clock.instant()) || !token.expiresAt.isAfter(clock.instant()) ||
                account.status != AccountStatus.ACTIVE || account.emailVerifiedAt == null) return@execute null
            token.consumedAt = clock.instant(); tokens.flush()
            val (pair, replacementId) = issueWithId(session)
            token.replacedById = replacementId
            audit.record(account, "REFRESHED", session.id!!)
            pair
        }
    }
}
