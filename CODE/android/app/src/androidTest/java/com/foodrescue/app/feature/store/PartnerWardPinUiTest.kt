package com.foodrescue.app.feature.store

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.common.*
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.*
import com.foodrescue.geography.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PartnerWardPinUiTest {
    @get:Rule val compose = createComposeRule()
    private val point = GeoPoint(10.7947, 106.7218)
    private val profile = OwnerStoreProfile("Bếp A", "Tiệm bánh", "Chủ Bếp", "0901234567",
        "12 Nguyễn Hữu Cảnh", "Phường Thạnh Mỹ Tây", location = point, district = "Bình Thạnh")
    private val saved = SavedStateHandle()
    private var unavailable = false
    private val repo = object : OwnerStoreRepository {
        override suspend fun load() = OwnerStore(profile)
        override suspend fun checkPin(wardCode: String, point: GeoPoint): WardPinResult {
            if (unavailable) error("Simulated connection failure")
            return super.checkPin(wardCode, point)
        }
        override suspend fun saveDraft(profile: OwnerStoreProfile) = OwnerStore(profile)
        override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>) = error("Unexpected submission")
        override suspend fun updateProfile(profile: OwnerStoreProfile) = error("Unexpected update")
        override suspend fun updatePayout(payout: StorePayoutAccount) = error("Unexpected update")
    }
    private val vm = StoreManagementViewModel(saved, repo)
    private val source = object : LocationSource {
        override fun isEnabled() = false
        override suspend fun currentPoint(): GeoPoint? = null
        override suspend fun addressAt(point: GeoPoint) = AddressMatch(point, "Lối bên hông, Phường 25, Bình Thạnh", null, null)
    }
    private fun openMap() {
        compose.setContent { FoodRescueTheme {
            LaunchedEffect(Unit) { vm.load() }
            if (!vm.state.loading) StoreLocationPickerRoute(vm.state.draft.location, vm.state.draft.fullAddress,
                source, {}, vm::selectLocation, vm.state.draft.address, vm.state.draft.area, vm.state.draft.district,
                onPreviewPin = vm::previewLocation, pinCheck = vm.state.pinCheck, onRetryPin = vm::retryPin)
        } }
    }
    private fun awaitText(text: String) = compose.waitUntil(45_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun legacyLabelAndDifferentDoorCanConfirmAfterRetry() {
        unavailable = true
        openMap()
        awaitText("Chưa kiểm tra được phạm vi phường.")
        compose.onNodeWithText("Xác nhận vị trí").assertIsNotEnabled()
        compose.runOnIdle { unavailable = false }
        compose.onNodeWithText("Thử lại").performScrollTo().performClick()
        awaitText("Vị trí thuộc phường Thạnh Mỹ Tây.")
        awaitText("Lối bên hông, Phường 25, Bình Thạnh")
        compose.onNodeWithText("Xác nhận vị trí").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(vm.state.pinConfirmed) }
    }

    @Test fun wardChangeKeepsPinAndDocumentsAndShowsBothWards() {
        openMap()
        awaitText("Vị trí thuộc phường Thạnh Mỹ Tây.")
        compose.runOnIdle {
            vm.attachDocument("FOOD_SAFETY", "content://certificate")
            val pin = vm.state.draft.location
            vm.edit(StoreField.ADDRESS, "Lối phụ đường Điện Biên Phủ")
            assertEquals(pin, vm.state.draft.location)
            vm.edit(StoreField.AREA, "Phường Gia Định")
            assertEquals(pin, vm.state.draft.location)
            assertNull(vm.state.pinCheck?.result)
        }
        awaitText("Ghim đang ở Phường Thạnh Mỹ Tây. Hồ sơ đang chọn Phường Gia Định.")
        compose.onNodeWithText("Xác nhận vị trí").assertIsNotEnabled()
        compose.onNodeWithText("Chỉnh ghim").assertExists()
        compose.onNodeWithText("Sửa địa chỉ").assertExists()
        compose.runOnIdle {
            vm.nextStep()
            vm.nextStep()
            assertEquals(1, vm.state.step)
            assertEquals("content://certificate", vm.state.documents["FOOD_SAFETY"])
        }
        val restored = StoreManagementViewModel(saved, repo)
        compose.runOnIdle { restored.load() }
        compose.waitUntil(5_000) { restored.state.pinCheck?.result?.status == WardPinStatus.MISMATCH }
        compose.runOnIdle { assertEquals(vm.state.draft, restored.state.draft) }
    }
}
