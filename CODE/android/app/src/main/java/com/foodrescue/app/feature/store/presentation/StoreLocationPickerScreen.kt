package com.foodrescue.app.feature.store.presentation

import com.foodrescue.app.core.common.AddressMatch
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.common.LocationSource
import com.foodrescue.geography.WardPinStatus
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.core.designsystem.component.map.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun StoreLocationPickerRoute(initialPoint: GeoPoint?, address: String, source: LocationSource,
    onBack: () -> Unit, onConfirm: (GeoPoint) -> Unit, street: String = "", ward: String = "",
    district: String = "", onEditAddress: () -> Unit = onBack,
    onPreviewPin: ((GeoPoint) -> Unit)? = null, pinCheck: WardPinCheck? = null, onRetryPin: () -> Unit = {}) {
    val savedPin = initialPoint?.takeIf { it.latitude in -85.0..85.0 }
    var seed by rememberSaveable(address) { mutableStateOf(savedPin?.let { listOf(it.latitude, it.longitude) }) }
    var exact by rememberSaveable(address) { mutableStateOf(savedPin != null) }
    var selected by rememberSaveable(address) { mutableStateOf(savedPin != null) }
    var notice by rememberSaveable(address) { mutableStateOf<String?>(null) }
    var matches by remember(address) { mutableStateOf<StoreAddressResults?>(null) }
    var seedMatch by remember(address) { mutableStateOf<AddressMatch?>(null) }
    fun choose(match: AddressMatch?) {
        val point = match?.point
        seedMatch = match
        val precise = match != null && matches?.areaOnly != true && matchesHouse(street, ward, match, district)
        exact = precise
        selected = precise || (onPreviewPin != null && match != null && matches?.areaOnly == false)
        notice = when {
            match == null -> "Chưa tìm được địa chỉ. Chạm hoặc kéo bản đồ để chọn cửa hàng."
            matches?.areaOnly == true -> "Mới xác định được khu vực ${ward.ifBlank { district }}. Hãy chạm đúng vị trí cửa hàng."
            precise -> null
            else -> "Vị trí gần đúng. Chạm hoặc kéo bản đồ đến đúng cửa hàng."
        }
        seed = listOf(point?.latitude ?: 10.777, point?.longitude ?: 106.699)
    }
    LaunchedEffect(address) {
        if (seed != null) return@LaunchedEffect
        val candidates = try { findStoreAddresses(source, street, ward, district) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { StoreAddressResults(emptyList()) }
        if (seed != null) return@LaunchedEffect
        matches = candidates
        if (candidates.matches.size <= 1) choose(candidates.matches.firstOrNull())
    }
    val center = seed
    if (center == null) {
        FoodRescuePage("Vị trí cửa hàng", onBack) {
            Text(address)
            if (matches == null) {
                CircularProgressIndicator()
                Text("Đang tìm địa chỉ…")
            } else {
                Text("Chọn địa chỉ phù hợp")
                matches?.matches.orEmpty().forEach { match ->
                    OutlinedButton(onClick = { choose(match) }, modifier = Modifier.fillMaxWidth()) { Text(match.label) }
                }
            }
            TextButton(onClick = { choose(null) }) { Text("Tự ghim trên bản đồ") }
        }
        return
    }
    StorePinRoute(GeoPoint(center[0], center[1]), address, source, exact, notice, onBack, onConfirm,
        street, ward, district, seedMatch, onEditAddress, selected, onPreviewPin, pinCheck, onRetryPin)
}

@Composable
private fun StorePinRoute(initialPoint: GeoPoint, address: String, source: LocationSource,
    exact: Boolean, notice: String?, onBack: () -> Unit, onConfirm: (GeoPoint) -> Unit, street: String,
    ward: String, district: String, seedMatch: AddressMatch?, onEditAddress: () -> Unit, selected: Boolean,
    onPreviewPin: ((GeoPoint) -> Unit)?, pinCheck: WardPinCheck?, onRetryPin: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var viewport by rememberSaveable { mutableStateOf(listOf(initialPoint.latitude,
        initialPoint.longitude, if (exact) 17.0 else 15.0, 0.0)) }
    var pinSelected by rememberSaveable { mutableStateOf(selected) }
    var gpsPoint by remember { mutableStateOf<GeoPoint?>(null) }
    var locateRequest by remember { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var load by remember { mutableStateOf(MapLoadState.LOADING) }
    var moving by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf(notice) }
    var settings by remember { mutableStateOf<String?>(null) }
    fun locate() {
        if (locating) return
        locating = true
        message = null
        settings = null
        scope.launch {
            try {
                if (!source.isEnabled()) {
                    message = "Vị trí đang tắt. Bạn có thể bật vị trí hoặc tự ghim trên bản đồ."
                    settings = Settings.ACTION_LOCATION_SOURCE_SETTINGS
                } else {
                    val point = source.currentPoint()
                    if (point == null || point.latitude !in -85.0..85.0) {
                        message = "Chưa lấy được vị trí. Thử lại hoặc tự ghim trên bản đồ."
                    } else {
                        pinSelected = true
                        gpsPoint = point
                        locateRequest++
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
                            message = "Đang dùng vị trí gần đúng. Điều chỉnh ghim đến đúng cửa hàng."
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: SecurityException) {
                message = "Chưa có quyền vị trí. Bạn vẫn có thể tự ghim trên bản đồ."
                settings = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            } catch (_: Exception) { message = "Chưa lấy được vị trí. Bạn vẫn có thể tự ghim trên bản đồ."
            } finally { locating = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) locate() else {
            message = "Chưa có quyền vị trí. Bạn vẫn có thể tự ghim trên bản đồ."
            settings = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        }
    }
    LaunchedEffect(retry) { delay(20_000); if (load == MapLoadState.LOADING) load = MapLoadState.ERROR }
    val validPoint = viewport[0] in -85.0..85.0 && viewport[1] in -180.0..180.0
    val point = if (validPoint) GeoPoint(viewport[0], viewport[1]) else null
    var estimate by remember(point) { mutableStateOf<AddressMatch?>(null) }
    var checked by remember(point) { mutableStateOf(false) }
    var manualConfirm by remember(point) { mutableStateOf(false) }
    val registration = onPreviewPin != null
    LaunchedEffect(point, moving, pinSelected, load, registration) {
        if (!moving && point != null && pinSelected && load == MapLoadState.READY) onPreviewPin?.invoke(point)
    }
    val currentCheck = pinCheck?.takeIf { it.point == point && it.ward.name == ward }
    LaunchedEffect(source, point, moving, load, pinSelected) {
        if (moving || point == null || load != MapLoadState.READY || !pinSelected || checked) return@LaunchedEffect
        delay(300)
        val reverse = try { source.addressAt(point) } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        estimate = reverse ?: seedMatch?.takeIf {
            kotlin.math.abs(it.point.latitude - point.latitude) < 0.000001 &&
                kotlin.math.abs(it.point.longitude - point.longitude) < 0.000001
        }
        checked = true
    }
    val mismatch = estimate?.takeUnless { it.sameWard(ward) }?.reportedWard()
    val verified = if (registration) currentCheck?.result?.status == WardPinStatus.MATCH else checked
    val ready = load == MapLoadState.READY && !moving && !locating && validPoint && pinSelected && verified
    if (manualConfirm && ready && point != null) AlertDialog(onDismissRequest = { manualConfirm = false },
        title = { Text("Xác nhận ghim thủ công?") },
        text = { Text("Bản đồ chưa xác minh được địa chỉ này. Bạn xác nhận ghim đang ở đúng cửa hàng?") },
        dismissButton = { TextButton({ manualConfirm = false }) { Text("Chỉnh ghim") } },
        confirmButton = { TextButton({ manualConfirm = false; onConfirm(point) }) { Text("Ghim đúng cửa hàng") } })
    StoreLocationPickerScreen(address, load, moving || !validPoint || !pinSelected || !verified, locating,
        if (!validPoint) "Di chuyển ghim về vùng bản đồ được hỗ trợ."
        else if (registration && !moving && pinSelected && currentCheck?.result?.status != WardPinStatus.MISMATCH)
            currentCheck?.message ?: "Đang kiểm tra phạm vi phường…"
        else message, onBack,
        onLocate = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        },
        onSettings = settings?.let { action -> { runCatching {
            context.startActivity(Intent(action).apply {
                if (action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) data = "package:${context.packageName}".toUri()
            })
        }; Unit } },
        onRetry = { load = MapLoadState.LOADING; moving = false; retry++ },
        onConfirm = {
            if (ready && point != null) {
                if (registration || estimate?.let { matchesHouse(street, ward, it, district) } == true) onConfirm(point)
                else manualConfirm = true
            }
        },
        estimateLabel = when {
            moving || !pinSelected -> "Chọn điểm trên bản đồ"
            !checked -> "Đang tra địa chỉ…"
            else -> estimate?.label ?: "Chưa xác định được địa chỉ tại ghim"
        },
        wardWarning = if (registration) currentCheck?.takeIf { pinSelected && !moving && it.result?.status == WardPinStatus.MISMATCH }?.message
            else mismatch?.takeIf { pinSelected && !moving }?.let { "Bản đồ ghi $it. Hồ sơ ghi $ward." },
        onRetryPin = onRetryPin.takeIf { registration && pinSelected && !moving && currentCheck?.result?.status == WardPinStatus.UNKNOWN },
        onAdjust = { pinSelected = false; message = "Chạm hoặc kéo bản đồ đến đúng cửa hàng." },
        onEditAddress = onEditAddress,
        mapContent = { modifier -> NativeLocationMap(emptyList(), null, 0, retry, 0, 0, viewport,
            {}, { viewport = it }, { load = it }, modifier, customerPoint = gpsPoint,
            locateRequest = locateRequest, mode = LocationMapMode.PICK, onMoving = { moving = it }, onPick = { pinSelected = true; message = null }) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StoreLocationPickerScreen(address: String, load: MapLoadState, moving: Boolean, locating: Boolean,
    message: String?, onBack: () -> Unit, onLocate: () -> Unit, onSettings: (() -> Unit)?, onRetry: () -> Unit,
    onConfirm: () -> Unit, mapContent: @Composable (Modifier) -> Unit, modifier: Modifier = Modifier,
    estimateLabel: String? = null, wardWarning: String? = null, onAdjust: () -> Unit = {}, onEditAddress: () -> Unit = {},
    onRetryPin: (() -> Unit)? = null) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscape = maxWidth > maxHeight
        val detailsWidth = maxWidth * .42f
        val details: @Composable () -> Unit = {
            PickerDetails(address, message, onSettings, onConfirm,
                load == MapLoadState.READY && !moving && !locating, estimateLabel, wardWarning, onAdjust, onEditAddress, onRetryPin)
        }
        Scaffold(topBar = { TopAppBar(title = { Text("Vị trí cửa hàng") }, navigationIcon = {
            IconButton(onClick = onBack) { FoodRescueGlyph(FoodRescueIcon.BACK, description = "Quay lại hồ sơ") }
        }) }, bottomBar = {
            if (!landscape) Surface(shadowElevation = 6.dp) {
                Box(Modifier.navigationBarsPadding().heightIn(max = maxHeight * .49f).verticalScroll(rememberScrollState())) { details() }
            }
        }) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            mapContent(Modifier.fillMaxSize())
            if (load == MapLoadState.READY) FoodRescueGlyph(FoodRescueIcon.PIN,
                Modifier.align(Alignment.Center).offset(y = (-20).dp).size(44.dp), tint = MaterialTheme.colorScheme.primary)
            Surface(Modifier.align(Alignment.TopEnd).padding(12.dp), shape = MaterialTheme.shapes.large, shadowElevation = 3.dp) {
                TextButton(onClick = onLocate, enabled = !locating && load == MapLoadState.READY) {
                    if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(if (locating) "Đang định vị…" else "Vị trí hiện tại", Modifier.padding(horizontal = 6.dp))
                }
            }
            if (load != MapLoadState.READY) Surface(Modifier.align(Alignment.Center).padding(24.dp),
                shape = MaterialTheme.shapes.large, shadowElevation = 3.dp) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (load == MapLoadState.LOADING) { CircularProgressIndicator(); Text("Đang tải bản đồ…") }
                    else { Text("Chưa tải được bản đồ"); TextButton(onClick = onRetry) { Text("Thử lại") } }
                }
            }
        }
        if (landscape) Surface(Modifier.width(detailsWidth).fillMaxHeight(), shadowElevation = 6.dp) {
            Box(Modifier.verticalScroll(rememberScrollState())) { details() }
        }
        }
        }
    }
}

