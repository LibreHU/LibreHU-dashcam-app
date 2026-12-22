package org.librehu.dashcam.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/**
 * Runs [action] at once, then every [ms] while the screen is shown: nothing runs behind another app, and coming back
 * (from Android's settings, say) runs it at once. Starts again when [key] changes.
 */
@Composable
internal fun Every(
    ms: Long,
    key: Any? = null,
    action: suspend () -> Unit,
) {
    val run by rememberUpdatedState(action)
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, ms, key) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                run()
                delay(ms)
            }
        }
    }
}
