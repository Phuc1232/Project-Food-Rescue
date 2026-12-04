package com.foodrescue.app.dashboard.customer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.account.presentation.*
import com.foodrescue.app.core.designsystem.component.FoodRescueGlyph
import com.foodrescue.app.core.designsystem.component.FoodRescueIcon
import com.foodrescue.app.core.designsystem.component.FoodRescuePage
import com.foodrescue.app.core.designsystem.component.FoodRescueButton
import kotlinx.coroutines.launch
import com.foodrescue.app.core.common.LocationSource
import com.foodrescue.app.feature.discovery.presentation.map.CatalogStoreMapScreen
import com.foodrescue.app.feature.store.presentation.StoreDetailScreen
import com.foodrescue.app.feature.store.presentation.PublicStoreDetailScreen
import com.foodrescue.app.feature.surprisebox.presentation.SurpriseBoxDetailFooter
import com.foodrescue.app.feature.surprisebox.presentation.SurpriseBoxDetailScreen
import com.foodrescue.app.feature.order.presentation.*
import com.foodrescue.app.feature.order.domain.pickupCode
import com.foodrescue.app.feature.order.domain.OrderFilter
import com.foodrescue.app.feature.payment.presentation.PaymentScreen
import com.foodrescue.app.feature.payment.presentation.PaymentUiState
import com.foodrescue.app.feature.discovery.presentation.*
import com.foodrescue.app.feature.refund.presentation.RefundScreen
import com.foodrescue.app.feature.refund.presentation.RefundUiState
import com.foodrescue.app.feature.complaint.presentation.ComplaintViewModel
import com.foodrescue.app.feature.notification.presentation.*
import com.foodrescue.app.feature.notification.domain.NotificationTarget
import com.foodrescue.app.feature.staff.presentation.StaffInvitationsViewModel
import com.foodrescue.app.feature.staff.presentation.component.StaffInvitationsCard