@Composable
private fun PickerDetails(address: String, message: String?, onSettings: (() -> Unit)?, onConfirm: () -> Unit,
    enabled: Boolean, estimateLabel: String?, wardWarning: String?, onAdjust: () -> Unit, onEditAddress: () -> Unit,
    onRetryPin: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Địa chỉ đã nhập", style = MaterialTheme.typography.labelMedium)
        Text(address, style = MaterialTheme.typography.bodyMedium)
        estimateLabel?.let {
            Text("Địa chỉ ước tính tại ghim", style = MaterialTheme.typography.labelMedium)
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        if (wardWarning != null) {
            Text(wardWarning, color = MaterialTheme.colorScheme.error)
            Row {
                TextButton(onAdjust) { Text("Chỉnh ghim") }
                TextButton(onEditAddress) { Text("Sửa địa chỉ") }
            }
        }
        Text(message ?: "Kéo hoặc chạm bản đồ để ghim đúng cửa hàng.", style = MaterialTheme.typography.bodySmall)
        onSettings?.let { TextButton(onClick = it) { Text("Mở cài đặt vị trí") } }
        onRetryPin?.let { TextButton(onClick = it) { Text("Thử lại") } }
        FoodRescueButton("Xác nhận vị trí", onConfirm, Modifier.fillMaxWidth(), enabled = enabled)
    }
}
