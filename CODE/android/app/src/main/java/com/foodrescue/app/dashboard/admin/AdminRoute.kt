package com.foodrescue.app.dashboard.admin

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.feature.store.presentation.*
import com.foodrescue.app.feature.complaint.presentation.*
import com.foodrescue.app.feature.refund.presentation.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.foodrescue.app.feature.account.presentation.*
import com.foodrescue.app.feature.finance.presentation.*
import com.foodrescue.app.feature.notification.presentation.*
import com.foodrescue.app.feature.notification.presentation.component.NotificationBell
import com.foodrescue.app.feature.notification.domain.NotificationTarget
import com.foodrescue.app.feature.order.presentation.AdminCancellationsScreen
import com.foodrescue.app.feature.order.presentation.AdminCancellationsViewModel

internal enum class AdminStoresTab(val label: String) { APPLICATIONS("Xét duyệt"), SUPERVISION("Giám sát"), CHANGES("Đổi thông tin") }
internal enum class AdminCasesTab(val label: String) { COMPLAINTS("Khiếu nại"), CANCELLATIONS("Yêu cầu hủy") }

internal enum class AdminFinanceTab(val label: String) { STATS("Thống kê"), REFUNDS("Hoàn tiền"), PAYMENTS("Giao dịch"),
    SETTLEMENTS("Đối soát"), POLICY("Chính sách") }

