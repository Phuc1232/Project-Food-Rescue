package com.foodrescue.app.app.navigation

import com.foodrescue.app.feature.store.presentation.StoreApplicationsViewModel
import com.foodrescue.app.dashboard.admin.AdminRoute
import androidx.compose.runtime.DisposableEffect
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.account.presentation.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.util.Locale
import com.foodrescue.app.app.session.SessionViewModel
import com.foodrescue.app.dashboard.customer.CustomerRoute
import com.foodrescue.app.dashboard.owner.OwnerRoute
import com.foodrescue.app.dashboard.owner.OwnerOverviewUiState
import com.foodrescue.app.feature.surprisebox.presentation.OwnerBoxesRoute
import com.foodrescue.app.feature.surprisebox.presentation.OwnerBoxesViewModel
import com.foodrescue.app.feature.surprisebox.presentation.OwnerBoxPage
import com.foodrescue.app.feature.store.presentation.StoreManagementViewModel
import com.foodrescue.app.feature.menu.presentation.MenuRoute
import com.foodrescue.app.feature.menu.presentation.MenuViewModel
import com.foodrescue.app.di.RepositoryModule
import com.foodrescue.app.di.NetworkModule
import com.foodrescue.app.feature.auth.presentation.AuthRoute
import com.foodrescue.app.feature.auth.presentation.AuthPage
import com.foodrescue.app.feature.auth.presentation.AuthViewModel
import com.foodrescue.app.feature.discovery.presentation.DiscoveryViewModel
import com.foodrescue.app.feature.order.presentation.BookingViewModel
import com.foodrescue.app.feature.order.presentation.OwnerOrdersViewModel
import com.foodrescue.app.feature.order.presentation.OwnerOrdersRoute
import com.foodrescue.app.feature.order.presentation.OwnerOrderPage
import com.foodrescue.app.feature.order.domain.OwnerOrderFilter
import com.foodrescue.app.feature.complaint.presentation.ComplaintViewModel
import com.foodrescue.app.feature.complaint.presentation.AdminComplaintsViewModel
import com.foodrescue.app.feature.staff.presentation.EmployeeViewModel
import com.foodrescue.app.feature.staff.presentation.EmployeeRoute
import com.foodrescue.app.feature.staff.presentation.StaffPackingViewModel
import com.foodrescue.app.feature.staff.presentation.StaffHandoverViewModel
import com.foodrescue.app.feature.staff.presentation.StaffBoxConditionViewModel
import com.foodrescue.app.feature.staff.presentation.StaffNoShowViewModel
import com.foodrescue.app.dashboard.staff.StaffRoute
import com.foodrescue.app.feature.finance.presentation.RevenueViewModel
import com.foodrescue.app.feature.finance.presentation.RevenueRoute
import com.foodrescue.app.feature.finance.presentation.RevenuePage
import com.foodrescue.app.feature.notification.presentation.NotificationsViewModel

@Composable
fun AppNavHost(modifier: Modifier = Modifier) {
    val session: SessionViewModel = viewModel()
    val auth: AuthViewModel = viewModel(factory = RepositoryModule.authViewModelFactory)
    val profile = session.profile
    val context = LocalContext.current
    val authRepository = remember { if (NetworkModule.useRemoteApi) RepositoryModule.authRepository() else null }
    var accountRequest by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val accounts = remember(context) { RepositoryModule.accountSessionRepository(context) }
    val clearAccount: () -> Unit = {
        accountRequest = null
        auth.reset()
        RepositoryModule.remoteSession = null
    }
    val signOut: () -> Unit = {
        clearAccount()
        auth.navigate(AuthPage.LOGIN)
        if (authRepository != null) session.logout(authRepository) else session.signOut()
    }
    if (authRepository != null) {
        when {
            session.signingOut -> SessionProgress("Đang đăng xuất…", modifier)
            profile != null && session.remote != null -> {
                RepositoryModule.remoteSession = session.remote
                RemoteSessionWatcher(authRepository, session) { clearAccount(); session.signOut() }
                SignedInRoutes(profile, session, auth, signOut, authRepository, modifier)
            }
            session.needsRemoteRestore -> RestoreRemoteSession(authRepository, session, signOut, modifier)
            else -> AuthRoute(modifier = modifier, viewModel = auth, onSignedIn = session::signInRemote)
        }
        return
    }
    if (profile != null) {
        val access: AccountAccessViewModel = viewModel(key = "account.access:${profile.email}:${session.role}",
            factory = RepositoryModule.accountAccessViewModelFactory)
        AccountAccessGate(access, profile.email, session.accessVersion, signOut, modifier) {
            SignedInRoutes(profile, session, auth, signOut, null, modifier)
        }
    } else {
        val request = accountRequest
        if (request == null) AuthRoute(modifier = modifier, viewModel = auth,
            onRegistered = accounts::register,
            onAuthenticated = { name, email -> accountRequest = listOf(name, email) })
        else AccountEntry(request[0], request[1], RepositoryModule.isStoreOwner(context, request[1]),
            remember(context) { RepositoryModule.staffAccessRepository(context) }, accounts,
            onResolved = { login, role -> session.signIn(login, role); accountRequest = null },
            onCancel = { accountRequest = null; auth.reset() }, modifier = modifier)
    }
}

