package com.foodrescue.app.feature.discovery.presentation

import androidx.lifecycle.SavedStateHandle
import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import com.foodrescue.app.feature.discovery.domain.*
import org.junit.Assert.*
import org.junit.Test

class DiscoveryViewModelTest {
    private val box = LocalCatalogRepository().getBoxes().first().copy(id = 987, store = "Cửa hàng riêng")
    private val repository = object : CatalogRepository {
        override fun getBoxes() = listOf(box)
    }

    @Test fun usesTheInjectedCatalogInsteadOfGlobalFixtures() {
        val vm = DiscoveryViewModel(SavedStateHandle(), repository)
        assertEquals(listOf(987), vm.state.catalog.map { it.id })
        vm.search("cua hang rieng")
        assertEquals(listOf(987), vm.state.boxes.map { it.id })
    }

    @Test fun restoresSearchFiltersAndLocationAndManualAreaClearsCoordinates() {
        val saved = SavedStateHandle()
        val vm = DiscoveryViewModel(saved, repository)
        val filters = DiscoveryFilters(price = PriceRange(20000, 80000), sort = CatalogSort.PRICE)
        val point = GeoPoint(10.7694, 106.6989, 12f)
        vm.search("cửa hàng")
        vm.filters(filters)
        vm.kind(true)
        vm.location(point)
        val restored = DiscoveryViewModel(saved, repository)
        assertEquals("cửa hàng", restored.state.query)
        assertEquals(filters, restored.state.filters)
        assertEquals(point, restored.state.point)
        assertTrue(restored.state.storeResults)
        restored.district("Quận 3")
        assertEquals("Quận 3", DiscoveryViewModel(saved, repository).state.district)
        assertNull(DiscoveryViewModel(saved, repository).state.point)
    }

    @Test fun nearbySearchAndDistrictSelectionUseSeparateCriteria() {
        val vm = DiscoveryViewModel(SavedStateHandle(), repository)
        val point = GeoPoint(10.7694, 106.6989)
        vm.district("Quận 10")
        vm.location(point)
        assertNull(vm.state.searchCriteria.districtCode)
        assertEquals("Gần bạn · 5 km", vm.state.presentation.district)
        vm.resolvedArea(point, "Quận 4")
        assertEquals("Gần bạn · Quận 4 · 5 km", vm.state.presentation.district)
        assertEquals(listOf(987), vm.state.boxes.map { it.id })
        vm.district("Quận 10")
        vm.resolvedArea(point, "Quận 1")
        assertNull(vm.state.searchCriteria.point)
        assertEquals("Q10", vm.state.searchCriteria.districtCode)
        assertEquals("Quận 10", vm.state.presentation.district)
        assertTrue(vm.state.boxes.isEmpty())
    }

    @Test fun clearRemovesPreviousCustomerStateAndReloadsCatalog() {
        val saved = SavedStateHandle()
        var calls = 0
        val source = object : CatalogRepository {
            override fun getBoxes() = listOf(box.copy(id = ++calls))
        }
        val vm = DiscoveryViewModel(saved, source)
        vm.search("old search")
        vm.kind(true)
        vm.location(GeoPoint(10.77, 106.69))
        vm.clear()
        assertEquals("", vm.state.query)
        assertEquals(DiscoveryFilters(), vm.state.filters)
        assertNull(vm.state.point)
        assertFalse(vm.state.storeResults)
        assertEquals("Quận 1", vm.state.district)
        assertEquals(listOf(2), vm.state.catalog.map { it.id })
        assertEquals("", saved.get<String>("query"))
    }
}
