package org.librehu.dashcam.ui

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.dashcam.DashcamService
import org.librehu.dashcam.KeepAlive
import org.librehu.dashcam.MicChoice
import org.librehu.dashcam.R
import org.librehu.dashcam.Route
import org.librehu.dashcam.Settings
import org.librehu.dashcam.car.CarLink
import org.librehu.dashcam.car.CarValue
import org.librehu.dashcam.car.ValueSource
import org.librehu.dashcam.config.Anchor
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.config.OVERLAY_COLORS
import org.librehu.dashcam.config.OverlayConfig
import org.librehu.dashcam.config.OverlayKind
import org.librehu.dashcam.config.Quality
import org.librehu.dashcam.config.RecordMode
import org.librehu.dashcam.config.SpeedSource
import org.librehu.dashcam.config.SpeedUnit
import org.librehu.dashcam.config.TextSize
import org.librehu.dashcam.motion.GForce
import org.librehu.dashcam.motion.GSource
import org.librehu.dashcam.record.AudioHub
import org.librehu.dashcam.storage.SegmentStore
import org.librehu.dashcam.uvc.UvcCameras

private val reloadHandler = Handler(Looper.getMainLooper())
private val RELOAD_TOKEN = Any()

/**
 * Restarts the recording with new camera settings (nothing when not recording), 1.5 s after the last change: trying
 * three sizes in a row restarts the cameras once, not three times.
 */
private fun reload(context: Context) {
    if (!DashcamService.state.value.recording) return
    val app = context.applicationContext
    reloadHandler.removeCallbacksAndMessages(RELOAD_TOKEN)
    reloadHandler.postAtTime(
        { if (DashcamService.state.value.recording) DashcamService.send(app, DashcamService.ACTION_RELOAD) },
        RELOAD_TOKEN,
        SystemClock.uptimeMillis() + 1500,
    )
}

/** Said on the pages whose changes restart the recording, while it runs. */
@Composable
private fun ReloadNotice() {
    val recording = DashcamService.state.collectAsStateWithLifecycle().value.recording
    if (recording) {
        Text(stringResource(R.string.reload_notice), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
    }
}

@Composable
private fun Page(
    title: String,
    onBack: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(title, onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) { content() }
    }
}

@Composable
internal fun pluralCameras(n: Int): String = LocalContext.current.resources.getQuantityString(R.plurals.cameras_set, n, n)

// --- Cameras ---

@Composable
fun CamerasPage(
    push: (Route) -> Unit,
    onBack: (() -> Unit)?,
) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    val cams = remember { s.cameras }
    val statuses by DashcamService.cameraStatus.collectAsStateWithLifecycle()
    Page(stringResource(R.string.set_cameras), onBack) {
        Text(stringResource(R.string.cameras_hint), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
        cams.forEach { c ->
            val st = statuses[c.id]
            val detail =
                listOf(
                    stringResource(if (c.isUsb) R.string.kind_usb else R.string.kind_android),
                    stringResource(if (c.effectiveMode == RecordMode.COPY) R.string.mode_copy_short else R.string.mode_encode_short),
                    "${c.height}p ${c.fps} fps",
                    if (!c.enabled) stringResource(R.string.disabled) else null,
                    st?.problem?.takeIf { it != org.librehu.dashcam.record.CamProblem.NONE }?.let { context.getString(DashcamService.problemText(it), c.name) },
                ).filterNotNull().joinToString(" · ")
            LinkRow(c.name, detail, if (c.isUsb) Icons.Filled.Usb else Icons.Filled.Videocam, if (c.enabled) CarColors.palette.text else CarColors.palette.textDim) {
                push(Route.Camera(c.id))
            }
        }
        LinkRow(stringResource(R.string.camera_add), stringResource(R.string.camera_add_sub), Icons.Filled.Add, CarColors.palette.accent) { push(Route.AddCamera) }
    }
}

/** A camera found on the head unit: source id and label. */
data class FoundCamera(
    val source: String,
    val label: String,
    val usb: Boolean,
)

