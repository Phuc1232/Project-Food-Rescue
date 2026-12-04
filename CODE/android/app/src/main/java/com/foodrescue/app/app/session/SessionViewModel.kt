package com.foodrescue.app.app.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.foodrescue.app.feature.auth.domain.AuthRepository
import com.foodrescue.app.app.navigation.RoleNavigation
import com.foodrescue.app.feature.auth.domain.AdminIdentity
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.account.domain.AccountLogin
import com.foodrescue.app.feature.auth.domain.AccountSession
import com.foodrescue.app.feature.account.domain.isValidCustomerName
import com.foodrescue.app.feature.account.domain.isValidCustomerPhone

/** Owns the frontend account session. Passwords and OTP values are never retained here. */
class SessionViewModel(private val saved: SavedStateHandle) : ViewModel() {
    internal var profile by mutableStateOf(
        saved.get<String>(EMAIL)?.takeIf { it.isNotBlank() }?.let { email ->
            CustomerProfile(saved[NAME] ?: email.substringBefore('@'), email, saved[PHONE] ?: "")
        },
    )
        private set

    private var selectedRole by mutableStateOf(
        saved.get<String>(ROLE)?.let { runCatching { RoleNavigation.Role.valueOf(it) }.getOrNull() }
            ?: RoleNavigation.Role.CUSTOMER,
    )
    val role: RoleNavigation.Role? get() = profile?.let { selectedRole }
    internal var isStaffIdentity by mutableStateOf(saved.get<Boolean>(STAFF_IDENTITY) ?: false)
        private set
    internal var accessVersion by mutableStateOf(saved.get<Long>(ACCESS_VERSION) ?: -1L)
        private set
    /** Server session (remote mode). Not saved: after process death it is restored from stored tokens. */
    internal var remote by mutableStateOf<AccountSession?>(null)
        private set
    internal var needsRemoteRestore by mutableStateOf(true)
        private set
    internal var signingOut by mutableStateOf(false)
        private set

    /** Store the dashboards act for: the owned store, otherwise the first staff assignment. */
    internal val activeStoreId: String? get() = remote?.let { it.ownedStore?.storeId ?: it.staffStores.firstOrNull()?.storeId }

    /** Remote sign-in: the backend decides the roles (GET /accounts/me), never the e-mail address. */
    internal fun signInRemote(session: AccountSession) {
        needsRemoteRestore = false
        remote = session
        selectedRole = when {
            session.isAdmin -> RoleNavigation.Role.ADMIN
            session.ownedStore != null -> RoleNavigation.Role.OWNER
            session.staffStores.isNotEmpty() -> RoleNavigation.Role.STAFF
            else -> RoleNavigation.Role.CUSTOMER
        }
        isStaffIdentity = session.ownedStore == null && session.staffStores.isNotEmpty()
        saved[STAFF_IDENTITY] = isStaffIdentity
        accessVersion = session.version
        saved[ACCESS_VERSION] = accessVersion
        save(session.profile.copy(phone = profile?.takeIf { it.email == session.profile.email }?.phone ?: ""))
    }

    /** Keeps roles/version current after /accounts/me is read again (e.g. a store was approved). */
    internal fun refreshRemote(session: AccountSession) {
        if (remote?.accountId != session.accountId) return signInRemote(session)
        remote = session
        accessVersion = session.version; saved[ACCESS_VERSION] = accessVersion
        profile?.let { save(session.profile.copy(phone = it.phone)) }
    }

    internal fun signIn(login: AccountLogin, role: RoleNavigation.Role) {
        if (role == RoleNavigation.Role.ADMIN) require(AdminIdentity.matches(login.profile.email))
        selectedRole = role
        isStaffIdentity = role == RoleNavigation.Role.STAFF
        accessVersion = login.accessVersion
        saved[ACCESS_VERSION] = accessVersion
        save(login.profile)
    }

    fun signInCustomer(name: String, email: String) {
        require(email.isNotBlank())
        isStaffIdentity = false
        selectedRole = RoleNavigation.Role.CUSTOMER
        save(CustomerProfile(name.trim().ifBlank { email.trim().substringBefore('@') }, email.trim()))
    }

    fun signInOwner(name: String, email: String) {
        require(email.isNotBlank())
        isStaffIdentity = false
        selectedRole = RoleNavigation.Role.OWNER
        save(CustomerProfile(name.trim().ifBlank { email.trim().substringBefore('@') }, email.trim()))
    }

    fun signInStaff(name: String, email: String) {
        require(email.isNotBlank())
        isStaffIdentity = true
        selectedRole = RoleNavigation.Role.STAFF
        save(CustomerProfile(name.trim().ifBlank { email.trim().substringBefore('@') }, email.trim()))
    }
    fun signInAdmin(name: String, email: String) {
        require(AdminIdentity.matches(email))
        isStaffIdentity = false
        selectedRole = RoleNavigation.Role.ADMIN
        save(CustomerProfile(name.trim().ifBlank { "Quản trị viên" }, email.trim()))
    }
    fun switchToStaff() { if (isStaffIdentity) profile?.let { selectedRole = RoleNavigation.Role.STAFF; save(it) } }
    fun switchToOwner() { if (!isStaffIdentity && selectedRole != RoleNavigation.Role.ADMIN) profile?.let { selectedRole = RoleNavigation.Role.OWNER; save(it) } }
    fun switchToCustomer() { if (selectedRole != RoleNavigation.Role.ADMIN) profile?.let { selectedRole = RoleNavigation.Role.CUSTOMER; save(it) } }

    fun updateProfile(name: String, phone: String): Boolean {
        val current = profile ?: return false
        if (!isValidCustomerName(name) || !isValidCustomerPhone(phone)) return false
        save(current.copy(name = name.trim(), phone = phone.trim()))
        return true
    }

    internal fun logout(repository: AuthRepository) {
        if (signingOut) return
        signingOut = true
        signOut()
        viewModelScope.launch {
            try { repository.logout() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* The repository clears local credentials even if the server is offline. */ }
            finally { signingOut = false }
        }
    }

    fun signOut() {
        needsRemoteRestore = false
        remote = null
        profile = null
        saved.remove<String>(NAME)
        saved.remove<String>(EMAIL)
        saved.remove<String>(PHONE)
        saved.remove<String>(ROLE)
        saved.remove<Boolean>(STAFF_IDENTITY)
        saved.remove<Long>(ACCESS_VERSION)
        accessVersion = -1L
        isStaffIdentity = false
        selectedRole = RoleNavigation.Role.CUSTOMER
    }

    private fun save(value: CustomerProfile) {
        profile = value
        saved[NAME] = value.name
        saved[EMAIL] = value.email
        saved[PHONE] = value.phone
        saved[ROLE] = selectedRole.name
        saved[STAFF_IDENTITY] = isStaffIdentity
    }

    private companion object {
        const val NAME = "customer.name"
        const val EMAIL = "customer.email"
        const val PHONE = "customer.phone"
        const val ROLE = "session.role"
        const val STAFF_IDENTITY = "session.staffIdentity"
        const val ACCESS_VERSION = "session.accessVersion"
    }
}
