package com.foodrescue.app.core.util

import com.foodrescue.app.core.common.PickupLocation
import org.junit.Assert.*
import org.junit.Test

class MapDirectionsTest {
    private val destination = PickupLocation(10.7694, 106.6989, "Địa chỉ cửa hàng")

    @Test fun fallsBackToBrowserWithTheSameDestination() {
        val attempts = mutableListOf<Pair<String, String?>>()
        val opened = openMapWithFallback(directionsUrl(destination)) { url, app ->
            attempts += url to app
            app == null
        }
        assertTrue(opened)
        assertEquals(listOf(GOOGLE_MAPS_PACKAGE, null), attempts.map { it.second })
        assertEquals(1, attempts.map { it.first }.distinct().size)
        assertTrue(attempts.first().first.contains("destination=10.7694%2C106.6989"))
        assertFalse(attempts.first().first.contains("origin="))
        assertFalse(attempts.first().first.contains(destination.address))
    }

    @Test fun nativeSuccessDoesNotOpenBrowserAndMissingHandlersReportFailure() {
        var attempts = 0
        assertTrue(openMapWithFallback(directionsUrl(destination)) { _, _ -> attempts++; true })
        assertEquals(1, attempts)
        assertFalse(openMapWithFallback(directionsUrl(destination)) { _, _ -> false })
    }

    @Test fun addressSearchPreservesVietnameseAndReservedCharactersThroughBrowserFallback() {
        val address = "2/5 Võ Oanh & ngõ #1, TP. Hồ Chí Minh"
        val url = addressSearchUrl(address)
        assertTrue(url.startsWith("https://www.google.com/maps/search/?api=1&query="))
        val query = java.net.URI(url).rawQuery.split('&').single { it.startsWith("query=") }
        assertEquals(address, java.net.URLDecoder.decode(query.removePrefix("query="), "UTF-8"))
        val attempts = mutableListOf<Pair<String, String?>>()
        assertTrue(openMapWithFallback(url) { target, app -> attempts += target to app; app == null })
        assertEquals(listOf(url to GOOGLE_MAPS_PACKAGE, url to null), attempts)
    }
}