fun findCameras(context: Context): List<FoundCamera> {
    val usb = UvcCameras.list().map { FoundCamera(it.id, context.getString(R.string.camera_usb, it.name, it.node), true) }
    val cam2 =
        runCatching {
            val m = context.getSystemService(CameraManager::class.java)
            m.cameraIdList.map { id ->
                val kind =
                    when (m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_FRONT -> R.string.facing_front
                        CameraCharacteristics.LENS_FACING_BACK -> R.string.facing_back
                        else -> R.string.facing_external
                    }
                FoundCamera(CameraConfig.CAM2 + id, context.getString(R.string.camera_android, id, context.getString(kind)), false)
            }
        }.getOrDefault(emptyList())
    return usb + cam2
}

@Composable
fun AddCameraPage(
    onBack: () -> Unit,
    onAdded: (String) -> Unit,
) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var refresh by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<List<FoundCamera>?>(null) }
    LaunchedEffect(refresh) {
        val used = s.cameras.map { it.source }.toSet()
        found = withContext(Dispatchers.IO) { findCameras(context) }.filter { it.source !in used }
    }
    Page(stringResource(R.string.camera_add), onBack) {
        val list = found
        if (list == null) {
            Text(stringResource(R.string.camera_searching), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
        }
        if (list != null && list.isEmpty()) {
            Text(stringResource(R.string.no_camera_found), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
        }
        list?.forEach { f ->
            LinkRow(f.label, null, if (f.usb) Icons.Filled.Usb else Icons.Filled.Videocam) {
                val id = s.newCameraId()
                val n = s.cameras.size + 1
                // USB cameras start in « copy » mode: no CPU, like v1; the user can switch to H.264.
                s.saveCamera(
                    CameraConfig(
                        id = id,
                        name = context.getString(R.string.camera_default_name, n),
                        source = f.source,
                        mode = if (f.usb) RecordMode.COPY else RecordMode.ENCODE,
                    ),
                )
                reload(context)
                onAdded(id)
            }
        }
        val c = MaterialTheme.colorScheme
        BigButton(stringResource(R.string.refresh), Icons.Filled.Refresh, c.secondaryContainer, c.onSecondaryContainer, Modifier.padding(top = 8.dp), SIZE_M) { refresh++ }
    }
}

@Composable
fun CameraPage(
    id: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var c by remember { mutableStateOf(s.camera(id)) }
    var armed by remember { mutableStateOf(false) }
    // « Remove » needs a second tap within 4 s, then disarms by itself (as Stop and the video delete).
    LaunchedEffect(armed) {
        if (armed) {
            delay(4000)
            armed = false
        }
    }
    val cam = c ?: return Page(stringResource(R.string.set_cameras), onBack) {}
    val save: (CameraConfig) -> Unit = {
        c = it
        s.saveCamera(it)
        reload(context)
    }
    Page(cam.name, onBack) {
        ReloadNotice()
        // The name is used from the next start (file names, overlay): no restart on each letter.
        NameField(stringResource(R.string.camera_name), cam.name) {
            val n = cam.copy(name = it.ifBlank { cam.name })
            c = n
            s.saveCamera(n)
        }
        SwitchRow(stringResource(R.string.camera_enabled), cam.enabled) { save(cam.copy(enabled = it)) }
        if (cam.isUsb) {
            ChoiceRow(
                stringResource(R.string.camera_mode),
                listOf(RecordMode.COPY to stringResource(R.string.mode_copy), RecordMode.ENCODE to stringResource(R.string.mode_encode)),
                cam.mode,
                stringResource(if (cam.mode == RecordMode.COPY) R.string.mode_copy_sub else R.string.mode_encode_sub),
            ) { save(cam.copy(mode = it)) }
        }
        ChoiceRow(stringResource(R.string.set_size), listOf(480 to "480p", 720 to "720p", 1080 to "1080p"), cam.height) { save(cam.copy(height = it)) }
        ChoiceRow(stringResource(R.string.camera_fps), listOf(15, 20, 25, 30).map { it to "$it" }, cam.fps) { save(cam.copy(fps = it)) }
        if (cam.effectiveMode == RecordMode.ENCODE) {
            ChoiceRow(
                stringResource(R.string.camera_quality),
                listOf(
                    Quality.ECO to stringResource(R.string.quality_eco),
                    Quality.NORMAL to stringResource(R.string.quality_normal),
                    Quality.HIGH to stringResource(R.string.quality_high),
                ),
                cam.quality,
                stringResource(R.string.camera_bitrate, cam.bitRate / 1_000_000.0),
            ) { save(cam.copy(quality = it)) }
            SwitchRow(stringResource(R.string.camera_overlay), cam.overlay) { save(cam.copy(overlay = it)) }
            SwitchRow(stringResource(R.string.camera_flip), cam.flip) { save(cam.copy(flip = it)) }
            SwitchRow(stringResource(R.string.camera_mirror), cam.mirror) { save(cam.copy(mirror = it)) }
        }
        SwitchRow(stringResource(R.string.camera_audio), cam.audio) { save(cam.copy(audio = it)) }
        val p = CarColors.palette
        BigButton(
            stringResource(if (armed) R.string.camera_delete_confirm else R.string.camera_delete),
            Icons.Filled.Delete,
            if (armed) p.recordButton else MaterialTheme.colorScheme.errorContainer,
            if (armed) p.onRecordButton else MaterialTheme.colorScheme.onErrorContainer,
            Modifier.padding(top = 8.dp),
            SIZE_M,
        ) {
            if (armed) {
                s.removeCamera(cam.id)
                reload(context)
                onBack()
            } else {
                armed = true
            }
        }
    }
}

@Composable
private fun NameField(
    label: String,
    value: String,
    onDone: (String) -> Unit,
) {
    val p = CarColors.palette
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it.take(40)
            onDone(text)
        },
        label = { Text(label, style = MaterialTheme.typography.bodySmall) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.text),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.textDim, cursorColor = p.accent),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    )
}