private val NavigationSaver = Saver<CustomerNavigation, ArrayList<String>>(
    save = { arrayListOf(it.tab.toString()).apply { addAll(it.path) } },
    restore = { CustomerNavigation(it.first().toInt(), it.drop(1)) },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomerRoute(
    profile: CustomerProfile,
    onProfile: suspend (String, String) -> Boolean,
    onLogout: () -> Unit,
    vm: DiscoveryViewModel,
    booking: BookingViewModel,
    complaints: ComplaintViewModel,
    locationSource: LocationSource,
    modifier: Modifier = Modifier,
    onPartner: () -> Unit = {},
    isPartner: Boolean = false,
    onStaff: (() -> Unit)? = null,
    notifications: NotificationsViewModel? = null,
    invitations: StaffInvitationsViewModel? = null,
    /** Called after an invitation was accepted so the session can pick up the new staff role. */
    onInvitationAccepted: suspend () -> Unit = {},
    onChangePassword: (() -> Unit)? = null,
    auth: com.foodrescue.app.feature.auth.domain.AuthRepository? = null,
    onAvatarChanged: suspend () -> Unit = {},
) {
    var navigation by rememberSaveable(stateSaver = NavigationSaver) { mutableStateOf(CustomerNavigation()) }
    var modal by rememberSaveable { mutableStateOf<String?>(null) }
    var mapSelection by rememberSaveable { mutableStateOf<Int?>(null) }
    var viewport by rememberSaveable { mutableStateOf(emptyList<Double>()) }
    val pages = rememberSaveableStateHolder()
    val state = vm.state
    LaunchedEffect(state.point, locationSource) {
        val point = state.point ?: return@LaunchedEffect
        if (vm.state.gpsArea == null) vm.resolvedArea(point, locationSource.areaName(point))
    }
    val bookingState = booking.state
    val colors = MaterialTheme.colorScheme
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val window = LocalActivity.current?.window
    SideEffect {
        window?.let { WindowCompat.getInsetsController(it, it.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        } }
    }
    val back: () -> Unit = { navigation = navigation.back() }
    val open: (String) -> Unit = { keyboard?.hide(); navigation = navigation.open(it) }
    val sheet: (String) -> Unit = { keyboard?.hide(); modal = it }
    val boxId = navigation.current?.takeIf { it.startsWith("box:") }?.substringAfter(':')?.toIntOrNull()
    val storeId = navigation.current?.takeIf { it.startsWith("store:") }?.substringAfter(':')?.toIntOrNull()
    val selectedBox = state.catalog.find { it.id == boxId }
    val bookingId = navigation.current?.takeIf { it.startsWith("booking:") }?.substringAfter(':')?.toIntOrNull()
    val reservationId = navigation.current?.takeIf { it.startsWith("reservation:") }?.substringAfter(':')
    val reservation = bookingState.reservations.firstOrNull { it.id == reservationId }
    val paymentId = navigation.current?.takeIf { it.startsWith("payment:") }?.substringAfter(':')
    val paymentReservation = bookingState.reservations.firstOrNull { it.id == paymentId && it.cancelledAtMillis == null }
    val checkout = paymentReservation ?: reservation
    var celebrating by remember(profile.email) { mutableStateOf<String?>(null) }
    LaunchedEffect(checkout?.id, checkout?.serverStatus) {
        if (checkout != null && booking.consumeCelebration(checkout)) celebrating = checkout.id
    }
    if (checkout != null && celebrating == checkout.id) {
        OrderSuccessCelebration(checkout.quantity, checkout.boxSnapshot?.store.orEmpty()) {
            celebrating = null
            if (paymentId != null) navigation = navigation.back().open("reservation:" + checkout.id)
        }
    }
    val paymentBox = paymentReservation?.boxSnapshot ?: bookingState.catalog.firstOrNull { it.id == paymentReservation?.boxId }
    val cancelId = navigation.current?.takeIf { it.startsWith("cancel:") }?.substringAfter(':')
    val refundId = navigation.current?.takeIf { it.startsWith("refund:") }?.substringAfter(':')
    val showMap: (Int) -> Unit = { id ->
        val selectedStore = state.catalog.find { it.id == id }?.storeId
        mapSelection = state.mapPresentation.boxes.firstOrNull { it.storeId == selectedStore }?.id
        viewport = emptyList()
        open("map")
    }
    BackHandler(modal == null && (navigation.current != null || navigation.tab != 0), back)
    LaunchedEffect(boxId) { boxId?.let { vm.loadBox(it) } }
    LaunchedEffect(storeId) { storeId?.let { vm.loadStore(it) } }
    // Remote mode: server actions finish asynchronously and then ask to open their result page.
    val pendingOpen = booking.pendingOpen
    LaunchedEffect(pendingOpen) {
        val target = pendingOpen ?: return@LaunchedEffect
        val current = navigation.current
        navigation = when {
            current == target -> navigation
            target.startsWith("reservation:") && current?.startsWith("booking:") == true -> navigation.back().open(target)
            target.startsWith("refund:") && current?.startsWith("cancel:") == true -> navigation.back().open(target)
            else -> navigation.open(target)
        }
        booking.consumePendingOpen()
    }
    booking.notice?.let { message ->
        AlertDialog(onDismissRequest = booking::dismissNotice, confirmButton = { TextButton(booking::dismissNotice) { Text("Đã hiểu") } },
            text = { Text(message) })
    }

    val complaintDestination = navigation.current?.takeIf { it == "complaints" || it == "complaint-new" ||
        it.startsWith("complaint:") || it.startsWith("complaint-new:") || it.startsWith("complaint-supplement:") }
    val dataError = bookingState.dataError ?: state.dataError
    if (navigation.current == "notifications" && notifications != null) {
        NotificationsScreen(notifications.state, back, { item ->
            when (val target = notifications.select(item)) {
                is NotificationTarget.Complaint -> navigation = CustomerNavigation(3).open("complaints").open("complaint:${target.complaintId}")
                is NotificationTarget.Order -> navigation = CustomerNavigation(2).open("reservation:${target.orderId}")
                null -> Unit
            }
        }, notifications::loadMore, notifications::markAllRead, notifications::reload, modifier)
    } else if (dataError != null) {
        FoodRescuePage("Chưa tải được dữ liệu", back, modifier) {
            Text(dataError, color = colors.error)
            FoodRescueButton("Thử lại", { scope.launch { booking.restoreHistory(); vm.refreshPublicStores() } })
            if (isPartner) TextButton(onPartner) { Text("Về cửa hàng của tôi") }
            TextButton(onLogout) { Text("Đăng xuất") }
        }
    } else if (complaintDestination != null) {
        CustomerComplaintRoute(complaintDestination, complaints, bookingState, back, open,
            onSubmitted = { navigation = navigation.back().open("complaints").open("complaint:$it") },
            onOrders = { navigation = navigation.selectTab(2) }, modifier = modifier)
    } else if (navigation.current == "profile") {
        EditCustomerProfileScreen(profile, back, onProfile, phoneIsLocal = auth != null, onAvatarChanged = onAvatarChanged)
    } else if (cancelId != null) {
        if (booking.remoteOrders) LaunchedEffect(cancelId) { booking.loadCancellation(cancelId) }
        CancelOrderScreen(bookingState, cancelId, back, booking::chooseCancellationReason, booking::changeCancellationNote,
            onConfirm = { if (booking.cancelPaidOrder(cancelId)) navigation = navigation.back().open("refund:$cancelId") },
            onSupport = { open("complaint-new:$cancelId") }, modifier = modifier,
            review = if (booking.remoteOrders) CancellationReviewActions(booking.busy, { booking.loadCancellation(cancelId) },
                { booking.requestCancellationReview(cancelId) }, { booking.supplementCancellation(cancelId) },
                { booking.withdrawCancellation(cancelId) }, booking::addCancellationEvidence, booking::removeCancellationEvidence) else null)
    } else if (refundId != null) {
        val order = bookingState.reservations.firstOrNull { it.id == refundId }
        val refundState = order?.refund?.let { refund -> RefundUiState(refund, order.reference,
            (order.boxSnapshot ?: bookingState.catalog.firstOrNull { it.id == order.boxId })?.store ?: "Đơn hàng của bạn",
            order.quantity, order.total, bookingTimestamp(refund.requestedAtMillis), bookingTimestamp(refund.updatedAtMillis),
            order.cancellationReason?.label ?: "Hủy trước giờ nhận") }
        RefundScreen(refundState, back, { booking.retryRefund(refundId) },
            { navigation = navigation.selectTab(2).open("reservation:$refundId") },
            { open("complaint-new:$refundId") }, modifier)
    } else if (paymentId != null && paymentReservation?.payment != null && paymentBox != null) {
        PaymentScreen(PaymentUiState(paymentReservation.payment, paymentBox.store, paymentReservation.quantity,
            bookingDate(paymentReservation.pickup.startMillis) + "\n" + bookingHours(paymentReservation.pickup),
            paymentBox.location?.address ?: paymentBox.district, paymentReservation.remainingSeconds(bookingState.nowMillis),
            paymentReservation.pickupCode(bookingState.nowMillis), remoteOrder = paymentReservation.isRemote),
            back, onCheck = { booking.checkPayment(paymentId) },
            onOrders = {
                booking.selectFilter(OrderFilter.ALL)
                pages.removeState("tab:2")
                navigation = navigation.selectTab(2)
            },
            onRebook = {
                val held = booking.prepare(paymentReservation.boxId, reset = true)
                navigation = navigation.selectTab(2).open(if (held != null) "reservation:$held" else "booking:" + paymentReservation.boxId)
            }, modifier = modifier)
    } else if (bookingId != null) {
        BookingScreen(bookingState, back, booking::changeQuantity, booking::acceptPolicy,
            booking::chooseNextPickup, onConfirm = {
                booking.confirm()?.let { navigation = navigation.back().open("reservation:" + it) }
            }, modifier = modifier, onPreview = booking::loadPreview)
    } else if (reservationId != null) {
        ReservationScreen(reservation, reservation?.boxSnapshot ?: bookingState.catalog.firstOrNull { it.id == reservation?.boxId },
            bookingState.nowMillis, back,
            onExplore = { navigation = navigation.selectTab(0) },
            onRelease = { booking.release(reservationId) },
            onRebook = {
                reservation?.let {
                    val held = booking.prepare(it.boxId, reset = true)
                    navigation = navigation.back().open(if (held != null) "reservation:$held" else "booking:" + it.boxId)
                }
            }, onPayment = {
                if (booking.openPayment(reservationId)) open("payment:" + reservationId)
            }, onCancel = { booking.prepareCancellation(reservationId); open("cancel:$reservationId") },
            onRefund = { open("refund:$reservationId") }, onComplaint = { open("complaint-new:$reservationId") }, modifier = modifier)
    } else Scaffold(modifier = modifier.fillMaxSize().imePadding(), containerColor = colors.background, bottomBar = {
        if (navigation.current == null) {
            Surface(color = colors.surface, shadowElevation = 2.dp) {
                NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
                    val labels = listOf("Khám phá", "Tìm kiếm", "Đơn hàng", "Tài khoản")
                    val icons = listOf(FoodRescueIcon.COMPASS, FoodRescueIcon.SEARCH, FoodRescueIcon.RECEIPT, FoodRescueIcon.PERSON)
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(selected = navigation.tab == index, onClick = {
                            keyboard?.hide(); navigation = navigation.selectTab(index)
                        }, icon = { BadgedBox(badge = {
                            if (index == 3) notifications?.state?.badge?.let { Badge { Text(it) } }
                        }) { FoodRescueGlyph(icons[index]) } },
                            label = { Text(label, fontSize = 11.sp, lineHeight = 16.sp, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(selectedIconColor = colors.primary,
                                selectedTextColor = colors.primary, indicatorColor = colors.primaryContainer))
                    }
                }
            }
        } else if (selectedBox != null) {
            SurpriseBoxDetailFooter(selectedBox, bookingState.activeFor(selectedBox.id) != null) {
                val held = booking.prepare(selectedBox.id)
                open(if (held != null) "reservation:" + held else "booking:" + selectedBox.id)
            }
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            pages.SaveableStateProvider(navigation.current ?: "tab:${navigation.tab}") {
                when {
                    selectedBox != null -> SurpriseBoxDetailScreen(selectedBox, back, { showMap(selectedBox.id) },
                        { open("store:" + selectedBox.storeId) })
                    boxId != null -> FoodRescuePage("Hộp đã ngừng mở bán", back) {
                        Text("Đợt bán này hiện không nhận thêm đơn. Bạn có thể chọn hộp khác.")
                        TextButton({ navigation = navigation.selectTab(0) }) { Text("Khám phá hộp") }
                    }
                    storeId != null && state.publicStores.any { it.id == storeId } -> PublicStoreDetailScreen(
                        state.publicStores.first { it.id == storeId }, back, {
                            vm.district("TP. Hồ Chí Minh"); vm.reset()
                            mapSelection = vm.state.mapPresentation.boxes.firstOrNull { it.storeId == storeId }?.id ?: storeId
                            viewport = emptyList(); open("map")
                        }, state.catalog.filter { it.storeId == storeId }, { open("box:$it") })
                    storeId != null -> StoreDetailScreen(state.catalog.filter { it.storeId == storeId }, back,
                        { open("box:$it") }, { state.catalog.firstOrNull { it.storeId == storeId }?.let { showMap(it.id) } })
                    navigation.current == "map" -> {
                        LaunchedEffect(vm) { vm.refreshPublicStores(force = true) }
                        CatalogStoreMapScreen(state.mapPresentation, mapSelection, viewport,
                            { mapSelection = it }, { viewport = it; vm.mapViewport(it) }, back, { sheet("filters") }, { sheet("area") },
                            { id -> open("store:$id") }, vm::reset)
                    }
                    navigation.tab in 0..1 -> {
                        val presentation = if (navigation.tab == 0) state.presentation.copy(storeResults = false, total = state.boxes.size.toLong()) else state.presentation
                        CatalogDiscoveryScreen(presentation, navigation.tab == 1, vm::search,
                            { navigation = navigation.selectTab(1) }, { sheet("filters") }, { sheet("area") },
                            { open("map") }, { open("box:$it") }, vm::reset, vm::kind,
                            { open("store:$it") })
                    }
                    navigation.tab == 2 -> CustomerOrdersScreen(bookingState,
                        { open("reservation:" + it) }, { navigation = navigation.selectTab(0) }, booking::selectFilter)
                    else -> CustomerProfileScreen(profile, { open("profile") }, { navigation = navigation.selectTab(2) }, { open("complaints") }, {
                        onLogout()
                    }, onPartner, isPartner, onStaff, notificationBadge = notifications?.state?.badge,
                        onNotifications = if (notifications?.state?.available == true) ({ open("notifications") }) else null,
                        onAvatarChanged = onAvatarChanged, onChangePassword = onChangePassword, extra = {
                        if (auth != null) com.foodrescue.app.feature.auth.presentation.DeviceSessionsCard(auth, onLogout)
                        if (invitations != null) {
                            LaunchedEffect(invitations) { invitations.refresh() }
                            val invited = invitations.state
                            StaffInvitationsCard(invited.invitations, invited.answering, invited.error,
                                { id, accept -> invitations.respond(id, accept, onInvitationAccepted) })
                            invited.notice?.let { message ->
                                AlertDialog(onDismissRequest = invitations::consumeNotice, text = { Text(message) },
                                    confirmButton = { TextButton(invitations::consumeNotice) { Text("Đã hiểu") } })
                            }
                        }
                    })
                }
            }
        }
    }
    if (modal != null) ModalBottomSheet(onDismissRequest = { modal = null },
        sheetGesturesEnabled = modal != "filters",
        dragHandle = if (modal == "filters") null else ({ BottomSheetDefaults.DragHandle() }),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        when (modal) {
            "filters" -> FilterSheet(state, onClose = { modal = null }) { vm.filters(it); modal = null }
            "area" -> CustomerAreaSheet(state, locationSource,
                { vm.district(it); viewport = emptyList(); modal = null },
                { vm.location(it); viewport = emptyList(); modal = null },
                onClearLocation = { vm.clearLocation(); viewport = emptyList(); modal = null })
        }
    }
}
