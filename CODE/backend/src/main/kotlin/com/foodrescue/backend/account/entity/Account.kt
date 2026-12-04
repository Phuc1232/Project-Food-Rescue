// AC-18,23: persistence support for verified accounts and controlled sessions.
package com.foodrescue.backend.account.entity

import com.foodrescue.backend.account.AccountStatus
import com.foodrescue.backend.common.persistence.MutableEntity
import jakarta.persistence.*

@Entity
@Table(name = "account")
class Account(
    @field:Column(name = "login_identifier", nullable = false, length = 255)
    var loginIdentifier: String,

    @field:Column(name = "password_hash", nullable = false, length = 255)
    var passwordHash: String,

    @field:Column(name = "display_name", nullable = false, length = 255)
    var displayName: String,

    @field:Enumerated(EnumType.STRING)
    @field:Column(name = "status", nullable = false, length = 50)
    var status: AccountStatus,
    @field:Column(name = "email_verified_at")
    var emailVerifiedAt: java.time.Instant? = null,

    // T3.5: reason/time of the current admin-set status (UC-70); history is in audit_log.
    @field:Column(name = "status_reason", nullable = true, columnDefinition = "text")
    var statusReason: String? = null,

    @field:Column(name = "status_changed_at", nullable = true)
    var statusChangedAt: java.time.Instant? = null,
    @field:Column(name = "avatar_file_id")
    var avatarFileId: java.util.UUID? = null
) : MutableEntity()