internal enum class AdminTab(val label: String, val icon: FoodRescueIcon, val available: Boolean = false) {
    OVERVIEW("Tổng quan", FoodRescueIcon.HOME, true), STORES("Cửa hàng", FoodRescueIcon.STORE, true),
    CASES("Xử lý", FoodRescueIcon.RECEIPT, true), FINANCE("Tài chính", FoodRescueIcon.BANK, true), USERS("Người dùng", FoodRescueIcon.PEOPLE, true),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdminRoute(email: String, vm: StoreApplicationsViewModel, complaints: AdminComplaintsViewModel,
    onLogout: () -> Unit, modifier: Modifier = Modifier, refunds: AdminRefundsViewModel? = null,
    supervision: StoreSupervisionViewModel? = null, users: AdminUsersViewModel? = null,
    settlements: AdminFinanceViewModel? = null, policy: FinancialPolicyViewModel? = null,
    notifications: NotificationsViewModel? = null, cancellations: AdminCancellationsViewModel? = null,
    storeChanges: StoreChangeReviewViewModel? = null, onChangePassword: (() -> Unit)? = null,
    statistics: FinanceStatisticsViewModel? = null, payments: AdminPaymentsViewModel? = null,
    sessionsContent: (@Composable () -> Unit)? = null) {
    val state = vm.state
    val cases = complaints.state
    val finance = refunds?.state
    val supervisionState = supervision?.state
    val people = users?.state
    val settlementState = settlements?.state
    val policyState = policy?.state
    var financeTab by rememberSaveable { mutableStateOf(AdminFinanceTab.REFUNDS) }
    var storesTab by rememberSaveable { mutableStateOf(AdminStoresTab.APPLICATIONS) }
    val supervising = storesTab == AdminStoresTab.SUPERVISION
    var casesTab by rememberSaveable { mutableStateOf(AdminCasesTab.COMPLAINTS) }
    var tab by rememberSaveable { mutableStateOf(AdminTab.OVERVIEW) }
    var showAccount by rememberSaveable { mutableStateOf(false) }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var showNotes by rememberSaveable { mutableStateOf(false) }
    var showMap by rememberSaveable(state.selectedKey) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val window = LocalActivity.current?.window
    LaunchedEffect(settlements, policy, lifecycle, tab, financeTab) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (tab == AdminTab.FINANCE) when (financeTab) {
            AdminFinanceTab.SETTLEMENTS -> settlements?.refresh()
            AdminFinanceTab.POLICY -> policy?.refresh()
            AdminFinanceTab.STATS -> statistics?.refresh()
            AdminFinanceTab.PAYMENTS -> payments?.refresh()
            AdminFinanceTab.REFUNDS -> Unit
        }
    } }
    LaunchedEffect(settlementState?.notice) { settlementState?.notice?.let { snackbar.showSnackbar(it); settlements.consumeNotice() } }
    LaunchedEffect(payments?.state?.notice) { payments?.state?.notice?.let { snackbar.showSnackbar(it); payments.consumeNotice() } }
    LaunchedEffect(policyState?.notice) { policyState?.notice?.let { snackbar.showSnackbar(it); policy.consumeNotice() } }
    SideEffect { window?.let { WindowCompat.getInsetsController(it, it.decorView).apply {
        isAppearanceLightStatusBars = true; isAppearanceLightNavigationBars = true
    } } }
    LaunchedEffect(users, lifecycle, tab) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (tab == AdminTab.USERS) users?.refresh()
    } }
    LaunchedEffect(people?.notice) { people?.notice?.let { snackbar.showSnackbar(it); users.consumeNotice() } }
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.refresh() } }
    LaunchedEffect(complaints, lifecycle, tab) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { complaints.refresh() } }
    LaunchedEffect(supervision, lifecycle, tab, supervising) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (tab == AdminTab.STORES && supervising) supervision?.refresh()
    } }
    LaunchedEffect(storeChanges, lifecycle, tab, storesTab) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (tab == AdminTab.STORES && storesTab == AdminStoresTab.CHANGES) storeChanges?.refresh()
    } }
    LaunchedEffect(cancellations, lifecycle, tab, casesTab) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (tab == AdminTab.CASES && casesTab == AdminCasesTab.CANCELLATIONS) cancellations?.refresh()
    } }
    LaunchedEffect(storeChanges?.state?.notice) { storeChanges?.state?.notice?.let { snackbar.showSnackbar(it); storeChanges.consumeNotice() } }
    LaunchedEffect(cancellations?.state?.notice) { cancellations?.state?.notice?.let { snackbar.showSnackbar(it); cancellations.consumeNotice() } }
    LaunchedEffect(supervisionState?.notice) { supervisionState?.notice?.let { snackbar.showSnackbar(it); supervision.consumeNotice() } }
    LaunchedEffect(refunds, lifecycle, tab, financeTab) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        if (tab == AdminTab.FINANCE && financeTab == AdminFinanceTab.REFUNDS && refunds != null) while (true) { refunds.refresh(); delay(3_000) }
    } }
    LaunchedEffect(finance?.notice) { finance?.notice?.let { snackbar.showSnackbar(it); refunds.consumeNotice() } }
    LaunchedEffect(state.notice) { state.notice?.let { snackbar.showSnackbar(it); vm.consumeNotice() } }
    LaunchedEffect(cases.notice) { cases.notice?.let { snackbar.showSnackbar(it); complaints.consumeNotice() } }
    val canLeave = !state.busy && !cases.busy && finance?.busy != true && supervisionState?.busy != true &&
        people?.busy != true && settlementState?.busy != true && policyState?.busy != true
    val back: () -> Unit = { if (canLeave) {
        if (policyState?.draft != null) policy.back()
        else if (settlementState?.draft != null || settlementState?.selectedKey != null) settlements.back()
        else if (people?.selectedKey != null) users.back()
        else if (supervisionState?.selectedKey != null) supervision.back()
        else if (finance?.selectedKey != null) refunds.back()
        else if (cases.selectedKey != null) complaints.back()
        else if (showMap) showMap = false else if (state.selectedKey != null) vm.back() else tab = AdminTab.OVERVIEW
    } }
    BackHandler(state.selectedKey != null || cases.selectedKey != null || finance?.selectedKey != null || supervisionState?.selectedKey != null || people?.selectedKey != null || settlementState?.selectedKey != null || settlementState?.draft != null || policyState?.draft != null || tab != AdminTab.OVERVIEW, back)
    BackHandler(showNotes) { showNotes = false }
    Box(modifier.fillMaxSize()) {
        val selected = state.selected
        val detail = supervisionState?.detail
        val box = detail?.boxes?.find { it.id == supervisionState.boxId }
        val menuItem = detail?.menu?.items?.find { it.id == supervisionState.menuId }
        when {
            showNotes && notifications != null -> NotificationsScreen(notifications.state, { showNotes = false }, { item ->
                when (val target = notifications.select(item)) {
                    is NotificationTarget.Complaint -> {
                        showNotes = false; tab = AdminTab.CASES
                        cases.cases.find { it.complaint.id == target.complaintId }?.key?.let(complaints::open)
                    }
                    else -> if (item.code.startsWith("REFUND_")) {
                        showNotes = false; tab = AdminTab.FINANCE; financeTab = AdminFinanceTab.REFUNDS
                    }
                }
            }, notifications::loadMore, notifications::markAllRead, notifications::reload)
            policyState?.draft != null -> FinancialPolicyEditorScreen(policyState, back, policy::change, policy::review, policy::confirm, policy::dismiss)
            settlementState?.draft != null -> AdminSettlementDraftScreen(settlementState, back, settlements::draftStore,
                settlements::draftStart, settlements::draftEnd, settlements::submitDraft)
            settlementState?.selected != null && settlementState.decision != null -> AdminSettlementDecisionScreen(settlementState, back,
                settlements::reason, settlements::reference, settlements::review, settlements::confirm, settlements::dismiss,
                onTransferredAt = settlements::transferredAt, onEvidence = settlements::evidence)
            settlementState?.selected != null -> AdminSettlementDetailScreen(settlementState, back, settlements::prepare, settlements::refresh,
                onRebuild = settlements::rebuild)
            people?.selected != null && people.draft != null -> AdminUserDecisionScreen(people, back, users::reason,
                users::review, users::confirm, users::dismiss, onOutstandingPlan = users::outstandingPlan)
            people?.selected != null -> AdminUserDetailScreen(people, back, users::prepare, users::refresh)
            supervisionState?.draft != null -> StoreRestrictionDecisionScreen(supervisionState, back,
                supervision::note, supervision::review, supervision::confirm, supervision::dismiss, onExistingOrderHandling = supervision::existingOrderHandling)
            box != null -> SupervisedPackedBoxScreen(box, detail, back, busy = supervisionState.busy, error = supervisionState.error,
                onBlock = supervision::blockBox)
            menuItem != null -> SupervisedMenuItemScreen(menuItem, back, audit = detail.priceAudits[menuItem.id])
            supervisionState?.selectedKey != null -> StoreSupervisionDetailScreen(supervisionState, back,
                supervision::section, supervision::prepare, supervision::openBox, supervision::openMenu, supervision::refresh,
                onAuditFilter = supervision::auditFilter, onAuditReload = supervision::loadAudit)
            finance?.selected != null && finance.approve != null -> AdminRefundDecisionScreen(finance, back, refunds::note,
                refunds::review, refunds::confirm, refunds::dismiss)
            finance?.selected != null && finance.transferAction != null -> AdminRefundTransferScreen(finance, back, refunds::bankTransactionId,
                refunds::transferredAt, refunds::evidence, refunds::note, refunds::reviewTransfer, refunds::submitTransfer, refunds::dismiss)
            finance?.selected != null -> AdminRefundDetailScreen(finance, back, refunds::prepare, refunds::refresh,
                onTransfer = refunds::prepareTransfer, loadRecipient = refunds::recipient, reviewRecipient = refunds::reviewRecipient)
            cases.selected != null && cases.decision != null -> AdminComplaintDecisionScreen(cases, back, complaints::decide,
                complaints::note, complaints::amount, complaints::prepareConfirmation, complaints::confirm, complaints::dismissConfirmation, complaints::liability)
            cases.selected != null -> AdminComplaintDetailScreen(cases, back, complaints::receive, complaints::decide, complaints::refresh,
                onClose = complaints::close)
            showMap && selected != null -> StoreApplicationMapScreen(selected, { showMap = false })
            state.decision != null && selected != null -> StoreApplicationDecisionScreen(state, vm::note,
                vm::cancelDecision, vm::prepareConfirmation, vm::confirm, vm::dismissConfirmation)
            selected != null -> StoreApplicationDetailScreen(selected, state.busy, state.error, back, vm::decide,
                { showMap = true }, vm::refresh)
            else -> AdminShell(tab, { tab = it }, { showAccount = true },
                notifications = notifications, onNotifications = { showNotes = true }) {
                when (tab) {
                    AdminTab.OVERVIEW -> AdminOverviewScreen(state, { vm.filter(it); storesTab = AdminStoresTab.APPLICATIONS; tab = AdminTab.STORES },
                        { vm.open(it) }, { vm.refresh(); complaints.refresh() }, complaintSummary = {
                            AdminComplaintOverviewCard(cases, { tab = AdminTab.CASES }, complaints::refresh)
                        })
                    AdminTab.STORES -> Column(Modifier.fillMaxSize()) {
                        if (supervision != null || storeChanges != null) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminStoresTab.entries.filter { it == AdminStoresTab.APPLICATIONS || (it == AdminStoresTab.SUPERVISION && supervision != null) ||
                                (it == AdminStoresTab.CHANGES && storeChanges != null) }.forEach { section ->
                                FilterChip(storesTab == section, {
                                    storesTab = section; if (section == AdminStoresTab.APPLICATIONS) vm.refresh()
                                }, label = { Text(section.label + if (section == AdminStoresTab.CHANGES && (storeChanges?.state?.pendingCount ?: 0) > 0)
                                    " (${storeChanges?.state?.pendingCount})" else "") })
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            val changes = storeChanges
                            if (supervising && supervisionState != null) StoreSupervisionScreen(supervisionState,
                                supervision::search, supervision::filter, supervision::open, supervision::refresh)
                            else if (storesTab == AdminStoresTab.CHANGES && changes != null) StoreChangeReviewScreen(changes.state,
                                changes::pendingOnly, changes::open, changes::back, changes::prepare, changes::reason, changes::submit,
                                { scope.launch { changes.refresh() } })
                            else StoreApplicationsScreen(state, vm::search, vm::filter, vm::open, vm::refresh)
                        }
                    }
                    AdminTab.CASES -> Column(Modifier.fillMaxSize()) {
                        if (cancellations != null) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminCasesTab.entries.forEach { section -> FilterChip(casesTab == section, { casesTab = section },
                                label = { Text(section.label + if (section == AdminCasesTab.CANCELLATIONS && cancellations.state.openCount > 0)
                                    " (${cancellations.state.openCount})" else "") }) }
                        }
                        Box(Modifier.weight(1f)) {
                            if (casesTab == AdminCasesTab.CANCELLATIONS && cancellations != null)
                                AdminCancellationsScreen(cancellations, { scope.launch { cancellations.refresh() } })
                            else AdminComplaintsScreen(cases, complaints::search, complaints::filter, complaints::open, complaints::refresh)
                        }
                    }
                    AdminTab.FINANCE -> Column(Modifier.fillMaxSize()) {
                        if (settlements != null && policy != null) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AdminFinanceTab.entries.filter { (it != AdminFinanceTab.STATS || statistics != null) &&
                                (it != AdminFinanceTab.PAYMENTS || payments != null) }.forEach { section -> FilterChip(financeTab == section,
                                { financeTab = section }, label = { Text(section.label) }) }
                        }
                        Box(Modifier.weight(1f)) { when (financeTab) {
                            AdminFinanceTab.REFUNDS -> if (refunds != null && finance != null) AdminRefundsScreen(finance,
                                refunds::search, refunds::filter, refunds::open, refunds::refresh)
                            AdminFinanceTab.SETTLEMENTS -> if (settlements != null && settlementState != null) AdminSettlementsScreen(
                                settlementState, settlements::search, settlements::filter, settlements::open, settlements::refresh,
                                onCreate = settlements::startDraft)
                            AdminFinanceTab.POLICY -> if (policy != null && policyState != null) FinancialPolicyScreen(policyState, policy::edit, policy::refresh)
                            AdminFinanceTab.STATS -> if (statistics != null) FinanceStatisticsScreen(statistics.state, statistics::period,
                                statistics::store, statistics::refresh)
                            AdminFinanceTab.PAYMENTS -> if (payments != null) AdminPaymentsScreen(payments)
                        } }
                    }
                    AdminTab.USERS -> if (users != null && people != null) AdminUsersScreen(people,
                        users::search, users::role, users::status, users::open, users::refresh)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 110.dp))
    }
    if (showAccount) ModalBottomSheet(onDismissRequest = { showAccount = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tài khoản quản trị viên", style = MaterialTheme.typography.titleLarge)
            Text(email, style = MaterialTheme.typography.bodyMedium)
            sessionsContent?.invoke()
            if (onChangePassword != null) TextButton({ showAccount = false; onChangePassword() }) { Text("Đổi mật khẩu") }
            OutlinedButton({ confirmLogout = true }, Modifier.fillMaxWidth(), enabled = canLeave) {
                Text("Đăng xuất khỏi thiết bị này")
            }
        }
    }
    if (confirmLogout) AlertDialog(onDismissRequest = { confirmLogout = false },
        title = { Text("Đăng xuất tài khoản quản trị trên thiết bị này?") },
        dismissButton = { TextButton({ confirmLogout = false }) { Text("Ở lại") } },
        confirmButton = { TextButton({
            confirmLogout = false
            showAccount = false
            onLogout()
        }, enabled = canLeave) { Text("Đăng xuất") } })
}

@Composable
internal fun AdminShell(tab: AdminTab, onTab: (AdminTab) -> Unit, onAccount: () -> Unit,
    modifier: Modifier = Modifier, notifications: NotificationsViewModel? = null, onNotifications: () -> Unit = {},
    content: @Composable () -> Unit) {
    Scaffold(modifier, containerColor = MaterialTheme.colorScheme.background, topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FoodRescueBrand()
            Spacer(Modifier.weight(1f))
            TextButton(onAccount, modifier = Modifier.semantics { contentDescription = "Tài khoản quản trị viên" }) {
                Text("Tài khoản")
                FoodRescueGlyph(FoodRescueIcon.CHEVRON, Modifier.size(16.dp))
            }
            if (notifications?.state?.available == true) NotificationBell(notifications.state.badge, onNotifications)
        }
    }, bottomBar = { NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        AdminTab.entries.forEach { item -> NavigationBarItem(selected = item == tab, onClick = { onTab(item) }, enabled = item.available,
            icon = { FoodRescueGlyph(item.icon) }, label = { Text(item.label, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center) },
            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary)) }
    } }) { padding -> Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { content() } }
}
