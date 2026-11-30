package org.librehu.dashcam.config

import org.json.JSONArray
import org.json.JSONObject

/** Where an overlay element goes in the picture. */
enum class Anchor { TOP_LEFT, TOP_CENTER, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT }

/** What an overlay element shows. */
enum class OverlayKind {
    /** Date and time. */
    TIME,

    /** Speed, from GPS or from the car (OBD-II / CAN through LibreHU-service). */
    SPEED,

    /** Position: coordinates, or the address when Android can find it. */
    POSITION,

    /** The camera's name. */
    CAMERA,

    /** Text typed by the user (plate, name…). */
    TEXT,

    /** Engine values chosen in the racing settings (rpm, temperatures…). */
    ENGINE,

    /** Small G-force meter. */
    GFORCE,
}

/** Text colours offered (ARGB), readable on any picture thanks to the dark outline. */
val OVERLAY_COLORS =
    listOf(
        0xFFFFFFFF.toInt(),
        0xFFFFD54F.toInt(),
        0xFFFFA726.toInt(),
        0xFF81C995.toInt(),
        0xFF78D9EC.toInt(),
        0xFF8AB4F8.toInt(),
        0xFFF28B82.toInt(),
        0xFFFF8BCB.toInt(),
    )

/** Text size, as a share of the picture height. */
enum class TextSize(val ofHeight: Float) {
    SMALL(0.032f),
    MEDIUM(0.045f),
    LARGE(0.062f),
}

data class OverlayElement(
    val kind: OverlayKind,
    val enabled: Boolean,
    val anchor: Anchor,
    val color: Int = OVERLAY_COLORS[0],
    val size: TextSize = TextSize.MEDIUM,
) {
    fun toJson(): JSONObject =
        JSONObject().put("kind", kind.name).put("enabled", enabled).put("anchor", anchor.name).put("color", color).put("size", size.name)

    companion object {
        fun fromJson(o: JSONObject): OverlayElement? {
            val kind = runCatching { OverlayKind.valueOf(o.getString("kind")) }.getOrNull() ?: return null
            return OverlayElement(
                kind,
                o.optBoolean("enabled", false),
                runCatching { Anchor.valueOf(o.getString("anchor")) }.getOrDefault(Anchor.BOTTOM_LEFT),
                o.optInt("color", OVERLAY_COLORS[0]),
                runCatching { TextSize.valueOf(o.getString("size")) }.getOrDefault(TextSize.MEDIUM),
            )
        }
    }
}

/** Speed source of the overlay and of the racing screen. */
enum class SpeedSource {
    /** The car when LibreHU-service gives its speed, else GPS. */
    AUTO,
    GPS,

    /** OBD-II adapter (ELM327) through LibreHU-service. */
    OBD,

    /** CAN box through LibreHU-service. */
    CAN,
}

enum class SpeedUnit { KMH, MPH }

/** Every overlay element, in drawing order (elements of the same corner are stacked in this order). */
data class OverlayConfig(
    val elements: List<OverlayElement>,
    val customText: String = "",
    val speedSource: SpeedSource = SpeedSource.AUTO,
    val unit: SpeedUnit = SpeedUnit.KMH,
    /** Look the address up (Android Geocoder, needs internet) instead of showing coordinates. */
    val address: Boolean = false,
) {
    fun element(kind: OverlayKind): OverlayElement = elements.first { it.kind == kind }

    fun with(e: OverlayElement): OverlayConfig = copy(elements = elements.map { if (it.kind == e.kind) e else it })

    fun toJson(): String =
        JSONObject()
            .put("elements", JSONArray().apply { elements.forEach { put(it.toJson()) } })
            .put("text", customText)
            .put("speed", speedSource.name)
            .put("unit", unit.name)
            .put("address", address)
            .toString()

    companion object {
        val DEFAULT =
            OverlayConfig(
                listOf(
                    OverlayElement(OverlayKind.TIME, true, Anchor.BOTTOM_LEFT),
                    OverlayElement(OverlayKind.SPEED, true, Anchor.BOTTOM_RIGHT, size = TextSize.LARGE),
                    OverlayElement(OverlayKind.POSITION, true, Anchor.BOTTOM_LEFT, size = TextSize.SMALL),
                    OverlayElement(OverlayKind.CAMERA, false, Anchor.TOP_LEFT, size = TextSize.SMALL),
                    OverlayElement(OverlayKind.TEXT, false, Anchor.TOP_RIGHT, size = TextSize.SMALL),
                    OverlayElement(OverlayKind.ENGINE, false, Anchor.TOP_RIGHT, OVERLAY_COLORS[1], TextSize.SMALL),
                    OverlayElement(OverlayKind.GFORCE, false, Anchor.BOTTOM_CENTER),
                ),
            )

        fun fromJson(s: String?): OverlayConfig {
            if (s.isNullOrBlank()) return DEFAULT
            return runCatching {
                val o = JSONObject(s)
                val a = o.optJSONArray("elements") ?: JSONArray()
                val read = (0 until a.length()).mapNotNull { OverlayElement.fromJson(a.getJSONObject(it)) }.associateBy { it.kind }
                OverlayConfig(
                    DEFAULT.elements.map { read[it.kind] ?: it },
                    o.optString("text", ""),
                    runCatching { SpeedSource.valueOf(o.getString("speed")) }.getOrDefault(SpeedSource.AUTO),
                    runCatching { SpeedUnit.valueOf(o.getString("unit")) }.getOrDefault(SpeedUnit.KMH),
                    o.optBoolean("address", false),
                )
            }.getOrDefault(DEFAULT)
        }
    }
}
