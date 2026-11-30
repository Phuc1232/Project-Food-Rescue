package com.foodrescue.app.dashboard.customer

import org.junit.Assert.*
import org.junit.Test

class CustomerNavigationTest {
    @Test fun `back returns through box store map to originating search tab`() {
        val root = CustomerNavigation(tab = 1)
        val map = root.open("map")
        val store = map.open("store:1")
        val box = store.open("box:1")
        assertEquals(store, box.back())
        assertEquals(map, box.back().back())
        assertEquals(root, box.back().back().back())
        assertEquals(CustomerNavigation(), root.back())
    }

    @Test fun `reopening an existing destination avoids a navigation loop`() {
        val map = CustomerNavigation().open("map")
        assertEquals(map, map.open("store:1").open("box:1").open("map"))
    }

    @Test fun `switching tabs closes detail stack`() {
        assertEquals(CustomerNavigation(2), CustomerNavigation().open("box:1").selectTab(2))
    }
}