// --- Overlay ---

@Composable
fun OverlayPage(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var o by remember { mutableStateOf(s.overlay) }
    val save: (OverlayConfig) -> Unit = {
        o = it
        s.overlay = it
    }
    Page(stringResource(R.string.set_overlay), onBack) {
        Text(stringResource(R.string.overlay_hint), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodySmall)
        o.elements.forEach { e ->
            SectionTitle(stringResource(kindLabel(e.kind)))
            SwitchRow(stringResource(R.string.overlay_show), e.enabled) { save(o.with(e.copy(enabled = it))) }
            if (e.enabled) {
                ChoiceRow(
                    stringResource(R.string.overlay_position),
                    Anchor.entries.map { it to stringResource(anchorLabel(it)) },
                    e.anchor,
                ) { save(o.with(e.copy(anchor = it))) }
                ChoiceRow(
                    stringResource(R.string.overlay_size),
                    listOf(
                        TextSize.SMALL to stringResource(R.string.size_small),
                        TextSize.MEDIUM to stringResource(R.string.size_medium),
                        TextSize.LARGE to stringResource(R.string.size_large),
                    ),
                    e.size,
                ) { save(o.with(e.copy(size = it))) }
                Swatches(e.color) { save(o.with(e.copy(color = it))) }
                when (e.kind) {
                    OverlayKind.TEXT -> NameField(stringResource(R.string.overlay_text), o.customText) { save(o.copy(customText = it)) }
                    OverlayKind.SPEED -> {
                        ChoiceRow(
                            stringResource(R.string.speed_source),
                            SpeedSource.entries.map { it to stringResource(speedSourceLabel(it)) },
                            o.speedSource,
                            stringResource(R.string.speed_source_sub),
                        ) { save(o.copy(speedSource = it)) }
                        ChoiceRow(stringResource(R.string.speed_unit), listOf(SpeedUnit.KMH to "km/h", SpeedUnit.MPH to "mph"), o.unit) { save(o.copy(unit = it)) }
                    }
                    OverlayKind.POSITION ->
                        SwitchRow(stringResource(R.string.overlay_address), o.address, stringResource(R.string.overlay_address_sub)) {
                            save(o.copy(address = it))
                        }
                    OverlayKind.ENGINE, OverlayKind.GFORCE ->
                        Text(stringResource(R.string.overlay_racing_hint), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodySmall)
                    else -> Unit
                }
            }
        }
    }
}

