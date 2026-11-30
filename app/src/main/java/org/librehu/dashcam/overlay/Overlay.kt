package org.librehu.dashcam.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Typeface
import org.librehu.dashcam.Settings
import android.location.Location
import org.librehu.dashcam.car.CarLink
import org.librehu.dashcam.car.CarSnapshot
import org.librehu.dashcam.car.CarValue
import org.librehu.dashcam.car.ValueSource
import org.librehu.dashcam.config.Anchor
import org.librehu.dashcam.config.OverlayConfig
import org.librehu.dashcam.config.OverlayElement
import org.librehu.dashcam.config.OverlayKind
import org.librehu.dashcam.config.SpeedSource
import org.librehu.dashcam.config.SpeedUnit
import org.librehu.dashcam.motion.GForce
import org.librehu.dashcam.motion.GSample
import org.librehu.dashcam.motion.LocationHub
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** What the overlay shows at one moment (also written into the .srt subtitles). */
data class OverlayValues(
    val time: Long,
    val speed: String?,
    val position: String?,
    val engine: String?,
    val gforce: GSample?,
    val text: String,
)

/** Gathers the values from GPS, LibreHU-service and the G-force meter. */
object OverlayData {
    private val format: DateFormat
        get() = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM)

    /** Speed in km/h from [source] (car through LibreHU-service, or GPS), null when unknown. */
    fun speedKmh(
        source: SpeedSource,
        car: CarSnapshot = CarLink.car.value,
        fix: Location? = LocationHub.fix.value,
    ): Double? {
        val gps = fix?.takeIf { it.hasSpeed() }?.let { it.speed * 3.6 }
        return when (source) {
            SpeedSource.AUTO -> car.speedKmh(ValueSource.AUTO) ?: gps
            SpeedSource.GPS -> gps
            SpeedSource.OBD -> car.speedKmh(ValueSource.OBD)
            SpeedSource.CAN -> car.speedKmh(ValueSource.CAN)
        }
    }

    fun speedText(
        kmh: Double?,
        unit: SpeedUnit,
    ): String {
        if (kmh == null) return if (unit == SpeedUnit.MPH) "-- mph" else "-- km/h"
        return if (unit == SpeedUnit.MPH) "${(kmh / 1.609344).roundToInt()} mph" else "${kmh.roundToInt()} km/h"
    }

    fun value(
        v: CarValue,
        source: ValueSource,
    ): String {
        val x = CarLink.car.value.value(v, source) ?: return "--"
        return if (v.decimals == 0) x.roundToInt().toString() else String.format(Locale.getDefault(), "%.${v.decimals}f", x)
    }

    fun current(
        context: Context,
        settings: Settings,
        config: OverlayConfig,
    ): OverlayValues {
        val now = System.currentTimeMillis()
        val fix = LocationHub.fix.value
        val position = if (config.address) LocationHub.address.value ?: fix?.let(LocationHub::coordinates) else fix?.let(LocationHub::coordinates)
        val engine =
            if (config.element(OverlayKind.ENGINE).enabled) {
                settings.gauges.joinToString("   ") { (v, s) -> "${context.getString(v.label)} ${value(v, s)} ${v.unit}".trim() }
            } else {
                null
            }
        val g = if (config.element(OverlayKind.GFORCE).enabled) GForce.sample.value else null
        return OverlayValues(
            time = now,
            speed = speedText(speedKmh(config.speedSource), config.unit),
            position = position,
            engine = engine,
            gforce = g,
            text = config.customText,
        )
    }

    /** One line for the .srt subtitles. */
    fun subtitle(v: OverlayValues): String =
        listOfNotNull(format.format(Date(v.time)), v.speed, v.position, v.engine, v.text.ifBlank { null }).joinToString("  ")

    fun timeText(t: Long): String = format.format(Date(t))
}

