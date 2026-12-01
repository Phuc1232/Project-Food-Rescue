package com.foodrescue.app.feature.discovery

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.core.common.PickupLocation
import com.foodrescue.app.core.designsystem.theme.FoodRescueTheme
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.discovery.presentation.CatalogDiscoveryScreen
import com.foodrescue.app.feature.discovery.presentation.DiscoveryViewModel
import com.foodrescue.app.feature.store.domain.PublicStore
import com.foodrescue.app.feature.store.domain.PublicStoreRepository
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class DiscoveryAreaUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nearbyLabelSurvivesMissingNameAndManualSelectionRejectsLateName() {
        val catalog = LocalCatalogRepository()
        val vm = DiscoveryViewModel(SavedStateHandle(), catalog)
        val point = GeoPoint(10.7694, 106.6989)
        compose.setContent {
            FoodRescueTheme {
                CatalogDiscoveryScreen(vm.state.presentation, false, vm::search, {}, {}, {}, {}, {}, vm::reset, vm::kind, {})
            }
        }
        compose.runOnIdle { vm.location(point) }
        compose.onNodeWithText("Gần bạn · 5 km").assertIsDisplayed()
        compose.runOnIdle { vm.resolvedArea(point, "Quận 4") }
        compose.onNodeWithText("Gần bạn · Quận 4 · 5 km").assertIsDisplayed()
        compose.runOnIdle { vm.district("Quận 10"); vm.resolvedArea(point, "Quận 1") }
        compose.onNodeWithText("Quận 10").assertIsDisplayed()
    }

    @Test fun storeWithoutAvailableBoxesStillAppearsInOwnDistrict() {
        val store = PublicStore(900, "Cửa hàng DEMO chưa mở bán", "Tiệm bánh", "", "", "Quận 1", "", "",
            PickupLocation(10.777, 106.700, "12 Lê Lợi, Quận 1"))
        val catalog = object : com.foodrescue.app.feature.discovery.domain.CatalogRepository {
            override fun getBoxes() = emptyList<com.foodrescue.app.feature.surprisebox.domain.CatalogBox>()
        }
        val directory = object : PublicStoreRepository { override suspend fun getStores() = listOf(store) }
        val vm = DiscoveryViewModel(SavedStateHandle(), catalog, directory)
        compose.runOnUiThread { runBlocking { vm.refreshPublicStores() }; vm.district("Quận 1"); vm.kind(true) }
        compose.setContent {
            FoodRescueTheme {
                CatalogDiscoveryScreen(vm.state.presentation, true, vm::search, {}, {}, {}, {}, {}, vm::reset, vm::kind, {})
            }
        }
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Tìm kiếm"))).performScrollToNode(hasText(store.name))
        compose.onNodeWithText(store.name).assertIsDisplayed()
        compose.onNodeWithText("Chưa có hộp mở bán").assertExists()
        compose.runOnIdle { vm.district("Quận 10") }
        compose.onNodeWithText(store.name).assertDoesNotExist()
    }
}
