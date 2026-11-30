package com.foodrescue.app.feature.store

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.designsystem.component.map.MapLoadState
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.store.domain.*
import com.foodrescue.app.feature.store.presentation.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class StoreLocationUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun choosingOneOfTwoAddressesCentersThePinOnThatResult() {
        val ward = "Phường Bến Thành"
        val street = "12 Lê Lợi"
        val point = GeoPoint(10.7727654, 106.6981234)
        val label = "$street, $ward, TP. Hồ Chí Minh"
        val source = object : com.foodrescue.app.core.common.LocationSource {
            override fun isEnabled() = false
            override suspend fun currentPoint(): GeoPoint? = null
            override suspend fun findAddress(query: String) = listOf(
                com.foodrescue.app.core.common.AddressMatch(point, label, "12", "Lê Lợi"),
                com.foodrescue.app.core.common.AddressMatch(GeoPoint(10.7722, 106.6966), "$label (lối phụ)", "12", "Lê Lợi"))
        }
        var confirmed: GeoPoint? = null
        compose.setContent { FoodRescueTheme {
            StoreLocationPickerRoute(null, "$street, $ward", source, {}, { confirmed = it }, street, ward)
        } }
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.waitUntil(40_000) {
            compose.onAllNodes(hasText("Xác nhận vị trí") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Xác nhận vị trí").performClick()
        compose.runOnIdle {
            assertEquals(point.latitude, confirmed!!.latitude, 0.00001)
            assertEquals(point.longitude, confirmed!!.longitude, 0.00001)
        }
    }

    @Test fun confirmRequiresReadyStationaryMapButNotGpsPermission() {
        var load by mutableStateOf(MapLoadState.LOADING)
        var moving by mutableStateOf(false)
        var locating by mutableStateOf(false)
        var confirmed = 0
        compose.setContent { FoodRescueTheme {
            StoreLocationPickerScreen("47 Nguyễn Thượng Hiền, Bàn Cờ", load, moving, locating,
                "Chưa có quyền vị trí. Bạn vẫn có thể tự ghim trên bản đồ.", {}, {}, null, {}, { confirmed++ }, { Box(it) })
        } }
        compose.onNodeWithText("Xác nhận vị trí").assertIsNotEnabled()
        compose.runOnIdle { load = MapLoadState.ERROR }
        compose.onNodeWithText("Xác nhận vị trí").assertIsNotEnabled()
        compose.onNodeWithText("Thử lại").assertIsDisplayed()
        compose.runOnIdle { load = MapLoadState.READY; moving = true }
        compose.onNodeWithText("Xác nhận vị trí").assertIsNotEnabled()
        compose.runOnIdle { moving = false; locating = true }
        compose.onNodeWithText("Xác nhận vị trí").assertIsNotEnabled()
        compose.runOnIdle { locating = false }
        compose.onNodeWithText("Xác nhận vị trí").assertIsEnabled().performClick()
        assertEquals(1, confirmed)
    }

    @Test fun conflictingReverseAddressShowsBothWardsAndRequiresExplicitConfirmation() {
        val point = GeoPoint(10.774, 106.694)
        val entered = "12 Lê Lợi, Phường Bến Thành, Quận 1"
        val estimate = "8 Lê Lợi, Phường Sài Gòn, Quận 1"
        var editRequested = false
        var confirmed: GeoPoint? = null
        val source = object : com.foodrescue.app.core.common.LocationSource {
            override fun isEnabled() = false
            override suspend fun currentPoint(): GeoPoint? = null
            override suspend fun addressAt(point: GeoPoint) =
                com.foodrescue.app.core.common.AddressMatch(point, estimate, "8", "Lê Lợi")
        }
        compose.setContent { FoodRescueTheme {
            StoreLocationPickerRoute(point, entered, source, {}, { confirmed = it }, "12 Lê Lợi",
                "Phường Bến Thành", "Quận 1", onEditAddress = { editRequested = true })
        } }
        compose.waitUntil(40_000) { compose.onAllNodesWithText(estimate).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(entered).assertExists()
        compose.onNodeWithText("Bản đồ ghi Phường Sài Gòn. Hồ sơ ghi Phường Bến Thành.").assertExists()
        compose.onNodeWithText("Sửa địa chỉ").performScrollTo().performClick()
        assertTrue(editRequested)
        compose.onNodeWithText("Xác nhận vị trí").performScrollTo().performClick()
        assertNull(confirmed)
        compose.onNodeWithText("Ghim đúng cửa hàng").performClick()
        compose.runOnIdle {
            assertEquals(point.latitude, confirmed!!.latitude, .00001)
            assertEquals(point.longitude, confirmed!!.longitude, .00001)
        }
    }

    @Test fun addressChangesInvalidatePinAndSavedFormRestoresThenDiscardsIt() {
        val original = OwnerStoreProfile("Tiệm Bánh", "Tiệm bánh", "Nguyễn An", "0901234567",
            "47 Nguyễn Thượng Hiền", "Bàn Cờ", location = GeoPoint(10.777, 106.699))
        val repository = object : OwnerStoreRepository {
            override suspend fun load() = OwnerStore(original, StoreReviewStatus.APPROVED)
            override suspend fun saveDraft(profile: OwnerStoreProfile) = error("Unexpected save")
            override suspend fun submit(profile: OwnerStoreProfile, documents: Map<String, String>) = error("Unexpected submit")
            override suspend fun updateProfile(profile: OwnerStoreProfile) = error("Unexpected save")
            override suspend fun updatePayout(payout: StorePayoutAccount) = error("Unexpected bank save")
        }
        val saved = SavedStateHandle()
        val vm = StoreManagementViewModel(saved, repository)
        compose.setContent { LaunchedEffect(Unit) { vm.load() } }
        compose.waitUntil(5000) { !vm.state.loading }
        compose.runOnIdle {
            vm.beginProfileEdit()
            vm.edit(StoreField.NAME, "Tiệm Bánh Mới")
            assertEquals(original.location, vm.state.draft.location)
            vm.edit(StoreField.ADDRESS, "49 Nguyễn Thượng Hiền")
            assertNull(vm.state.draft.location)
            vm.saveProfile()
            assertTrue(StoreField.LOCATION in vm.state.errors)
            vm.selectLocation(GeoPoint(10.778, 106.7))
        }
        val restored = StoreManagementViewModel(saved, repository)
        compose.runOnIdle { restored.load() }
        compose.waitUntil(5000) { !restored.state.loading }
        compose.runOnIdle {
            assertEquals(vm.state.draft, restored.state.draft)
            restored.clearTransient()
            assertEquals(original, restored.state.draft)
            assertNull(saved.get<ArrayList<String>>("store.form"))
        }
    }
}
