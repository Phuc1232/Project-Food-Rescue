package com.foodrescue.app.feature.refund.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.feature.refund.domain.RefundCase
import com.foodrescue.app.feature.refund.domain.RefundRecipient
import kotlinx.coroutines.CancellationException

@Composable
internal fun RefundRecipientCard(row: RefundCase, load: suspend (String) -> RefundRecipient?) {
    var opened by remember(row.id) { mutableStateOf(false) }
    val reference = row.server?.paymentReference
    FoodRescueCard {
        Text("Tài khoản nhận hoàn", style = MaterialTheme.typography.titleMedium)
        Text("Hoàn về tài khoản đã chuyển tiền cho giao dịch gốc. Đối chiếu số tiền và người nhận trước khi chuyển.")
        reference?.let { Text("Mã giao dịch nhận tiền: $it") }
        OutlinedButton({ opened = true }) { Text("Xem tài khoản nhận hoàn") }
    }
    if (opened) {
        var completed by remember { mutableStateOf(false) }
        var account by remember { mutableStateOf<RefundRecipient?>(null) }
        var failure by remember(row.id) { mutableStateOf<String?>(null) }
        var attempt by remember { mutableIntStateOf(0) }
        LaunchedEffect(row.id, attempt) {
            completed = false
            failure = null
            account = null
            try { account = load(row.id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                failure = if (error.apiErrorOrNull() is ApiError.Conflict)
                    "Yêu cầu đã đổi trạng thái. Đóng cửa sổ và tải lại hồ sơ để xem kết quả."
                else "Chưa tải được thông tin người chuyển. Vui lòng thử lại."
            }
            completed = true
        }
        AlertDialog(onDismissRequest = { opened = false }, title = { Text("Tài khoản nhận hoàn") },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            text = {
                val recipient = account
                Column {
                    when {
                        !completed -> CircularProgressIndicator()
                        failure != null -> Text(failure.orEmpty())
                        recipient != null -> {
                            Text("Theo giao dịch gốc đã xác minh")
                            Text("Ngân hàng: ${recipient.bank}")
                            Text("Chủ tài khoản: ${recipient.holder}")
                            Text("Số tài khoản: ${recipient.number}")
                        }
                        else -> {
                            Text("Giao dịch này chưa có đủ thông tin tài khoản người chuyển.")
                            reference?.let { Text("Tra mã $it trên sao kê tài khoản thu của nền tảng.") }
                            Text("Kiểm tra ngân hàng, số tài khoản và tên người chuyển trên giao dịch tiền vào. Nếu chưa xác minh được, giữ yêu cầu ở trạng thái đã duyệt.")
                        }
                    }
                }
            },
            confirmButton = { TextButton({ opened = false }) { Text("Đóng") } },
            dismissButton = { if (failure != null) TextButton({ attempt++ }) { Text("Thử lại") } })
    }
}