/** Colour of the overlay text: 7 colours, so a M3E drop-down list (control 25), each with its colour and its name. */
@Composable
private fun Swatches(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    val p = CarColors.palette
    val names = OVERLAY_COLOR_NAMES.map { stringResource(it) }
    CardBlock(Modifier.padding(vertical = 4.dp)) {
        Column {
            Text(stringResource(R.string.overlay_color), color = p.text, style = MaterialTheme.typography.bodyLargeEmphasized)
            Spacer(Modifier.height(10.dp))
            CarDropdown(
                OVERLAY_COLORS.mapIndexed { i, c -> c to names.getOrElse(i) { "" } },
                selected,
                Modifier.fillMaxWidth(),
                icon = { c -> Dot(Color(c), 24.dp) },
                onSelect = onSelect,
            )
        }
    }
}

/** Names of [OVERLAY_COLORS], same order (TalkBack reads them; the swatches show only the colour). */
private val OVERLAY_COLOR_NAMES =
    listOf(
        R.string.color_white,
        R.string.color_yellow,
        R.string.color_orange,
        R.string.color_green,
        R.string.color_cyan,
        R.string.color_blue,
        R.string.color_red,
        R.string.color_pink,
    )

fun kindLabel(k: OverlayKind): Int =
    when (k) {
        OverlayKind.TIME -> R.string.ov_time
        OverlayKind.SPEED -> R.string.ov_speed
        OverlayKind.POSITION -> R.string.ov_position
        OverlayKind.CAMERA -> R.string.ov_camera
        OverlayKind.TEXT -> R.string.ov_text
        OverlayKind.ENGINE -> R.string.ov_engine
        OverlayKind.GFORCE -> R.string.ov_gforce
    }

fun anchorLabel(a: Anchor): Int =
    when (a) {
        Anchor.TOP_LEFT -> R.string.anchor_tl
        Anchor.TOP_CENTER -> R.string.anchor_tc
        Anchor.TOP_RIGHT -> R.string.anchor_tr
        Anchor.BOTTOM_LEFT -> R.string.anchor_bl
        Anchor.BOTTOM_CENTER -> R.string.anchor_bc
        Anchor.BOTTOM_RIGHT -> R.string.anchor_br
    }

// --- Recording and storage ---

@Composable
fun RecordingPage(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var minutes by remember { mutableIntStateOf(s.segmentMinutes) }
    var keep by remember { mutableIntStateOf(s.keepFreeMb) }
    var volume by remember { mutableIntStateOf(s.volume) }
    var gps by remember { mutableStateOf(s.gps) }
    var est by remember { mutableStateOf<Estimate?>(null) }
    LaunchedEffect(keep, volume) { est = withContext(Dispatchers.IO) { estimate(context, s) } }
    Page(stringResource(R.string.set_recording), onBack) {
        ReloadNotice()
        est?.let {
            InfoRow(
                stringResource(R.string.estimate_title, duration(context, it.loopSeconds)),
                stringResource(R.string.estimate_sub, gigabytes(it.freeBytes), gigabytes(it.protectedBytes), it.bytesPerSecond / 1_000_000.0),
                Icons.Filled.SdStorage,
            )
        }
        ChoiceRow(stringResource(R.string.set_segment), listOf(1, 3, 5, 10).map { it to stringResource(R.string.minutes, it) }, minutes) {
            minutes = it
            s.segmentMinutes = it
        }
        ChoiceRow(
            stringResource(R.string.set_free),
            listOf(1024, 2048, 5120, 10240).map { it to stringResource(R.string.size_gb, it / 1024) },
            keep,
            stringResource(R.string.set_free_sub),
        ) {
            keep = it
            s.keepFreeMb = it
        }
        val volumes = remember { SegmentStore.volumes(context) }
        ChoiceRow(
            stringResource(R.string.set_volume),
            listOf(-1 to stringResource(R.string.volume_auto)) +
                volumes.map { (i, removable, _) -> i to stringResource(if (removable) R.string.volume_removable else R.string.volume_internal, i) },
            volume,
            volumes.joinToString("\n") { it.third },
        ) {
            volume = it
            s.volume = it
            reload(context)
        }
        SwitchRow(stringResource(R.string.set_gps), gps, stringResource(R.string.set_gps_sub)) {
            gps = it
            s.gps = it
        }
    }
}

