package org.librehu.dashcam.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import org.librehu.dashcam.R
import org.librehu.dashcam.Settings
import org.librehu.dashcam.car.CarLink
import org.librehu.dashcam.car.CarValue
import org.librehu.dashcam.car.ValueSource
import org.librehu.dashcam.config.SpeedSource
import org.librehu.dashcam.config.SpeedUnit
import org.librehu.dashcam.motion.GForce
import org.librehu.dashcam.motion.GSource
import org.librehu.dashcam.motion.LocationHub
import org.librehu.dashcam.overlay.OverlayData

/** Why an engine value shows « -- » (nothing for 5 s from that source counts as missing, CarSnapshot). */
private fun missingReason(source: ValueSource): Int =
    when (source) {
        ValueSource.OBD -> R.string.status_obd_no_data
        ValueSource.CAN -> R.string.status_can_no_data
        ValueSource.AUTO -> R.string.gauge_no_data
    }

/** Racing dashboard: speed, chosen engine values (OBD-II and / or CAN through LibreHU-service), G-force meter. */
@Composable
fun RacingScreen(
    onChooseGauges: () -> Unit,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    val p = CarColors.palette
    val c = MaterialTheme.colorScheme
    val settings = remember { Settings(context) }
    val source = remember { settings.racingSpeed }
    val unit = remember { settings.unit }
    val gauges = remember { settings.gauges }
    // GPS, car link and motion sensor only while the screen is shown: not behind another app.
    LifecycleStartEffect(Unit) {
        LocationHub.start(context)
        CarLink.start(context)
        val carSpeed =
            when (source) {
                SpeedSource.GPS -> null
                SpeedSource.OBD -> ValueSource.OBD
                SpeedSource.CAN -> ValueSource.CAN
                SpeedSource.AUTO -> ValueSource.AUTO
            }
        GForce.start(context, settings.gSource, settings.gravity, settings.gInvert, carSpeed)
        onStopOrDispose {
            GForce.stop()
            CarLink.stop(context)
            LocationHub.stop(context)
        }
    }
    val car by CarLink.car.collectAsStateWithLifecycle()
    val fix by LocationHub.fix.collectAsStateWithLifecycle()
    val g by GForce.sample.collectAsStateWithLifecycle()
    val peaks by GForce.peaks.collectAsStateWithLifecycle()
    var maxSpeed by remember { mutableDoubleStateOf(0.0) }
    var tick by remember { mutableIntStateOf(0) }
    Every(500) { tick++ }
    // Recomputed on car / GPS changes and by the ticker (values older than 5 s turn into « -- »).
    val kmh = remember(car, fix, tick) { OverlayData.speedKmh(source, car, fix) }
    LaunchedEffect(kmh) { if (kmh != null && kmh > maxSpeed) maxSpeed = kmh }
    val speedBlock: @Composable (Modifier) -> Unit = { m ->
        Column(
            m.background(p.surface, cardShape()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            val shown = kmh?.let { if (unit == SpeedUnit.MPH) it / 1.609344 else it }
            Text(shown?.roundToInt()?.toString() ?: "--", color = p.text, style = SpeedNumber, maxLines = 1)
            Text(if (unit == SpeedUnit.MPH) "mph" else "km/h", color = p.textDim, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(speedSourceLabel(source)), color = p.accent, style = MaterialTheme.typography.bodySmall)
            if (kmh == null) {
                // Automatic falls back on the GPS: without a fix, that is what is missing.
                val reason =
                    when (source) {
                        SpeedSource.GPS -> R.string.status_gps_no_fix
                        SpeedSource.OBD -> R.string.status_obd_no_data
                        SpeedSource.CAN -> R.string.status_can_no_data
                        SpeedSource.AUTO -> if (fix == null) R.string.status_gps_no_fix else R.string.status_no_car_data
                    }
                Text(stringResource(reason), color = p.warning, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
            val maxShown = if (unit == SpeedUnit.MPH) maxSpeed / 1.609344 else maxSpeed
            Text(stringResource(R.string.racing_max, maxShown.roundToInt()), color = p.textDim, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            // Full screen: « Menu » back to the menu (first key focus); here it leaves « Reset » its whole width.
            MenuButton(Modifier.fillMaxWidth().initialFocus()) { onMenu() }
        }
    }
    val forceBlock: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth().background(p.surface, cardShape()).padding(12.dp), contentAlignment = Alignment.Center) {
                GMeter(g.lateral, g.longitudinal, g.valid)
            }
            // Peaks over the full width, the button below: side by side, the button took its whole width first and
            // left the text a few letters a line.
            Column(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.racing_peaks, fmt(peaks.braking), fmt(peaks.accel), fmt(peaks.left), fmt(peaks.right)),
                    color = p.textDim,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(stringResource(gSourceLabel(g.source)), color = p.accent, style = MaterialTheme.typography.bodySmall)
            }
            // A secondary action: tonal, size M.
            BigButton(stringResource(R.string.racing_reset), Icons.Filled.RestartAlt, c.secondaryContainer, c.onSecondaryContainer, Modifier.fillMaxWidth(), SIZE_M) {
                GForce.resetPeaks()
                maxSpeed = 0.0
            }
        }
    }
    val engineBlock: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (gauges.isEmpty()) {
                MessageCard(stringResource(R.string.racing_no_gauge), stringResource(R.string.racing_choose), Icons.Filled.Speed, Modifier.fillMaxSize(), onChooseGauges)
            }
            gauges.chunked(2).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (v, s) ->
                        val value = remember(car, tick) { car.value(v, s) }
                        Gauge(v, value, if (value == null) missingReason(s) else null, Modifier.weight(1f).fillMaxHeight())
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth < 600.dp) {
            // A phone: one block under the other (side by side, each was a third of 360 dp wide).
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Car.gap)) {
                speedBlock(Modifier.fillMaxWidth())
                forceBlock(Modifier.fillMaxWidth().height(460.dp))
                engineBlock(Modifier.fillMaxWidth().height(if (gauges.size > 2) 460.dp else 230.dp))
            }
        } else {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Car.gap)) {
                speedBlock(Modifier.weight(1f).fillMaxHeight())
                forceBlock(Modifier.weight(1f).fillMaxHeight())
                engineBlock(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

private fun fmt(x: Float) = String.format(Locale.getDefault(), "%.2f", x)

@Composable
private fun Gauge(
    v: CarValue,
    value: Double?,
    missing: Int?,
    modifier: Modifier,
) {
    val p = CarColors.palette
    // Read at a glance while driving: 20 sp at least (bodySmall); the source is in Settings › Racing, the reason of a
    // missing value here instead.
    Column(modifier.background(p.surface, cardShape()).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(v.label), color = p.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val text =
            when {
                value == null -> "--"
                v.decimals == 0 -> value.roundToInt().toString()
                else -> String.format(Locale.getDefault(), "%.${v.decimals}f", value)
            }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(text, color = p.text, style = MaterialTheme.typography.headlineLargeEmphasized, maxLines = 1)
            Text(" " + v.unit, color = p.textDim, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        val f = ((value ?: 0.0) / v.max).toFloat().coerceIn(0f, 1f)
        // The value against its maximum: the M3E determinate linear progress indicator (gap and stop indicator of the
        // spec), not a hand-made bar.
        LinearProgressIndicator(
            progress = { f },
            modifier = Modifier.fillMaxWidth(),
            color = if (f > 0.9f) p.record else p.accent,
            trackColor = p.surfaceHigh,
        )
        // Three lines: the reason must be readable in a gauge a sixth of the screen wide.
        if (missing != null) Text(stringResource(missing), color = p.warning, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Circle of ±1.5 g, rings every 0.5 g, the last 3 s as a trail. */
@Composable
private fun GMeter(
    lateral: Float,
    longitudinal: Float,
    valid: Boolean,
) {
    val p = CarColors.palette
    val trail = remember { ArrayDeque<Offset>() }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(lateral, longitudinal) {
        trail.addLast(Offset(lateral, -longitudinal))
        while (trail.size > 60) trail.removeFirst()
        version++
    }
    Canvas(Modifier.fillMaxHeight().aspectRatio(1f)) {
        if (version < 0) return@Canvas
        val r = size.minDimension / 2
        val c = center
        val scale = r / 1.5f
        listOf(1f / 3, 2f / 3, 1f).forEach { drawCircle(p.textDim.copy(alpha = 0.5f), r * it, c, style = Stroke(2f)) }
        drawLine(p.textDim.copy(alpha = 0.5f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), 2f)
        drawLine(p.textDim.copy(alpha = 0.5f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), 2f)
        trail.forEachIndexed { i, o ->
            val a = (i + 1f) / trail.size
            drawCircle(p.accent.copy(alpha = 0.15f + 0.35f * a), 5f, Offset(c.x + o.x * scale, c.y + o.y * scale))
        }
        if (valid) drawCircle(p.accent, 16f, Offset(c.x + (lateral * scale).coerceIn(-r, r), c.y - (longitudinal * scale).coerceIn(-r, r)))
    }
    val total = kotlin.math.sqrt(lateral * lateral + longitudinal * longitudinal)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
        // On the panel's colour: the outer ring does not cross the number on a phone.
        Text(
            String.format(Locale.getDefault(), "%.2f g", total),
            Modifier.background(p.surface, cardShape()).padding(end = 6.dp),
            color = p.text,
            style = MaterialTheme.typography.titleLargeEmphasized,
        )
    }
}

fun speedSourceLabel(s: SpeedSource): Int =
    when (s) {
        SpeedSource.AUTO -> R.string.source_auto
        SpeedSource.GPS -> R.string.source_gps
        SpeedSource.OBD -> R.string.source_obd
        SpeedSource.CAN -> R.string.source_can
    }

fun valueSourceLabel(s: ValueSource): Int =
    when (s) {
        ValueSource.AUTO -> R.string.source_auto
        ValueSource.OBD -> R.string.source_obd
        ValueSource.CAN -> R.string.source_can
    }

fun gSourceLabel(s: GSource): Int =
    when (s) {
        GSource.AUTO -> R.string.source_auto
        GSource.INTERNAL -> R.string.g_internal
        GSource.EXTERNAL -> R.string.g_external
        GSource.COMPUTED -> R.string.g_computed
    }

/**
 * The speed, the one M3E editorial treatment of the screen (m3.material.io Typography > Editorial treatments: a big
 * text-led moment, one style per page, kept as a token): the theme's emphasized display style at 140 sp.
 */
private val SpeedNumber: TextStyle
    @Composable get() = MaterialTheme.typography.displayLargeEmphasized.copy(fontSize = 140.sp, lineHeight = 140.sp)