@Composable
private fun SignedInRoutes(profile: CustomerProfile, session: SessionViewModel, auth: AuthViewModel, signOut: () -> Unit,
    authRepository: com.foodrescue.app.feature.auth.domain.AuthRepository?, modifier: Modifier) {
    val notificationAccount = profile.email.trim().lowercase(Locale.ROOT)
    val notifications: NotificationsViewModel = viewModel(key = "notifications:$notificationAccount",
        factory = remember(notificationAccount) { RepositoryModule.notificationsViewModelFactory() })
    val notificationLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(notifications, notificationLifecycle) {
        notificationLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { notifications.pollUnread() }
    }
    DisposableEffect(notifications) { onDispose { notifications.clear() } }
    val context = LocalContext.current
    val accounts = remember(context) { RepositoryModule.accountSessionRepository(context) }
    val destination = RoleNavigation.destinationFor(session.role)
    // Remote only: change password as a full-screen overlay so the role screen underneath keeps its state.
    var changingPassword by rememberSaveable { mutableStateOf(false) }
    val onChangePassword: (() -> Unit)? = if (authRepository != null) ({ changingPassword = true }) else null
    if (changingPassword && authRepository != null) {
        val passwords: com.foodrescue.app.feature.auth.presentation.ChangePasswordViewModel = viewModel(
            key = "password:${profile.email.trim().lowercase(Locale.ROOT)}", factory = remember { RepositoryModule.changePasswordViewModelFactory() })
        val close = { passwords.reset(); changingPassword = false }
        androidx.compose.ui.window.Dialog(onDismissRequest = { if (!passwords.state.busy) close() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            com.foodrescue.app.feature.auth.presentation.ChangePasswordScreen(passwords.state, { if (!passwords.state.busy) close() },
                passwords::change, { passwords.submit(profile.email) { updated -> session.refreshRemote(updated); close() } },
                { close(); signOut() }, Modifier.fillMaxSize())
        }
    }
    if (destination == Destinations.CUSTOMER) {
        val discovery: DiscoveryViewModel = viewModel(factory = RepositoryModule.discoveryViewModelFactory)
        val account = profile.email.trim().lowercase(Locale.ROOT)
        val bookingFactory = remember(account) { RepositoryModule.bookingViewModelFactory(account) }
        val booking: BookingViewModel = viewModel(key = "customer.orders:$account", factory = bookingFactory)
        val complaintFactory = remember(account) { RepositoryModule.complaintViewModelFactory(account) }
        val complaints: ComplaintViewModel = viewModel(key = "customer.complaints:$account", factory = complaintFactory)
        val lifecycleOwner = LocalLifecycleOwner.current
        LaunchedEffect(booking, complaints, lifecycleOwner) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                booking.restoreHistory()
                complaints.restore()
                discovery.refreshPublicStores()
                var tick = 0
                while (true) {
                    booking.refreshTime()
                    if (++tick % 5 == 0) { booking.restoreHistory(); complaints.refreshCases(); discovery.refreshPublicStores() }
                    delay(1_000)
                }
            }
        }
        val locationSource = remember(context) { RepositoryModule.locationSource(context) }
        val invitations = if (authRepository != null) viewModel<com.foodrescue.app.feature.staff.presentation.StaffInvitationsViewModel>(
            key = "customer.invitations:$account", factory = remember(account) { RepositoryModule.staffInvitationsViewModelFactory() }) else null
        DisposableEffect(discovery, booking, complaints) {
            onDispose { discovery.clear(); booking.clear(); complaints.clear() }
        }
        CustomerRoute(profile, { name, phone ->
            if (authRepository != null) {
                // Display name lives on the server; the phone number is kept on this device only (no server field).
                val updated = authRepository.updateDisplayName(name, session.accessVersion)
                session.refreshRemote(updated)
                session.updateProfile(updated.profile.name, phone)
            } else {
                val updated = accounts.updateProfile(profile.copy(name = name, phone = phone), session.accessVersion)
                if (session.profile?.email == updated.email) session.updateProfile(updated.name, updated.phone) else false
            }
        },
            onLogout = { discovery.clear(); booking.clear(); complaints.clear(); signOut() },
            vm = discovery, booking = booking, complaints = complaints, locationSource = locationSource, modifier = modifier,
            onPartner = session::switchToOwner,
            isPartner = session.remote?.let { it.ownedStore != null } ?: RepositoryModule.isStoreOwner(context, account),
            onStaff = if (session.isStaffIdentity) session::switchToStaff else null, notifications = notifications,
            invitations = invitations, onChangePassword = onChangePassword, auth = authRepository,
            // Accepting makes the assignment ACTIVE: re-read /accounts/me so the staff role appears without signing in again.
            onAvatarChanged = { authRepository?.currentSession()?.let(session::refreshRemote) },
            onInvitationAccepted = { authRepository?.currentSession()?.let(session::signInRemote) })
    } else if (destination == Destinations.OWNER) {
        val account = profile.email.trim().lowercase(Locale.ROOT)
        val factory = remember(account) { RepositoryModule.storeViewModelFactory(account) }
        val store: StoreManagementViewModel = viewModel(key = "owner.store:$account", factory = factory)
        val menuFactory = remember(account) { RepositoryModule.menuViewModelFactory(account) }
        val menu: MenuViewModel = viewModel(key = "owner.menu:$account", factory = menuFactory)
        val boxesFactory = remember(account) { RepositoryModule.ownerBoxesViewModelFactory(account) }
        val boxes: OwnerBoxesViewModel = viewModel(key = "owner.boxes:$account", factory = boxesFactory)
        val ordersFactory = remember(account) { RepositoryModule.ownerOrdersViewModelFactory(account) }
        val orders: OwnerOrdersViewModel = viewModel(key = "owner.orders:$account", factory = ordersFactory)
        val employeesFactory = remember(account) { RepositoryModule.employeesViewModelFactory(account) }
        val employees: EmployeeViewModel = viewModel(key = "owner.employees:$account", factory = employeesFactory)
        val revenueFactory = remember(account) { RepositoryModule.revenueViewModelFactory(account) }
        val revenue: RevenueViewModel = viewModel(key = "owner.revenue:$account", factory = revenueFactory)
        val entitlements = if (authRepository != null) viewModel<com.foodrescue.app.feature.finance.presentation.StoreEntitlementsViewModel>(
            key = "owner.entitlements:$account", factory = remember(account) { RepositoryModule.storeEntitlementsViewModelFactory() }) else null
        val financeDetails = if (authRepository != null) viewModel<com.foodrescue.app.feature.finance.presentation.OwnerFinanceDetailsViewModel>(
            key = "owner.financeDetails:$account", factory = remember(account) { RepositoryModule.ownerFinanceDetailsViewModelFactory() }) else null
        DisposableEffect(financeDetails) { onDispose { financeDetails?.clear() } }
        val ownerLifecycle = LocalLifecycleOwner.current
        LaunchedEffect(boxes, orders, ownerLifecycle) {
            ownerLifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                boxes.load()
                orders.refresh()
                var tick = 0
                while (true) {
                    boxes.refreshTime(); orders.tick()
                    if (++tick % 5 == 0) { orders.refresh(); boxes.refreshStock() }
                    delay(1_000)
                }
            }
        }
        DisposableEffect(store, menu, boxes, orders, employees, revenue) {
            onDispose { store.clearTransient(); menu.clearTransient(); boxes.clearTransient(); orders.clear(); employees.clear(); revenue.clear() }
        }
        var packingBatch by rememberSaveable(account) { mutableStateOf<String?>(null) }
        var inspectRejected by rememberSaveable(account) { mutableStateOf(false) }
        OwnerRoute(account, store, onChangePassword = onChangePassword,
            operationsContent = { back ->
                val ops: StaffPackingViewModel = viewModel(key = "owner.ops:$account", factory = remember(account) { RepositoryModule.staffPackingViewModelFactory(account, ownerOperations = true) })
                val hand: StaffHandoverViewModel = viewModel(key = "owner.hand:$account", factory = remember(account) { RepositoryModule.staffHandoverViewModelFactory(account, ownerOperations = true) })
                val cond: StaffBoxConditionViewModel = viewModel(key = "owner.cond:$account", factory = remember(account) { RepositoryModule.staffBoxConditionViewModelFactory(account, ownerOperations = true) })
                val no: StaffNoShowViewModel = viewModel(key = "owner.no:$account", factory = remember(account) { RepositoryModule.staffNoShowViewModelFactory(account, ownerOperations = true) })
                DisposableEffect(ops, hand, cond, no) { onDispose { ops.clear(); hand.clear(); cond.clear(); no.clear() } }
                StaffRoute(ops, hand, cond, no, back, signOut, notifications = notifications, onChangePassword = onChangePassword)
            },
            historyAvailable = financeDetails != null, historyContent = { back -> if (financeDetails != null) com.foodrescue.app.feature.finance.presentation.OwnerStoreHistoryScreen(financeDetails, back) },
            notifications = notifications, onOpenOrder = orders::open,
            locationSource = remember(context) { RepositoryModule.locationSource(context) },
            onCustomer = { store.clearTransient(); menu.clearTransient(); boxes.clearTransient(); orders.clear(); employees.clear(); revenue.clear(); session.switchToCustomer() },
            onLogout = { store.clearTransient(); menu.clearTransient(); boxes.clearTransient(); orders.clear(); employees.clear(); revenue.clear(); signOut() }, modifier = modifier,
            menuContent = { name, back -> MenuRoute(name, menu, back) },
            boxesContent = { name, back, onMenu ->
                val target = packingBatch
                if (target == null) OwnerBoxesRoute(name, boxes, back, onMenu,
                    onPack = { inspectRejected = false; packingBatch = it },
                    onRejected = { inspectRejected = true; packingBatch = it })
                else {
                    val packing: StaffPackingViewModel = viewModel(key = "batch.packing:$account:$target",
                        factory = remember(account) { RepositoryModule.staffPackingViewModelFactory(account, ownerOperations = true) })
                    com.foodrescue.app.feature.staff.presentation.OwnerBatchPackingRoute(target, packing, inspectRejected) {
                        packingBatch = null
                        boxes.load()
                    }
                }
            },
            boxesFullscreen = boxes.state.page != OwnerBoxPage.LIST,
            ordersContent = { name -> OwnerOrdersRoute(name, orders) },
            ordersFullscreen = orders.state.page != OwnerOrderPage.LIST,
            employeesContent = { name, back -> EmployeeRoute(name, employees, back) },
            revenueContent = { name, payout -> com.foodrescue.app.dashboard.owner.OwnerRevenueTabs(entitlements, financeDetails) {
                RevenueRoute(name, revenue, store.state.banks, payout) } },
            revenueFullscreen = revenue.state.page != RevenuePage.OVERVIEW,
            summary = OwnerOverviewUiState(sold = orders.state.paidToday.sumOf { it.quantity },
                available = boxes.state.available, awaitingPickup = orders.state.count(OwnerOrderFilter.AWAITING_PICKUP),
                revenue = orders.state.paidToday.sumOf { it.total }))
    } else if (destination == Destinations.ADMIN) {
        val account = profile.email.trim().lowercase(Locale.ROOT)
        val factory = remember(account) { RepositoryModule.storeApplicationsViewModelFactory(account) }
        val applications: StoreApplicationsViewModel =
            viewModel(key = "admin.applications:$account", factory = factory)
        val complaintsFactory = remember(account) { RepositoryModule.adminComplaintsViewModelFactory(account) }
        val complaints: AdminComplaintsViewModel = viewModel(key = "admin.complaints:$account", factory = complaintsFactory)
        val refundsFactory = remember(account) { RepositoryModule.adminRefundsViewModelFactory(account) }
        val refunds: com.foodrescue.app.feature.refund.presentation.AdminRefundsViewModel =
            viewModel(key = "admin.refunds:$account", factory = refundsFactory)
        val supervisionFactory = remember(account) { RepositoryModule.storeSupervisionViewModelFactory(account) }
        val supervision: com.foodrescue.app.feature.store.presentation.StoreSupervisionViewModel =
            viewModel(key = "admin.supervision:$account", factory = supervisionFactory)
        val usersFactory = remember(account) { RepositoryModule.adminUsersViewModelFactory(account) }
        val users: AdminUsersViewModel = viewModel(key = "admin.users:$account", factory = usersFactory)
        val financeFactory = remember(account) { RepositoryModule.adminFinanceViewModelFactory(account) }
        val finance: com.foodrescue.app.feature.finance.presentation.AdminFinanceViewModel =
            viewModel(key = "admin.finance:$account", factory = financeFactory)
        val policyFactory = remember(account) { RepositoryModule.financialPolicyViewModelFactory(account) }
        val policy: com.foodrescue.app.feature.finance.presentation.FinancialPolicyViewModel =
            viewModel(key = "admin.policy:$account", factory = policyFactory)
        val cancellations = if (authRepository != null) viewModel<com.foodrescue.app.feature.order.presentation.AdminCancellationsViewModel>(
            key = "admin.cancellations:$account", factory = remember(account) { RepositoryModule.adminCancellationsViewModelFactory() }) else null
        val statistics = if (authRepository != null) viewModel<com.foodrescue.app.feature.finance.presentation.FinanceStatisticsViewModel>(
            key = "admin.statistics:$account", factory = remember(account) { RepositoryModule.financeStatisticsViewModelFactory() }) else null
        val payments = if (authRepository != null) viewModel<com.foodrescue.app.feature.finance.presentation.AdminPaymentsViewModel>(
            key = "admin.payments:$account", factory = remember(account) { RepositoryModule.adminPaymentsViewModelFactory() }) else null
        val storeChanges = if (authRepository != null) viewModel<com.foodrescue.app.feature.store.presentation.StoreChangeReviewViewModel>(
            key = "admin.storeChanges:$account", factory = remember(account) { RepositoryModule.storeChangeReviewViewModelFactory() }) else null
        DisposableEffect(applications, complaints, refunds, supervision, users, finance, policy, cancellations, storeChanges) {
            onDispose { applications.clear(); complaints.clear(); refunds.clear(); supervision.clear(); users.clear(); finance.clear(); policy.clear()
                cancellations?.clear(); storeChanges?.clear(); statistics?.clear(); payments?.clear() }
        }
        AdminRoute(account, applications, complaints,
            { applications.clear(); complaints.clear(); refunds.clear(); supervision.clear(); users.clear(); finance.clear(); policy.clear()
                cancellations?.clear(); storeChanges?.clear(); signOut() },
            modifier, refunds, supervision, users, finance, policy, notifications, cancellations, storeChanges, onChangePassword,
            statistics, payments, sessionsContent = authRepository?.let { repository ->
                { com.foodrescue.app.feature.auth.presentation.DeviceSessionsCard(repository) }
            })
    } else if (destination == Destinations.STAFF) {
        val account = profile.email.trim().lowercase(Locale.ROOT)
        val factory = remember(account) { RepositoryModule.staffPackingViewModelFactory(account) }
        val staff: StaffPackingViewModel = viewModel(key = "staff.packing:$account", factory = factory)
        val handoverFactory = remember(account) { RepositoryModule.staffHandoverViewModelFactory(account) }
        val handover: StaffHandoverViewModel = viewModel(key = "staff.handover:$account", factory = handoverFactory)
        val conditionFactory = remember(account) { RepositoryModule.staffBoxConditionViewModelFactory(account) }
        val condition: StaffBoxConditionViewModel = viewModel(key = "staff.condition:$account", factory = conditionFactory)
        val noShowFactory = remember(account) { RepositoryModule.staffNoShowViewModelFactory(account) }
        val noShow: StaffNoShowViewModel = viewModel(key = "staff.noShow:$account", factory = noShowFactory)
        DisposableEffect(staff, handover, condition, noShow) {
            onDispose { staff.clear(); handover.clear(); condition.clear(); noShow.clear() }
        }
        StaffRoute(staff, handover, condition, noShow, { staff.clear(); handover.clear(); condition.clear(); noShow.clear(); session.switchToCustomer() },
            { staff.clear(); handover.clear(); condition.clear(); noShow.clear(); signOut() }, modifier, notifications,
            onChangePassword = onChangePassword)
    }
}
