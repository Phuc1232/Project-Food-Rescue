package com.foodrescue.app.core.network

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Emits when the server session can no longer be refreshed; the app must return to sign-in. */
class SessionEvents {
    private val expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpired: SharedFlow<Unit> = expired.asSharedFlow()
    fun expire() { expired.tryEmit(Unit) }
}
