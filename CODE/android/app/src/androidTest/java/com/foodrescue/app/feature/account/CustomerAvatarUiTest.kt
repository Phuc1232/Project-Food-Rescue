package com.foodrescue.app.feature.account

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.account.domain.CustomerProfile
import com.foodrescue.app.feature.account.presentation.CustomerProfileScreen
import org.junit.Rule
import org.junit.Test

class CustomerAvatarUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun avatarActionIsVisibleOnAccountAndFollowsServerCapability() {
        val profile = mutableStateOf(CustomerProfile("Mai", "mai@example.test"))
        compose.setContent {
            FoodRescueTheme {
                CustomerProfileScreen(profile.value, {}, {}, {}, {}, onAvatarChanged = {})
            }
        }
        compose.onNodeWithText("Chọn ảnh đại diện").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Máy chủ chưa hỗ trợ cập nhật ảnh đại diện.").assertIsDisplayed()
        compose.runOnIdle { profile.value = profile.value.copy(avatarSupported = true) }
        compose.onNodeWithText("Chọn ảnh đại diện").assertIsEnabled()
    }
}
