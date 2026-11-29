package com.foodrescue.app.feature.staff.domain

/** A store's invitation to work as staff, waiting for the invited account to accept or decline (UC staff T3.4). */
internal data class StaffInvitation(val id: String, val storeName: String, val storeActive: Boolean,
    val permissions: Set<EmployeePermission>, val invitedAtMillis: Long)

internal interface StaffInvitationRepository {
    /** Invitations still waiting for an answer (accepted or declined ones are not returned). */
    suspend fun pending(): List<StaffInvitation>
    /** Accepts or declines one invitation; a 409 means it was already answered or revoked. */
    suspend fun respond(id: String, accept: Boolean)
}
