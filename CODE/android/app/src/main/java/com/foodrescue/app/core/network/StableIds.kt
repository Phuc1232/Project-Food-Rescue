package com.foodrescue.app.core.network

/**
 * The existing screens key boxes/stores by Int; server ids are UUIDs. Remote adapters keep the UUID next to a
 * stable positive Int derived from it (>= 10_000_000, disjoint from offline fixture ids and negative local ids).
 */
fun stableIntId(uuid: String): Int = 10_000_000 + (uuid.lowercase().hashCode() and 0x7fffffff) % (Int.MAX_VALUE - 10_000_000)
