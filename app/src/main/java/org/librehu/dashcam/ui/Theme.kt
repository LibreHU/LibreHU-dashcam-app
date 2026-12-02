package org.librehu.dashcam.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat

/** Colours of the screens: LibreHU Launcher's palette (its « modern » style looks like Android Auto). */
data class CarPalette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val accent: Color,
    val onAccent: Color,
    val text: Color,
    val textDim: Color,
    val square: Boolean = false,
) {
    val record = Color(0xFFE53935)

    /** Warning text and icons on [surface] / [background]: light orange reads on dark (9.5:1), dark orange on light (5:1). */
    val warning = if (dark) Color(0xFFFFB74D) else Color(0xFFB45309)
    val ok = Color(0xFF81C995)

    companion object {
        /** The launcher's modern dark palette, used without the launcher. */
        val DARK =
            CarPalette(
                dark = true,
                background = Color(0xFF000000),
                surface = Color(0xFF1E1F22),
                surfaceHigh = Color(0xFF2B2D31),
                accent = Color(0xFF8AB4F8),
                onAccent = Color(0xFF202124),
                text = Color(0xFFE8EAED),
                textDim = Color(0xFF9AA0A6),
            )

        val LIGHT =
            CarPalette(
                dark = false,
                background = Color(0xFFF1F3F4),
                surface = Color(0xFFFFFFFF),
                surfaceHigh = Color(0xFFE8EAED),
                accent = Color(0xFF1A73E8),
                onAccent = Color(0xFFFFFFFF),
                text = Color(0xFF202124),
                textDim = Color(0xFF5F6368),
            )
    }
}

object CarColors {
    var palette: CarPalette by mutableStateOf(CarPalette.DARK)
}

@Composable
fun CarTheme(content: @Composable () -> Unit) {
    val p = CarColors.palette
    val scheme =
        if (p.dark) {
            darkColorScheme(
                primary = p.accent,
                onPrimary = p.onAccent,
                background = p.background,
                onBackground = p.text,
                surface = p.surface,
                onSurface = p.text,
                surfaceVariant = p.surfaceHigh,
                onSurfaceVariant = p.textDim,
                secondaryContainer = p.surfaceHigh,
                onSecondaryContainer = p.text,
                error = Color(0xFFF28B82),
            )
        } else {
            lightColorScheme(
                primary = p.accent,
                onPrimary = p.onAccent,
                background = p.background,
                onBackground = p.text,
                surface = p.surface,
                onSurface = p.text,
                surfaceVariant = p.surfaceHigh,
                onSurfaceVariant = p.textDim,
                secondaryContainer = p.surfaceHigh,
                onSecondaryContainer = p.text,
                error = Color(0xFFD93025),
            )
        }
    MaterialTheme(colorScheme = scheme, content = content)
}

/**
 * Follows the theme of LibreHU Launcher: `content://org.librehu.launcher.theme/theme` (dark, accent, style and the
 * whole palette) and its `THEME_CHANGED` broadcast; without the launcher, Android's night mode with the modern palette.
 */
class ThemeFollower(
    private val context: Context,
) {
    private val main = Handler(Looper.getMainLooper())

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                c: Context,
                intent: Intent,
            ) = refresh()
        }

    private val observer =
        object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = refresh()
        }

    fun start() {
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_THEME_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        runCatching { context.contentResolver.registerContentObserver(URI, false, observer) }
        refresh()
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
    }

    fun refresh() {
        CarColors.palette = read(context) ?: fallback()
    }

    private fun fallback(): CarPalette {
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return if (night == Configuration.UI_MODE_NIGHT_NO) CarPalette.LIGHT else CarPalette.DARK
    }

    companion object {
        const val ACTION_THEME_CHANGED = "org.librehu.action.THEME_CHANGED"
        val URI: Uri = Uri.parse("content://org.librehu.launcher.theme/theme")

        fun read(context: Context): CarPalette? =
            runCatching {
                context.contentResolver.query(URI, null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    val dark = c.int("dark", 1) != 0
                    val base = if (dark) CarPalette.DARK else CarPalette.LIGHT
                    val style = c.string("style") ?: "modern"
                    CarPalette(
                        dark = dark,
                        background = c.color("background") ?: base.background,
                        surface = c.color("surface") ?: base.surface,
                        surfaceHigh = c.color("surface_high") ?: base.surfaceHigh,
                        accent = c.color("accent") ?: base.accent,
                        onAccent = c.color("on_accent") ?: base.onAccent,
                        text = c.color("text") ?: base.text,
                        textDim = c.color("text_dim") ?: base.textDim,
                        square = style == "factory",
                    )
                }
            }.getOrNull()

        private fun Cursor.int(
            name: String,
            default: Int,
        ): Int {
            val i = getColumnIndex(name)
            return if (i < 0) default else getInt(i)
        }

        private fun Cursor.string(name: String): String? {
            val i = getColumnIndex(name)
            return if (i < 0) null else getString(i)
        }

        /** Opaque ARGB colour of column [name], null when absent or 0 (older launchers). */
        private fun Cursor.color(name: String): Color? {
            val i = getColumnIndex(name)
            if (i < 0) return null
            val v = getInt(i)
            return if (v == 0) null else Color(v)
        }
    }
}
