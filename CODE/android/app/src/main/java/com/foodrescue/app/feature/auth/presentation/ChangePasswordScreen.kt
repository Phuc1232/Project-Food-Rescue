package com.foodrescue.app.feature.auth.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.foodrescue.app.core.designsystem.component.FoodRescueButton
import com.foodrescue.app.core.designsystem.component.FoodRescuePage
import com.foodrescue.app.feature.auth.domain.MIN_PASSWORD_LENGTH

@Composable
internal fun ChangePasswordScreen(state: ChangePasswordUiState, onBack: () -> Unit, onChange: (PasswordField, String) -> Unit,
    onSubmit: () -> Unit, onSignInAgain: () -> Unit, modifier: Modifier = Modifier) {
    var visible by rememberSaveable { mutableStateOf(false) }
    val errors = state.fieldErrors
    FoodRescuePage("Đổi mật khẩu", onBack, modifier, footer = {
        if (state.signInAgain) FoodRescueButton("Đăng nhập lại", onSignInAgain, Modifier.fillMaxWidth())
        else FoodRescueButton(if (state.busy) "Đang đổi…" else "Đổi mật khẩu", onSubmit, Modifier.fillMaxWidth(), enabled = !state.busy)
    }) {
        Text("Sau khi đổi, mọi thiết bị khác sẽ bị đăng xuất. Thiết bị này tự đăng nhập lại bằng mật khẩu mới.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val transformation = if (visible) VisualTransformation.None else PasswordVisualTransformation()
        listOf(Triple(PasswordField.CURRENT, "Mật khẩu hiện tại", state.current),
            Triple(PasswordField.NEW, "Mật khẩu mới (tối thiểu $MIN_PASSWORD_LENGTH ký tự)", state.new),
            Triple(PasswordField.CONFIRM, "Nhập lại mật khẩu mới", state.confirm)).forEach { (field, label, value) ->
            OutlinedTextField(value, { onChange(field, it) }, Modifier.fillMaxWidth(), enabled = !state.busy && !state.signInAgain,
                label = { Text(label) }, singleLine = true, visualTransformation = transformation, isError = field in errors,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                supportingText = errors[field]?.let { message -> { Text(message) } })
        }
        Row { Checkbox(visible, { visible = it }); Text("Hiện mật khẩu", Modifier.align(androidx.compose.ui.Alignment.CenterVertically)) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
