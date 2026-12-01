package com.foodrescue.app.feature.refund.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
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
internal fun RefundRecipientCard(row: RefundCase, load: suspend (String) -> RefundRecipient?,
    review: suspend (String, Long, Boolean, String?) -> Unit) {
    var opened by remember(row.id) { mutableStateOf(false) }
    val reference = row.server?.paymentReference
    FoodRescueCard {
        Text("Tài khoản nhận hoàn", style = MaterialTheme.typography.titleMedium)
        Text(when (row.server?.recipientStatus) {
            "NEEDED", "NEEDS_EDIT" -> "Khách cần bổ sung tài khoản trong chi tiết khiếu nại."
            "SUBMITTED" -> "Khách đã gửi tài khoản. Đối chiếu với giao dịch tiền vào trước khi xác nhận."
            "VERIFIED" -> "Tài khoản khách cung cấp đã được quản trị viên đối chiếu."
            else -> "Hoàn về tài khoản đã chuyển tiền cho giao dịch gốc."
        })
        reference?.let { Text("Mã giao dịch nhận tiền: $it") }
        if (row.server?.recipientStatus !in setOf("NEEDED", "NEEDS_EDIT"))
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
        var saving by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        var reviewError by remember { mutableStateOf<String?>(null) }
        val scope = rememberCoroutineScope()
        fun decide(accept: Boolean) {
            val shown = account ?: return
            if (saving) return
            saving = true
            scope.launch {
                try {
                    review(row.id, shown.version, accept, if (accept) null else note.trim())
                    opened = false
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { reviewError = "Chưa lưu được quyết định. Đóng và tải lại hồ sơ để kiểm tra." }
                finally { saving = false }
            }
        }
        AlertDialog(onDismissRequest = { if (!saving) opened = false }, title = { Text("Tài khoản nhận hoàn") },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            text = {
                val recipient = account
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    when {
                        !completed -> CircularProgressIndicator()
                        failure != null -> Text(failure.orEmpty())
                        recipient != null -> {
                            Text(if (row.server?.recipientStatus in setOf("SUBMITTED","VERIFIED")) "Do khách cung cấp"
                                else "Theo giao dịch gốc đã xác minh")
                            reference?.let { Text("Giao dịch tiền vào: $it") }
                            row.server?.let { Text("Tiền vào: ${com.foodrescue.app.core.util.money(it.paidAmount)}") }
                            Text("Ngân hàng: ${recipient.bank}")
                            Text("Chủ tài khoản: ${recipient.holder}")
                            Text("Số tài khoản: ${recipient.number}")
                            if (row.server?.recipientStatus == "SUBMITTED") {
                                OutlinedTextField(note, { note = it.take(500) }, enabled = !saving,
                                    label = { Text("Lý do nếu yêu cầu khách sửa") })
                                TextButton({ decide(false) }, enabled = !saving && note.isNotBlank()) { Text("Yêu cầu sửa") }
                                Button({ decide(true) }, enabled = !saving) { Text("Xác nhận tài khoản") }
                            }
                        }
                        else -> {
                            Text("Giao dịch này chưa có đủ thông tin tài khoản người chuyển.")
                            reference?.let { Text("Tra mã $it trên sao kê tài khoản thu của nền tảng.") }
                            Text("Kiểm tra ngân hàng, số tài khoản và tên người chuyển trên giao dịch tiền vào. Nếu chưa xác minh được, giữ yêu cầu ở trạng thái đã duyệt.")
                        }
                    }
                    reviewError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton({ opened = false }, enabled = !saving) { Text("Đóng") } },
            dismissButton = { if (failure != null) TextButton({ attempt++ }) { Text("Thử lại") } })
    }
}
