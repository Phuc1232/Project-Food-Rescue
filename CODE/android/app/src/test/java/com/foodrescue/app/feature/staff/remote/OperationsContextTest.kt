package com.foodrescue.app.feature.staff.remote

import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.auth.domain.*
import com.foodrescue.app.feature.staff.data.remote.*
import com.foodrescue.app.feature.staff.domain.EmployeePermission
import com.foodrescue.app.feature.store.data.remote.StoreProfileDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class OperationsContextTest {
    @Test fun dualRoleAccountUsesRequestedWorkspaceInsteadOfAlwaysUsingItsOwnedStore() = runBlocking {
        val account = AccountSession("account", CustomerProfile("An", "an@example.test"), 0, false,
            listOf(StoreAccess("owned", true, emptySet()), StoreAccess("assigned", false, setOf("ORDER_VIEW"))))
        val api = Proxy.newProxyInstance(StoreOpsApi::class.java.classLoader, arrayOf(StoreOpsApi::class.java)) { _, method, _ ->
            when (method.name) {
                "assignments" -> listOf(AssignmentDto("assignment", StoreSummaryDto("assigned", "Cửa hàng làm việc"), "ACTIVE", listOf("ORDER_VIEW")))
                "storeProfile" -> StoreProfileDto(id = "owned", name = "Cửa hàng riêng", address = "Địa chỉ", latitude = 10.0, longitude = 106.0, status = "ACTIVE", version = 0)
                else -> error(method.name)
            }
        } as StoreOpsApi
        val staff = RemoteStoreContext(api) { account }.current()
        val owner = RemoteStoreContext(api, ownerOperations = true) { account }.current()
        assertEquals("assigned", staff.storeId)
        assertEquals(setOf(EmployeePermission.VIEW_ORDERS), staff.access.employee.effectivePermissions)
        assertEquals("owned", owner.storeId)
        assertEquals(EmployeePermission.entries.toSet(), owner.access.employee.effectivePermissions)
    }
}
