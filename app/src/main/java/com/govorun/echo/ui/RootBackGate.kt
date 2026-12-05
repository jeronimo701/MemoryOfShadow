package com.govorun.echo.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.govorun.echo.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val REPEAT_BACK_MS = 2_000L

/** Only the unobstructed library may leave the task. This state must never survive a pause or a modal. */
@Composable
internal fun RootBackGate(enabled: Boolean, snackbar: SnackbarHostState, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lifecycle = visibleLifecycle()
    val windowInfo = LocalWindowInfo.current
    val hint = stringResource(R.string.notebook_back_again)
    var armedAt by remember { mutableStateOf<Long?>(null) }
    var prompt by remember { mutableStateOf<Job?>(null) }
    fun reset() {
        armedAt = null
        prompt?.cancel()
        prompt = null
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) reset()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            reset()
        }
    }
    LaunchedEffect(enabled) { if (!enabled) reset() }
    LaunchedEffect(windowInfo) {
        var wasFocused = false
        snapshotFlow { windowInfo.isWindowFocused }.collect { focused ->
            if (wasFocused && !focused) reset()
            wasFocused = focused
        }
    }
    BackHandler(enabled = enabled) {
        val now = SystemClock.elapsedRealtime()
        val previous = armedAt
        if (previous != null && now - previous in 0 until REPEAT_BACK_MS) {
            reset()
            onExit()
        } else {
            reset()
            armedAt = now
            // Do not hide, delay or replace another confirmation (for example Undo after deletion).
            if (snackbar.currentSnackbarData == null) {
                prompt = scope.launch {
                    withTimeoutOrNull(REPEAT_BACK_MS) { snackbar.showSnackbar(hint, duration = SnackbarDuration.Indefinite) }
                }
            }
        }
    }
}

