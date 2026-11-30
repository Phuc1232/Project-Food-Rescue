// AC-09,21,22: RefreshTokenRepository responsibility.
package com.foodrescue.backend.auth.repository

import com.foodrescue.backend.auth.entity.RefreshToken
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface RefreshTokenRepository : JpaRepository<RefreshToken, UUID> {
    fun findByTokenHash(tokenHash: String): RefreshToken?

    @Query("select t.session.id from RefreshToken t where t.tokenHash = :hash")
    fun findSessionIdByTokenHash(@Param("hash") hash: String): UUID?
}
