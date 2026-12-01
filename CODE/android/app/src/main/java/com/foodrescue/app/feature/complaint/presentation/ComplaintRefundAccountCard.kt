package com.foodrescue.app.feature.complaint.presentation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.complaint.domain.*
import com.foodrescue.app.feature.refund.domain.recipientLabel
import com.foodrescue.app.feature.store.domain.PayoutBank
import com.foodrescue.app.feature.store.presentation.component.PayoutBankPicker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ComplaintRefundAccountCard(complaint: CustomerComplaint, refund: ComplaintRefundDestination, banks: List<PayoutBank>,
    submit: (suspend (String, String, Long, RefundAccountInput) -> Unit)?, refresh: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    FoodRescueCard {
        Text("Khoản hoàn ${money(refund.amount)}", style = MaterialTheme.typography.titleMedium)
        refund.reference?.let { Text("Giao dịch tiền vào: $it") }
        Text(if (refund.status == "RECORDED") "Admin đã ghi nhận chuyển khoản" else recipientLabel(refund.status).orEmpty())
        refund.lastFour?.let { Text("Tài khoản •••• $it") }
        refund.note?.let { Text("Lý do cần sửa: $it") }
        if (submit != null && refund.status in setOf("NEEDED", "NEEDS_EDIT"))
            Button({ editing = true }) { Text("Bổ sung tài khoản nhận hoàn") }
    }
    if (!editing || submit == null) return
    var bank by remember { mutableStateOf("") }
    var holder by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val validNumber = number.matches(Regex("[0-9]{4,34}"))
    val validHolder = holder.trim().length in 2..120 && holder.any(Char::isLetter) && holder.none(Char::isISOControl)
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) editing = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Tài khoản nhận hoàn") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("${complaint.order.reference} · ${money(refund.amount)}")
            Text("Nhập tài khoản đã chuyển tiền cho đơn này, kể cả khi người thân thanh toán hộ.")
            OutlinedButton({ picking = true }, enabled = !busy) {
                Text(banks.firstOrNull { it.code == bank }?.name ?: "Chọn ngân hàng")
            }
            if (attempted && bank.isBlank()) Text("Chọn ngân hàng đã chuyển tiền.", color = MaterialTheme.colorScheme.error)
            OutlinedTextField(number, { number = it }, singleLine = true, enabled = !busy,
                label = { Text("Số tài khoản") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = (number.isNotEmpty() || attempted) && !validNumber)
            if ((number.isNotEmpty() || attempted) && !validNumber) Text("Nhập từ 4 đến 34 chữ số.", color = MaterialTheme.colorScheme.error)
            OutlinedTextField(holder, { holder = it.take(120) }, singleLine = true, enabled = !busy,
                label = { Text("Tên chủ tài khoản") }, isError = attempted && !validHolder)
            if (attempted && !validHolder) Text("Nhập tên chủ tài khoản như trên ứng dụng ngân hàng.", color = MaterialTheme.colorScheme.error)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(refresh) { Text("Tải lại hồ sơ") } }
        } },
        confirmButton = { TextButton({
            attempted = true
            if (bank.isNotEmpty() && validHolder && validNumber && !busy) {
                busy = true
                scope.launch {
                    try { submit(complaint.id, refund.id, refund.version, RefundAccountInput(bank, holder.trim(), number)); editing = false }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { error = "Chưa xác nhận được việc gửi tài khoản. Tải lại hồ sơ để kiểm tra." }
                    finally { busy = false }
                }
            }
        }, enabled = !busy) { Text(if (busy) "Đang gửi…" else "Gửi để đối chiếu") } },
        dismissButton = { TextButton({ editing = false }, enabled = !busy) { Text("Đóng") } })
    if (picking) PayoutBankPicker(banks, bank, { bank = it.code; picking = false }, { picking = false })
}
