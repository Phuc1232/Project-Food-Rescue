package com.foodrescue.backend

import com.foodrescue.geography.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class WardBoundariesTest {
    @Test fun `district one and Binh Thanh use the same bounds`() {
        assertEquals(WardPinStatus.MATCH, WardBoundaries.checkPin("26740", 10.7769, 106.7009).status)
        assertEquals(WardPinResult(WardPinStatus.MISMATCH, "Phường Bến Thành"), WardBoundaries.checkPin("26740", 10.7721, 106.6956))
        for ((lat, lon) in listOf(10.7947 to 106.7218, 10.795 to 106.7221))
            assertEquals(WardPinStatus.MATCH, WardBoundaries.checkPin("26956", lat, lon).status)
        assertEquals(WardPinStatus.UNKNOWN, WardBoundaries.checkPin("00000", 10.795, 106.7221).status)
    }

    @Test fun `edges vertices and holes are classified at submission precision`() {
        val outer = BoundaryRing(intArrayOf(0,0, 10,0, 10,10, 0,10, 0,0))
        val hole = BoundaryRing(intArrayOf(2,2, 4,2, 4,4, 2,4, 2,2))
        val polygon = WardPolygon(outer, listOf(hole))
        assertTrue(polygon.covers(100, 50))
        assertTrue(polygon.covers(100, 100))
        assertTrue(polygon.covers(20, 30))
        assertFalse(polygon.covers(30, 30))
        assertFalse(polygon.covers(101, 50))
    }
}
