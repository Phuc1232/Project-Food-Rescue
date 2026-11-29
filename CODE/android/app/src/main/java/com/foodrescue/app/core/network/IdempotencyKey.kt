package com.foodrescue.app.core.network

import java.util.UUID

/**
 * One key per user intent (place order, cancel, hand over...). Keep it (e.g. in SavedStateHandle) and send the
 * same key with the same payload when retrying; create a new one only for a new intent.
 */
@JvmInline
value class IdempotencyKey(val value: String) {
    companion object { fun new() = IdempotencyKey(UUID.randomUUID().toString()) }
}
