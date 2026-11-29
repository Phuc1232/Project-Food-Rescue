package com.foodrescue.app.feature.staff.data.remote

import com.foodrescue.app.core.network.apiCall
import com.foodrescue.app.core.network.parseInstantMillisOrNull
import com.foodrescue.app.feature.staff.domain.StaffInvitation
import com.foodrescue.app.feature.staff.domain.StaffInvitationRepository

/** GET /staff/assignments (INVITED rows) and POST …/{id}/accept|decline for the signed-in account. */
internal class RemoteStaffInvitationRepository(private val api: StoreOpsApi) : StaffInvitationRepository {
    override suspend fun pending(): List<StaffInvitation> = apiCall { api.assignments() }
        .filter { it.status == "INVITED" }
        .map { StaffInvitation(it.assignmentId, it.store.name, it.store.status == "ACTIVE",
            RemoteStoreContext.permissionsOf(it.permissions), parseInstantMillisOrNull(it.assignedAt) ?: 0L) }
        .sortedByDescending { it.invitedAtMillis }

    override suspend fun respond(id: String, accept: Boolean) {
        apiCall { if (accept) api.acceptAssignment(id) else api.declineAssignment(id) }
    }
}
