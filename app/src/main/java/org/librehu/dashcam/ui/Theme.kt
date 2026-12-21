package org.librehu.dashcam.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.librehu.dashcam.R

/*
 * The app's look: Material 3 Expressive, the same as LibreHU-service (its ui/Theme.kt), sized for a car (body text at
 * 24 sp, nothing under 20 sp). Wallpaper colours (Material You) on Android 12 and later, a blue seed scheme below
 * (stock Android 9 and LineageOS 16 / 17); dark with the headlights (Android's night mode, or LibreHU Launcher's
 * theme) and the launcher's accent. Google Sans Flex (SIL OFL 1.1, third_party/GoogleSansFlex-OFL.txt). Until
 * 21/12/2026 the app redrew itself in the launcher's whole palette (square corners in its factory style).
 */

/** Colours the screens read directly ([CarColors]): derived from the Material scheme of the moment. */
data class CarPalette(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val accent: Color,
    val onAccent: Color,
    val text: Color,
    val textDim: Color,
) {
    /** Recording dot and alarm bars: a red that stands out from the surfaces (3:1 at least). */
    val record = if (dark) Color(0xFFE53935) else Color(0xFFC62828)

    /** Red buttons (Record, Protect, delete): white text on it at 5.6:1 (the brighter red gave 4.2:1). */
    val recordButton = Color(0xFFC62828)
    val onRecordButton = Color.White

    /** Warning text and icons on [surface] / [background]: light orange reads on dark (9.5:1), dark orange on light (5:1). */
    val warning = if (dark) Color(0xFFFFB74D) else Color(0xFFB45309)

    companion object {
        fun from(
            s: ColorScheme,
            dark: Boolean,
        ) = CarPalette(
            dark = dark,
            background = s.surfaceContainer,
            surface = s.surfaceContainerHigh,
            surfaceHigh = s.surfaceContainerHighest,
            accent = s.primary,
            onAccent = s.onPrimary,
            text = s.onSurface,
            textDim = s.onSurfaceVariant,
        )

        /** Before the first composition and without the launcher: the seed schemes. */
        val DARK: CarPalette get() = from(SeedDark, true)
        val LIGHT: CarPalette get() = from(SeedLight, false)
    }
}

/** Car UI colours; snapshot state so the screens recompose when the theme changes (headlights). */
object CarColors {
    var palette: CarPalette by mutableStateOf(CarPalette.DARK)
}

internal val SeedDark =
    darkColorScheme(
        primary = Color(0xFF94CDF7),
        onPrimary = Color(0xFF00344F),
        primaryContainer = Color(0xFF004C70),
        onPrimaryContainer = Color(0xFFCAE6FF),
        secondary = Color(0xFFB6C9D8),
        onSecondary = Color(0xFF21323E),
        secondaryContainer = Color(0xFF374955),
        onSecondaryContainer = Color(0xFFD2E5F5),
        tertiary = Color(0xFFE9BF8F),
        onTertiary = Color(0xFF442B07),
        tertiaryContainer = Color(0xFF5E411B),
        onTertiaryContainer = Color(0xFFFFDDB8),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = Color(0xFF0F1417),
        onBackground = Color(0xFFDFE3E7),
        surface = Color(0xFF0F1417),
        onSurface = Color(0xFFDFE3E7),
        surfaceVariant = Color(0xFF41484D),
        onSurfaceVariant = Color(0xFFC1C7CE),
        outline = Color(0xFF8B9198),
        outlineVariant = Color(0xFF41484D),
        inverseSurface = Color(0xFFDFE3E7),
        inverseOnSurface = Color(0xFF2C3134),
        inversePrimary = Color(0xFF2A6A92),
        surfaceDim = Color(0xFF0F1417),
        surfaceBright = Color(0xFF353A3D),
        surfaceContainerLowest = Color(0xFF0A0F12),
        surfaceContainerLow = Color(0xFF171C20),
        surfaceContainer = Color(0xFF1B2024),
        surfaceContainerHigh = Color(0xFF262B2E),
        surfaceContainerHighest = Color(0xFF303539),
    )

internal val SeedLight =
    lightColorScheme(
        primary = Color(0xFF2A6A92),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCAE6FF),
        onPrimaryContainer = Color(0xFF001E30),
        secondary = Color(0xFF4F6170),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD2E5F5),
        onSecondaryContainer = Color(0xFF0B1D29),
        tertiary = Color(0xFF775A2F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDDB8),
        onTertiaryContainer = Color(0xFF2A1800),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        background = Color(0xFFF6FAFE),
        onBackground = Color(0xFF171C20),
        surface = Color(0xFFF6FAFE),
        onSurface = Color(0xFF171C20),
        surfaceVariant = Color(0xFFDDE3EA),
        onSurfaceVariant = Color(0xFF41484D),
        outline = Color(0xFF71787E),
        outlineVariant = Color(0xFFC1C7CE),
        inverseSurface = Color(0xFF2C3134),
        inverseOnSurface = Color(0xFFEDF1F5),
        inversePrimary = Color(0xFF94CDF7),
        surfaceDim = Color(0xFFD6DADF),
        surfaceBright = Color(0xFFF6FAFE),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F4F8),
        surfaceContainer = Color(0xFFEAEEF2),
        surfaceContainerHigh = Color(0xFFE4E9ED),
        surfaceContainerHighest = Color(0xFFDFE3E7),
    )

private fun sans(w: Int) = Font(R.font.google_sans_flex, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

internal val GoogleSans = FontFamily(sans(400), sans(500), sans(600), sans(700))

private fun style(
    size: Int,
    line: Int,
    weight: Int = 400,
) = TextStyle(fontFamily = GoogleSans, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight))

