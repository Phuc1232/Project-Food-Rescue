package com.foodrescue.app.feature.finance.presentation.component

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.foodrescue.app.core.designsystem.component.FoodRescueCard
import com.foodrescue.app.core.util.money
import com.foodrescue.app.feature.finance.domain.*
import com.foodrescue.app.feature.store.presentation.component.reviewDate

@Composable
internal fun FinanceAmounts(amounts: List<FinanceAmount>) {
    amounts.forEach { value -> Row(Modifier.fillMaxWidth()) {
        Text(value.label, Modifier.weight(1f)); Text(money(value.amount))
    } }
}
private fun entryLabel(type: String) = when (type) {
    "PAYMENT_RECEIPT" -> "Nhận thanh toán"; "CUSTOMER_REFUND" -> "Hoàn cho khách"
    "PLATFORM_COMMISSION" -> "Hoa hồng"; "STORE_PAYABLE" -> "Cửa hàng được nhận"
    "NO_SHOW_COMPENSATION" -> "Bồi thường No-show"; "ADJUSTMENT" -> "Điều chỉnh"; else -> type
}
@Composable
internal fun OrderLedgerCard(ledger: OrderLedger) {
    FoodRescueCard {
        Text("Sổ cái · ${ledger.orderCode}", style = MaterialTheme.typography.titleMedium)
        Text(if (ledger.balanced) "Sổ cái cân bằng" else "Sổ cái chưa cân bằng: cần kiểm tra bút toán và trạng thái đơn",
            color = if (ledger.balanced) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        FinanceAmounts(ledger.amounts)
        HorizontalDivider()
        if (ledger.entries.isEmpty()) Text("Chưa có bút toán cho đơn này.")
        ledger.entries.forEach { entry ->
            Text("${entryLabel(entry.type)} · ${money(entry.amount)}", style = MaterialTheme.typography.titleSmall)
            Text(reviewDate(entry.atMillis), style = MaterialTheme.typography.bodySmall)
            entry.adjustmentOf?.let { Text("Điều chỉnh bút toán ${it.takeLast(8)}", style = MaterialTheme.typography.bodySmall) }
        }
    }
}
