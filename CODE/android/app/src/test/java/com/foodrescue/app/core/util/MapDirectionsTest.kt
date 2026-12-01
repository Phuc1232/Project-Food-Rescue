package com.foodrescue.app.core.util

import com.foodrescue.app.core.common.PickupLocation
import org.junit.Assert.*
import org.junit.Test

class MapDirectionsTest {
    private val destination = PickupLocation(10.7694, 106.6989, "Địa chỉ cửa hàng")

    @Test fun fallsBackToBrowserWithTheSameDestination() {
        val attempts = mutableListOf<Pair<String, String?>>()
        val opened = openDirectionsWithFallback(destination) { url, app ->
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
        assertTrue(openDirectionsWithFallback(destination) { _, _ -> attempts++; true })
        assertEquals(1, attempts)
        assertFalse(openDirectionsWithFallback(destination) { _, _ -> false })
    }
}
