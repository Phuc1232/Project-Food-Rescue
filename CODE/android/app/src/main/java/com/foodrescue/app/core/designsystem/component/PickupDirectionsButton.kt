package com.foodrescue.app.core.designsystem.component

import com.foodrescue.app.core.common.PickupLocation
import com.foodrescue.app.core.util.addressSearchUrl
import com.foodrescue.app.core.util.directionsUrl
import com.foodrescue.app.core.util.openMapWithFallback

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.app.Activity
import androidx.core.net.toUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private fun openMap(context: Context, target: String): Boolean = openMapWithFallback(target) { url, packageName ->
    try {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).setPackage(packageName)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) { false
    } catch (_: SecurityException) { false }
}

@Composable
internal fun rememberDirectionsLauncher(): (PickupLocation) -> Unit {
    val launch = rememberMapLauncher()
    return { location -> launch(directionsUrl(location), location.address) }
}

@Composable
private fun rememberMapLauncher(): (String, String) -> Unit {
    val context = LocalContext.current
    var failed by remember { mutableStateOf<Pair<String, String>?>(null) }
    val launch: (String, String) -> Unit = { url, address ->
        failed = if (openMap(context, url)) null else url to address
    }
    failed?.let { (url, address) ->
        AlertDialog(onDismissRequest = { failed = null }, title = { Text("Chưa mở được chỉ đường") },
            text = { Text("Bạn cần Google Maps hoặc trình duyệt để xem đường đi.\n\nĐịa chỉ: $address") },
            confirmButton = { TextButton(onClick = { launch(url, address) }) { Text("Thử lại") } },
            dismissButton = { TextButton(onClick = { failed = null }) { Text("Đóng") } })
    }
    return launch
}

@Composable
internal fun PickupDirectionsButton(location: PickupLocation?, modifier: Modifier = Modifier, fallbackAddress: String? = null) {
    val launch = rememberMapLauncher()
    val address = fallbackAddress?.trim()?.takeIf { it.isNotEmpty() }
    val target = location?.let(::directionsUrl) ?: address?.let(::addressSearchUrl)
    OutlinedButton(onClick = { target?.let { launch(it, location?.address ?: address.orEmpty()) } }, enabled = target != null,
        modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
        FoodRescueGlyph(FoodRescueIcon.MAP)
        Spacer(Modifier.width(8.dp))
        Text(if (location == null && address != null) "Tìm địa chỉ trên bản đồ" else "Chỉ đường đến cửa hàng")
    }
    Text(when {
        location != null -> "Mở Google Maps để chọn điểm xuất phát và phương tiện."
        address != null -> "Đơn chỉ lưu địa chỉ bằng chữ. Hãy kiểm tra kết quả trên bản đồ trước khi đi."
        else -> "Chưa có tọa độ nhận hộp hợp lệ. Hãy đối chiếu địa chỉ với cửa hàng."
    },
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