/** Draws the overlay into a transparent Bitmap the size of the video picture. */
class OverlayRenderer(
    private val cameraName: String,
) {
    private val fill =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    private val stroke =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fill.typeface
            style = Paint.Style.STROKE
            color = Color.argb(220, 0, 0, 0)
            strokeJoin = Paint.Join.ROUND
        }
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)

    fun render(
        bitmap: Bitmap,
        config: OverlayConfig,
        values: OverlayValues,
    ) {
        val c = Canvas(bitmap)
        c.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val margin = h * 0.025f
        // Next free line per corner, from the edge.
        val used = HashMap<Anchor, Float>()
        for (e in config.elements) {
            if (!e.enabled) continue
            val size = h * e.size.ofHeight
            if (e.kind == OverlayKind.GFORCE) {
                val g = values.gforce ?: continue
                val r = size * 1.6f
                val block = 2 * r + size
                val y0 = used[e.anchor] ?: 0f
                used[e.anchor] = y0 + block + size * 0.3f
                val cx = x(e.anchor, w, margin, 2 * r) + r
                val cy = if (top(e.anchor)) margin + y0 + r else h - margin - y0 - r - size
                gMeter(c, cx, cy, r, g, e.color, size)
                continue
            }
            val text = text(e, values) ?: continue
            if (text.isBlank()) continue
            fill.textSize = size
            fill.color = e.color
            stroke.textSize = size
            stroke.strokeWidth = size * 0.16f
            val width = fill.measureText(text)
            val y0 = used[e.anchor] ?: 0f
            used[e.anchor] = y0 + size * 1.25f
            val x = x(e.anchor, w, margin, width)
            val baseline = if (top(e.anchor)) margin + y0 + size else h - margin - y0 - size * 0.25f
            c.drawText(text, x, baseline, stroke)
            c.drawText(text, x, baseline, fill)
        }
    }

    private fun text(
        e: OverlayElement,
        v: OverlayValues,
    ): String? =
        when (e.kind) {
            OverlayKind.TIME -> OverlayData.timeText(v.time)
            OverlayKind.SPEED -> v.speed
            OverlayKind.POSITION -> v.position
            OverlayKind.CAMERA -> cameraName
            OverlayKind.TEXT -> v.text
            OverlayKind.ENGINE -> v.engine
            OverlayKind.GFORCE -> null
        }

    private fun top(a: Anchor) = a == Anchor.TOP_LEFT || a == Anchor.TOP_CENTER || a == Anchor.TOP_RIGHT

    private fun x(
        a: Anchor,
        w: Float,
        margin: Float,
        width: Float,
    ): Float =
        when (a) {
            Anchor.TOP_LEFT, Anchor.BOTTOM_LEFT -> margin
            Anchor.TOP_CENTER, Anchor.BOTTOM_CENTER -> (w - width) / 2
            Anchor.TOP_RIGHT, Anchor.BOTTOM_RIGHT -> w - margin - width
        }

    /** Circle of ±1.5 g with rings at 0.5 and 1 g, the dot, and the total under it. */
    private fun gMeter(
        c: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        g: GSample,
        color: Int,
        size: Float,
    ) {
        shape.style = Paint.Style.FILL
        shape.color = Color.argb(110, 0, 0, 0)
        c.drawCircle(cx, cy, r, shape)
        shape.style = Paint.Style.STROKE
        shape.strokeWidth = size * 0.06f
        shape.color = Color.argb(160, 255, 255, 255)
        c.drawCircle(cx, cy, r, shape)
        c.drawCircle(cx, cy, r * 2 / 3, shape)
        c.drawCircle(cx, cy, r / 3, shape)
        c.drawLine(cx - r, cy, cx + r, cy, shape)
        c.drawLine(cx, cy - r, cx, cy + r, shape)
        val scale = r / 1.5f
        val dx = (g.lateral * scale).coerceIn(-r, r)
        val dy = (-g.longitudinal * scale).coerceIn(-r, r)
        shape.style = Paint.Style.FILL
        shape.color = color
        c.drawCircle(cx + dx, cy + dy, size * 0.28f, shape)
        val total = kotlin.math.sqrt(g.lateral * g.lateral + g.longitudinal * g.longitudinal)
        val label = String.format(Locale.ROOT, "%.2f g", total)
        fill.textSize = size * 0.8f
        fill.color = color
        stroke.textSize = size * 0.8f
        stroke.strokeWidth = size * 0.12f
        val tw = fill.measureText(label)
        c.drawText(label, cx - tw / 2, cy + r + size * 0.9f, stroke)
        c.drawText(label, cx - tw / 2, cy + r + size * 0.9f, fill)
    }
}
