package org.librehu.dashcam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/*
 * Helpers of the LibreHU UI checklist (vault: skill librehu-ui-checklist, tools/ui-render/CarUx.kt.txt), copied from
 * LibreHU-service's ui/CarUx.kt and ui/Components.kt (21/12/2026): the same ones in every LibreHU app.
 */

/**
 * Focus for the steering wheel and front keys: as soon as a key is used (input mode Keyboard), the element carrying
 * this modifier takes the focus, so the first key press lands on something visible. Touch use is unchanged (no ring).
 */
@Composable
fun Modifier.initialFocus(key: Any? = Unit): Modifier {
    val requester = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    LaunchedEffect(key) {
        snapshotFlow { input.inputMode }.collect { if (it == InputMode.Keyboard) runCatching { requester.requestFocus() } }
    }
    return focusRequester(requester)
}

/**
 * Buttons that read as one connected group (Material 3 Expressive) when they fit on one line, and as separate
 * buttons over several lines when they do not: a connected group broken over two lines loses its shape.
 * [item] draws button [i]; `connected` says which shapes to give it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FitGroup(
    count: Int,
    modifier: Modifier = Modifier,
    fallback: (@Composable () -> Unit)? = null,
    item: @Composable (i: Int, connected: Boolean) -> Unit,
) {
    // The slots outlive one measure and are recomposed on their own: they read the current count, never the one
    // of their first composition (with a stale count, item(i) ran past the end of a list that got shorter, and
    // Compose never got idle: crash or frozen screen).
    val n by rememberUpdatedState(count)
    SubcomposeLayout(modifier) { constraints ->
        val gap = ButtonGroupDefaults.ConnectedSpaceBetween.roundToPx()
        val widths = subcompose("probe") { for (i in 0 until n) item(i, true) }.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val connected = widths.sum() + gap * (n - 1).coerceAtLeast(0) <= constraints.maxWidth
        val content =
            subcompose("content") {
                if (connected) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) { for (i in 0 until n) item(i, true) }
                } else if (fallback != null) {
                    // Too wide for one line: the caller's drop-down list (control 25).
                    fallback()
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (i in 0 until n) item(i, false)
                    }
                }
            }.map { it.measure(constraints.copy(minWidth = 0)) }
        // At least the minimum width: a smaller layout would be centred by its parent (fillMaxWidth).
        val w = maxOf(content.maxOfOrNull { it.width } ?: 0, constraints.minWidth)
        val h = content.maxOfOrNull { it.height } ?: 0
        layout(w, h) { content.forEach { it.placeRelative(0, 0) } }
    }
}

/**
 * Colours of the choice buttons, the same in every LibreHU app: the chosen one in the primary colour, the others on
 * a container that stands out from the rows (surface container highest).
 */
@Composable
fun choiceColors(): ToggleButtonColors =
    ToggleButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )

/**
 * Shapes of button [i] of a connected group of [count]: Material's own, as the M3E spec draws them (the checked
 * button turns round; keeping its corners, as before 21/12/2026, was not M3E).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun connectedShapes(
    i: Int,
    count: Int,
): ToggleButtonShapes {
    if (count <= 1) return ToggleButtonDefaults.shapesFor(SIZE_M)
    return when (i) {
        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
        count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
    }
}