/** The Material type scale, enlarged for a car screen seen from the driver's seat (body 24 sp, nothing under 20 sp). */
internal val CarTypography =
    Typography(
        displayLarge = style(72, 80),
        displayMedium = style(60, 68),
        displaySmall = style(52, 60),
        headlineLarge = style(44, 52),
        headlineMedium = style(36, 44),
        headlineSmall = style(30, 38),
        titleLarge = style(28, 36, 500),
        titleMedium = style(26, 32, 500),
        titleSmall = style(24, 30, 500),
        bodyLarge = style(24, 32),
        bodyMedium = style(22, 30),
        bodySmall = style(20, 28),
        labelLarge = style(22, 28, 500),
        labelMedium = style(20, 26, 500),
        labelSmall = style(20, 26, 500),
        // M3E emphasized styles at the same car sizes (titles, key actions), weight one step up.
        displayLargeEmphasized = style(72, 80, 500),
        displayMediumEmphasized = style(60, 68, 500),
        displaySmallEmphasized = style(52, 60, 500),
        headlineLargeEmphasized = style(44, 52, 500),
        headlineMediumEmphasized = style(36, 44, 500),
        headlineSmallEmphasized = style(30, 38, 500),
        titleLargeEmphasized = style(28, 36, 700),
        titleMediumEmphasized = style(26, 32, 700),
        titleSmallEmphasized = style(24, 30, 700),
        bodyLargeEmphasized = style(24, 32, 500),
        bodyMediumEmphasized = style(22, 30, 500),
        bodySmallEmphasized = style(20, 28, 500),
        labelLargeEmphasized = style(22, 28, 700),
        labelMediumEmphasized = style(20, 26, 700),
        labelSmallEmphasized = style(20, 26, 700),
    )

/** Light / dark and accent from [ThemeFollower] (headlights → night mode, or the launcher's theme). */
object CarThemeState {
    var dark: Boolean by mutableStateOf(true)

    /** Accent chosen in LibreHU Launcher (ARGB), 0 without the launcher: then the wallpaper's or the seed colours. */
    var accent: Int by mutableIntStateOf(0)
}

/**
 * [base] with its primary roles taken from the launcher's [accent], as every LibreHU app follows it: the accent on
 * a dark theme, a darker shade on a light one (readable text on it), containers mixed with the surface.
 */
internal fun withAccent(
    base: ColorScheme,
    accent: Int,
    dark: Boolean,
): ColorScheme {
    val a = Color(accent or 0xFF000000.toInt())
    val primary = if (dark) a else lerp(a, Color.Black, 0.35f)
    val onPrimary = if (primary.luminance() > 0.45f) Color.Black else Color.White
    val container = lerp(a, base.surface, if (dark) 0.62f else 0.78f)
    val onContainer = if (dark) lerp(a, Color.White, 0.75f) else lerp(a, Color.Black, 0.7f)
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        inversePrimary = if (dark) lerp(a, Color.Black, 0.35f) else a,
        surfaceTint = primary,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CarTheme(content: @Composable () -> Unit) {
    val dark = CarThemeState.dark
    val context = LocalContext.current
    val preview = LocalInspectionMode.current
    // Wallpaper colours where the system has them (crDroid / LineageOS 19+), the seed scheme on Android 9 to 11.
    // The launcher's accent, when it gives one, wins over the wallpaper (the user chose it for all LibreHU apps).
    val accent = CarThemeState.accent
    val scheme: ColorScheme =
        remember(dark, preview, accent) {
            val base =
                when {
                    Build.VERSION.SDK_INT >= 31 && !preview -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                    dark -> SeedDark
                    else -> SeedLight
                }
            if (accent != 0) withAccent(base, accent, dark) else base
        }
    val palette = remember(scheme, dark) { CarPalette.from(scheme, dark) }
    SideEffect { if (CarColors.palette != palette) CarColors.palette = palette }
    // The palette of this very frame (the SideEffect above only lands after it): no flash of the old colours.
    if (CarColors.palette != palette) CarColors.palette = palette
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = CarTypography) {
        // Components keep their M3E size (M 56 dp, L 96 dp: m3.material.io specs); Material grows their touch area
        // to the car's 76 dp around them (Google Design for Driving).
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Car.target, content = content)
    }
}

/**
 * Follows LibreHU Launcher's light / dark theme and accent (`content://org.librehu.launcher.theme/theme` and its
 * `THEME_CHANGED` broadcast); without the launcher, Android's night mode (switched by LibreHU-service with the
 * headlights). The activity handles uiMode itself (no restart): [refresh] from its onConfigurationChanged.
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
        val (dark, accent) = read(context) ?: (nightMode(context) to 0)
        CarThemeState.dark = dark
        CarThemeState.accent = accent
    }

    companion object {
        const val ACTION_THEME_CHANGED = "org.librehu.action.THEME_CHANGED"
        val URI: Uri = Uri.parse("content://org.librehu.launcher.theme/theme")

        private fun nightMode(context: Context): Boolean = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_NO

        /** (dark, accent ARGB or 0) from the launcher, null without it. */
        fun read(context: Context): Pair<Boolean, Int>? =
            runCatching {
                context.contentResolver.query(URI, null, null, null, null)?.use { c ->
                    if (!c.moveToFirst()) return@use null
                    (c.int("dark", 1) != 0) to c.int("accent", 0)
                }
            }.getOrNull()

        private fun Cursor.int(
            name: String,
            default: Int,
        ): Int {
            val i = getColumnIndex(name)
            return if (i < 0) default else getInt(i)
        }
    }
}
