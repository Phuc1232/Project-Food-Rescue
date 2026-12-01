package com.foodrescue.app.feature.payment.presentation

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.foodrescue.app.R
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.util.money

@Composable
internal fun PaymentQrCard(amount: Long, timeRemaining: String, modifier: Modifier = Modifier,
    qrPayload: String? = null, checkoutUrl: String? = null, transferDescription: String? = null, remoteOrder: Boolean = false) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val qr = androidx.compose.runtime.remember(qrPayload) { qrPayload?.let { runCatching { com.foodrescue.app.core.util.qrBitmap(it).asImageBitmap() }.getOrNull() } }
    val qrSide = if (LocalConfiguration.current.screenHeightDp < 480) 144.dp else 240.dp
    FoodRescueCard(modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("VN", color = Color(0xFFBE2637), style = MaterialTheme.typography.titleLarge)
                Text("PAY", color = Color(0xFF174A86), style = MaterialTheme.typography.titleLarge)
                Text(" QR", color = Color(0xFF174A86), style = MaterialTheme.typography.titleMedium)
            }
            Text(money(amount), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text("Thanh toán toàn bộ", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (qr != null) {
                // Transaction QR from the server (payOS VietQR); payment is confirmed only by the server.
                Image(qr, "Mã QR thanh toán", Modifier.widthIn(max = qrSide).fillMaxWidth().aspectRatio(1f))
            } else if (!remoteOrder) {
                // Non-payable local QR fixture (offline demo).
                Image(painterResource(R.drawable.payment_qr), "Mã QR thanh toán",
                    Modifier.widthIn(max = qrSide).fillMaxWidth().aspectRatio(1f))
            }
            transferDescription?.let { Text("Nội dung chuyển khoản: $it", style = MaterialTheme.typography.bodySmall) }
            checkoutUrl?.let { url ->
                androidx.compose.material3.TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) { Text("Mở trang thanh toán") }
            }
            Text(if (qr != null || !remoteOrder) "Quét mã để thanh toán" else "Chưa hiển thị được mã QR.", style = MaterialTheme.typography.bodyMedium)
            Text("Mã hết hạn sau $timeRemaining", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
        }
    }
}
