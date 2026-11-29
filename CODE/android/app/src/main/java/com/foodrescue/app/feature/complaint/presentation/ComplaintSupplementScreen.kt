package com.foodrescue.app.feature.complaint.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.foodrescue.app.core.designsystem.component.*
import com.foodrescue.app.feature.complaint.presentation.component.ComplaintEvidenceCard

/** Send extra description/images only for an inbox case awaiting customer evidence. */
@Composable
internal fun ComplaintSupplementScreen(state: ComplaintUiState, onBack: () -> Unit, onDescription: (String) -> Unit,
    onAddEvidence: () -> Unit, onRemoveEvidence: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier = Modifier) {
    FoodRescuePage("Bổ sung khiếu nại", onBack, modifier, footer = {
        FoodRescueButton(if (state.sending) "Đang gửi…" else "Gửi bổ sung", onSubmit, Modifier.fillMaxWidth(),
            enabled = !state.sending && !state.importing)
    }) {
        state.cases.find { it.id == state.supplementId }?.response?.let { FoodRescueCard { Text(it) } }
        FoodRescueTextField("Thông tin bổ sung", state.draft.description, onDescription, enabled = !state.sending && !state.importing)
        state.issue?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.evidenceIssue?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }
        state.draft.evidence.forEach { item -> ComplaintEvidenceCard(item, onRemove = { if (!state.sending) onRemoveEvidence(item.id) }) }
        OutlinedButton(onAddEvidence, enabled = !state.sending && !state.importing && state.draft.evidence.size < 3) { Text("Thêm ảnh bằng chứng") }
        if (state.sending || state.importing) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
