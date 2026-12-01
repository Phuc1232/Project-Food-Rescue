package com.foodrescue.app.app.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.foodrescue.app.app.session.SessionViewModel
import com.foodrescue.app.core.designsystem.component.FoodRescueButton
import com.foodrescue.app.core.network.ApiError
import com.foodrescue.app.core.network.apiErrorOrNull
import com.foodrescue.app.core.network.userMessage
import com.foodrescue.app.di.NetworkModule
import com.foodrescue.app.feature.auth.domain.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Restores a server session from stored tokens (cold start / process death) before any role surface opens. */
@Composable
internal fun RestoreRemoteSession(repository: AuthRepository, session: SessionViewModel, onSignedOut: () -> Unit, modifier: Modifier = Modifier) {
    var attempt by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        error = null
        try {
            val restored = repository.currentSession()
            if (restored != null) session.signInRemote(restored) else session.signOut()
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (failure: Exception) { error = failure.apiErrorOrNull()?.userMessage() ?: "Chưa khôi phục được phiên đăng nhập." }
    }
    Column(modifier.fillMaxSize().systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val message = error
        if (message == null) { CircularProgressIndicator(); Text("Đang khôi phục phiên đăng nhập…") }
        else { Text(message); FoodRescueButton("Thử lại", { attempt++ }) }
        if (message != null) TextButton(onSignedOut) { Text("Đăng xuất") }
    }
}

@Composable
internal fun SessionProgress(message: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().systemBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text(message)
    }
}

/**
 * While signed in: leave on [com.foodrescue.app.core.network.SessionEvents.sessionExpired] (refresh refused, account
 * locked, logout elsewhere) and re-read /accounts/me periodically so roles and stores follow the server.
 */
@Composable
internal fun RemoteSessionWatcher(repository: AuthRepository, session: SessionViewModel, onExpired: () -> Unit) {
    val expired by rememberUpdatedState(onExpired)
    LaunchedEffect(Unit) { NetworkModule.sessionEvents.sessionExpired.collect { expired() } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(REFRESH_MILLIS)
                try { repository.currentSession()?.let(session::refreshRemote) ?: expired() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { if (failure.apiErrorOrNull() is ApiError.Unauthorized) expired() }
            }
        }
    }
}

private const val REFRESH_MILLIS = 60_000L
