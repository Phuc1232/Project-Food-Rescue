package com.foodrescue.app.app.session

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.app.navigation.RoleNavigation.Role
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.auth.domain.StoreAccess
import org.junit.Assert.*
import org.junit.Test

class RemoteSessionTest {
    @Test fun coldStartRestoresOnceAndExplicitSignOutStaysSignedOut() {
        val model = SessionViewModel(SavedStateHandle())
        assertTrue(model.needsRemoteRestore)
        model.signInRemote(session(true))
        assertFalse(model.needsRemoteRestore)
        model.signOut()
        assertFalse(model.needsRemoteRestore)
        assertNull(model.role)
    }

    private fun session(admin: Boolean = false, vararg stores: StoreAccess) =
        AccountSession("acc", CustomerProfile("An", "an@example.test"), 2, admin, stores.toList())

    @Test fun `roles come from the server session not from the e-mail`() {
        fun roleOf(s: AccountSession) = SessionViewModel(SavedStateHandle()).apply { signInRemote(s) }.role
        assertEquals(Role.CUSTOMER, roleOf(session()))
        assertEquals(Role.OWNER, roleOf(session(false, StoreAccess("s1", true, emptySet()))))
        assertEquals(Role.STAFF, roleOf(session(false, StoreAccess("s2", false, setOf("BOX_PACK")))))
        assertEquals(Role.ADMIN, roleOf(session(true)))
        assertEquals(Role.CUSTOMER, SessionViewModel(SavedStateHandle()).apply {
            signInRemote(session(false, StoreAccess("x", false, emptySet()))
                .copy(profile = CustomerProfile("Admin", "admin@foodrescue.vn")))
            switchToCustomer()
        }.role)
    }

    @Test fun `staff can switch between customer and staff and the active store follows the session`() {
        val vm = SessionViewModel(SavedStateHandle())
        vm.signInRemote(session(false, StoreAccess("s2", false, setOf("PICKUP_HANDLE"))))
        assertTrue(vm.isStaffIdentity); assertEquals("s2", vm.activeStoreId)
        vm.switchToCustomer(); assertEquals(Role.CUSTOMER, vm.role)
        vm.switchToStaff(); assertEquals(Role.STAFF, vm.role)
        vm.signOut(); assertNull(vm.remote); assertNull(vm.role)
    }

    @Test fun `refresh keeps the phone kept on device and updates version`() {
        val vm = SessionViewModel(SavedStateHandle())
        vm.signInRemote(session()); vm.updateProfile("An", "0901234567")
        vm.refreshRemote(session().copy(version = 5, profile = CustomerProfile("An Nguyễn", "an@example.test")))
        assertEquals(5, vm.accessVersion); assertEquals("An Nguyễn", vm.profile!!.name); assertEquals("0901234567", vm.profile!!.phone)
    }
}