// --- Sound ---

@Composable
fun SoundPage(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var mic by remember { mutableStateOf(s.mic) }
    var usbName by remember { mutableStateOf(s.usbMic) }
    val usb = remember { AudioHub.usbInputs(context).mapNotNull { it.productName?.toString() }.distinct() }
    val inUse by AudioHub.device.collectAsStateWithLifecycle()
    val error by AudioHub.error.collectAsStateWithLifecycle()
    val askMic = rememberPermissionAsker(arrayOf(android.Manifest.permission.RECORD_AUDIO), android.Manifest.permission.RECORD_AUDIO)
    // Re-read when coming back from the system dialog or Android's settings.
    var micTick by remember { mutableIntStateOf(0) }
    Every(1000) { micTick++ }
    val micAllowed = micTick >= 0 && AudioHub.allowed(context)
    Page(stringResource(R.string.set_sound), onBack) {
        ReloadNotice()
        ChoiceRow(
            stringResource(R.string.mic_source),
            listOf(
                MicChoice.AUTO to stringResource(R.string.mic_auto),
                MicChoice.BUILTIN to stringResource(R.string.mic_builtin),
                MicChoice.USB to stringResource(R.string.mic_usb),
                MicChoice.OFF to stringResource(R.string.mic_off),
            ),
            mic,
            stringResource(R.string.mic_sub),
        ) {
            mic = it
            s.mic = it
            reload(context)
        }
        if (mic == MicChoice.USB) {
            if (usb.isEmpty()) {
                Text(stringResource(R.string.mic_none_usb), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodySmall)
            } else {
                ChoiceRow(stringResource(R.string.mic_usb_pick), usb.map { it to it }, usbName.ifEmpty { usb.first() }) {
                    usbName = it
                    s.usbMic = it
                    reload(context)
                }
            }
        }
        if (!micAllowed && mic != MicChoice.OFF) {
            LinkRow(stringResource(R.string.mic_no_permission), stringResource(R.string.perm_allow), Icons.Filled.MicOff, CarColors.palette.warning) { askMic() }
        }
        if (micAllowed || mic == MicChoice.OFF) Text(
            when {
                !micAllowed -> stringResource(R.string.mic_idle)
                error != null -> stringResource(R.string.mic_error, error ?: "")
                inUse != null -> stringResource(R.string.mic_in_use, inUse ?: "")
                else -> stringResource(R.string.mic_idle)
            },
            color = CarColors.palette.textDim,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

// --- Start-up and background ---

@Composable
fun StartupPage(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var boot by remember { mutableStateOf(s.autoStart) }
    var acc by remember { mutableStateOf(s.startOnAcc) }
    var after by remember { mutableIntStateOf(s.afterAccMinutes) }
    var screenOff by remember { mutableStateOf(s.recordScreenOff) }
    var root by remember { mutableStateOf(s.keepAliveRoot) }
    var toasts by remember { mutableStateOf(s.toasts) }
    val service = CarLink.acc.collectAsStateWithLifecycle().value
    val qb = remember { KeepAlive.inQuickBootList(context) }
    Page(stringResource(R.string.set_startup), onBack) {
        SwitchRow(stringResource(R.string.set_acc), acc, stringResource(if (service == null) R.string.set_acc_no_service else R.string.set_acc_sub)) {
            acc = it
            s.startOnAcc = it
        }
        ChoiceRow(
            stringResource(R.string.set_after_acc),
            listOf(
                0 to stringResource(R.string.after_acc_now),
                1 to stringResource(R.string.minutes, 1),
                5 to stringResource(R.string.minutes, 5),
                15 to stringResource(R.string.minutes, 15),
                -1 to stringResource(R.string.after_acc_never),
            ),
            after,
        ) {
            after = it
            s.afterAccMinutes = it
        }
        SwitchRow(stringResource(R.string.set_autostart), boot) {
            boot = it
            s.autoStart = it
        }
        SwitchRow(stringResource(R.string.set_screen_off), screenOff) {
            screenOff = it
            s.recordScreenOff = it
        }
        SwitchRow(stringResource(R.string.set_keep_alive), root, stringResource(R.string.set_keep_alive_sub)) {
            root = it
            s.keepAliveRoot = it
            if (it) KeepAlive.applyRoot(context)
        }
        if (qb == false) LongText(stringResource(R.string.qb_missing), CarColors.palette.warning)
        SwitchRow(stringResource(R.string.set_toasts), toasts) {
            toasts = it
            s.toasts = it
        }
    }
}

// --- Racing ---

@Composable
fun RacingSettingsPage(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var speed by remember { mutableStateOf(s.racingSpeed) }
    var gauges by remember { mutableStateOf(s.gauges) }
    var gSource by remember { mutableStateOf(s.gSource) }
    var invert by remember { mutableStateOf(s.gInvert) }
    var calibrated by remember { mutableStateOf(s.gravity != null) }
    val sensors = remember { GForce.accelerometers(context) }
    val scope = rememberCoroutineScope()
    Page(stringResource(R.string.set_racing), onBack) {
        ChoiceRow(stringResource(R.string.speed_source), SpeedSource.entries.map { it to stringResource(speedSourceLabel(it)) }, speed) {
            speed = it
            s.racingSpeed = it
        }
        SectionTitle(stringResource(R.string.racing_gauges))
        Text(stringResource(R.string.racing_gauges_sub), color = CarColors.palette.textDim, style = MaterialTheme.typography.bodySmall)
        CarValue.entries.forEach { v ->
            val chosen = gauges.firstOrNull { it.first == v }
            SwitchRow(stringResource(v.label), chosen != null, enabled = chosen != null || gauges.size < 6) { on ->
                gauges = if (on) gauges + (v to ValueSource.AUTO) else gauges.filterNot { it.first == v }
                s.gauges = gauges
            }
            if (chosen != null) {
                val options = ValueSource.entries.filter { it == ValueSource.AUTO || (it == ValueSource.OBD && v.obd != null) || (it == ValueSource.CAN && v.role != null) }
                ChoiceRow(stringResource(R.string.value_source), options.map { it to stringResource(valueSourceLabel(it)) }, chosen.second) { src ->
                    gauges = gauges.map { if (it.first == v) v to src else it }
                    s.gauges = gauges
                }
            }
        }
        SectionTitle(stringResource(R.string.racing_gforce))
        ChoiceRow(
            stringResource(R.string.g_source),
            GSource.entries.map { it to stringResource(gSourceLabel(it)) },
            gSource,
            context.resources.getQuantityString(R.plurals.g_sensors_found, sensors.size, sensors.size),
        ) {
            gSource = it
            s.gSource = it
        }
        LinkRow(
            stringResource(R.string.g_calibrate),
            stringResource(if (calibrated) R.string.g_calibrated else R.string.g_calibrate_sub),
            null,
            chevron = false,
        ) {
            // Car stopped on flat ground: the accelerometer then measures gravity only.
            scope.launch {
                GForce.start(context, GSource.INTERNAL, null, false, null)
                delay(1500)
                val raw = GForce.lastRaw
                GForce.stop()
                if (raw != null) {
                    s.gravity = raw
                    calibrated = true
                    org.librehu.dashcam.Notify.toast(context, R.string.g_calibrated)
                } else {
                    org.librehu.dashcam.Notify.toast(context, R.string.g_calibrate_wait)
                }
            }
        }
        SwitchRow(stringResource(R.string.g_invert), invert, stringResource(R.string.g_invert_sub)) {
            invert = it
            s.gInvert = it
        }
    }
}
