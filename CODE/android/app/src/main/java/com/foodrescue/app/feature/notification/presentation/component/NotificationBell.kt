package com.foodrescue.app.feature.notification.presentation.component

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.foodrescue.app.core.designsystem.component.FoodRescueGlyph
import com.foodrescue.app.core.designsystem.component.FoodRescueIcon

/** Bell with the unread count; [badge] null hides the badge. */
@Composable
internal fun NotificationBell(badge: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick, modifier.testTag("notification-bell")) {
        BadgedBox(badge = { if (badge != null) Badge { Text(badge) } }) {
            FoodRescueGlyph(FoodRescueIcon.BELL, description = if (badge == null) "Thông báo" else "Thông báo, $badge chưa đọc")
        }
    }
}
