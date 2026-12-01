package com.foodrescue.app.feature.staff.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.foodrescue.app.core.designsystem.component.FoodRescuePage
import com.foodrescue.app.feature.surprisebox.domain.*

/** Owner entry point into the same packing workflow, scoped to the chosen sale batch. */
@Composable
internal fun OwnerBatchPackingRoute(batchId: String, vm: StaffPackingViewModel, rejected: Boolean, onReturn: () -> Unit) {
    val state = vm.state
    var ready by remember(batchId, rejected) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(batchId, rejected, attempt) {
        ready = false
        vm.refresh()
        if (!rejected && vm.state.verified) vm.begin(batchId)
        ready = true
    }
    val back = {
        if (!state.busy) {
            if (!rejected && state.step > 0 && state.page == StaffPage.PACKING) vm.back() else onReturn()
        }
    }
    BackHandler(onBack = back)
    when {
        !ready -> FoodRescuePage("Đóng gói hộp", back) { CircularProgressIndicator() }
        !state.verified -> FoodRescuePage("Dữ liệu cửa hàng", back) {
            Text(state.error ?: "Chưa tải được thông tin đợt bán.")
            TextButton({ attempt++ }) { Text("Tải lại") }
        }
        rejected -> FoodRescuePage("Hộp không đạt", back) {
            val boxes = state.workspace.boxes.filter { it.batchId == batchId && it.conditionAt(state.now) == BoxCondition.REJECTED }
            if (boxes.isEmpty()) Text("Đợt này hiện chưa có hộp bị loại.")
            for (box in boxes) {
                Text(box.code, style = MaterialTheme.typography.titleMedium)
                Text(box.inspections.lastOrNull { it.result == InspectionResult.REJECTED }?.note?.takeIf { it.isNotBlank() }
                    ?: "Chưa ghi lý do kiểm tra.")
                HorizontalDivider()
            }
        }
        state.page == StaffPage.DETAIL && state.selectedBox?.batchId == batchId -> {
            LaunchedEffect(state.selectedId) { vm.navigate(StaffPage.OVERVIEW); onReturn() }
        }
        state.page == StaffPage.PACKING && state.draft.batchId == batchId -> StaffPackingScreen(state, back, vm::quantity, vm::search,
            { vm.safety(it.expiresAt, it.storage, it.foodChecked, it.packagingChecked, it.allergensChecked) },
            vm::next, vm::finish, vm::updateMenuSelections, vm::reload, onReturn, vm::requestDiscard, onPrefill = vm::prefill)
        else -> FoodRescuePage("Đóng gói hộp", back) { Text("Đợt bán hiện chưa thể đóng gói. Hãy kiểm tra thời gian nhận và quyền của cửa hàng.") }
    }
    if (state.confirmDiscard) AlertDialog(onDismissRequest = vm::keepDraft, title = { Text("Bỏ bản nháp đóng gói?") },
        confirmButton = { TextButton({ vm.discard(); onReturn() }) { Text("Bỏ bản nháp") } },
        dismissButton = { TextButton(vm::keepDraft) { Text("Tiếp tục đóng gói") } })
}
