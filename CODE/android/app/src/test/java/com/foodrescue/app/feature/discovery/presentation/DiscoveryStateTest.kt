package com.foodrescue.app.feature.discovery.presentation

import com.foodrescue.app.core.common.GeoPoint
import com.foodrescue.app.feature.discovery.data.LocalCatalogRepository
import org.junit.Assert.*
import org.junit.Test

class DiscoveryStateTest {
    private val catalogBoxes = LocalCatalogRepository().getBoxes()

    @Test fun `map and list share filters and group multiple boxes from one store`() {
        val first = catalogBoxes.first().copy(distanceMeters = -1)
        val second = first.copy(id = 99, price = 25000)
        val state = DiscoveryUiState(source = listOf(first, second, catalogBoxes[1]), query = "ban mai")
        assertEquals(2, state.boxes.size)
        assertEquals(1, state.shops.size)
        assertEquals(2L, state.shops.single().count)
        assertEquals(25000L, state.shops.single().fromPrice)
        assertEquals(listOf(99), state.mapPresentation.boxes.map { it.id })
        assertEquals(1L, state.copy(storeResults = true).presentation.total)
    }

    @Test fun `distance stays hidden until a location is supplied`() {
        assertTrue(DiscoveryUiState(source = catalogBoxes).catalog.all { it.distanceMeters == -1 })
        val located = DiscoveryUiState(source = catalogBoxes, point = GeoPoint(10.7694, 106.6989))
        assertEquals(0, located.catalog.first().distanceMeters)
        assertNotNull(located.point)
    }

    @Test fun `empty results and unavailable coordinates do not create pins`() {
        assertEquals(0, DiscoveryUiState(source = catalogBoxes, query = "khong co cua hang nay").mapPresentation.boxes.size)
        val missing = DiscoveryUiState(source = listOf(catalogBoxes.first().copy(location = null)))
        assertEquals(1, missing.boxes.size)
        assertTrue(missing.mapPresentation.boxes.isEmpty())
        assertEquals(1, missing.mapPresentation.totalResults)
    }

    @Test fun `zero stock is displayed as sold out`() {
        assertFalse(catalogBoxes.first().copy(remaining = 0).isAvailable)
    }

}
