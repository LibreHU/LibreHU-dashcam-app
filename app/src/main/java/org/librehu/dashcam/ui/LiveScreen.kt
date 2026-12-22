package org.librehu.dashcam.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.librehu.dashcam.DashcamService
import org.librehu.dashcam.R
import org.librehu.dashcam.Settings
import org.librehu.dashcam.config.CameraConfig
import org.librehu.dashcam.config.RecordMode
import org.librehu.dashcam.record.CamState
import org.librehu.dashcam.record.CamStatus
import org.librehu.dashcam.storage.SegmentStore
import org.librehu.dashcam.storage.StorageEstimate

/** Free space and hours of loop the volume holds with the cameras set up. */
data class Estimate(
    val loopSeconds: Long,
    val freeBytes: Long,
    val protectedBytes: Long,
    val bytesPerSecond: Long,
)

fun estimate(
    context: Context,
    s: Settings,
    cameras: List<CameraConfig> = s.cameras.filter { it.enabled },
): Estimate {
    val store = SegmentStore(context, s.volume)
    val rate =
        cameras.sumOf {
            StorageEstimate.cameraRate(it.effectiveMode == RecordMode.ENCODE, it.bitRate, it.width, it.height, it.fps, it.audio, s.measuredRate(it.id))
        }
    val free = store.freeBytes()
    val seconds = StorageEstimate.loopSeconds(free, store.loopBytes(), s.keepFreeMb * 1024L * 1024L, rate)
    return Estimate(seconds, free, store.protectedBytes(), rate)
}

/** « 5 h 20 min » / « 45 min ». */
fun duration(
    context: Context,
    seconds: Long,
): String {
    val h = seconds / 3600
    val m = seconds / 60 % 60
    return if (h > 0) context.getString(R.string.duration_hm, h, m) else context.getString(R.string.duration_m, m)
}

fun gigabytes(bytes: Long): String = String.format(java.util.Locale.getDefault(), "%.1f", bytes / 1_073_741_824.0)

/** Permissions the recording uses: camera (picture), location (speed, GPS track), microphone (sound), notifications. */
private fun wantedPermissions(): Array<String> {
    val wanted = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
    return wanted.toTypedArray()
}

private fun granted(
    context: Context,
    permission: String,
) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** Opens Android's page of this app (permissions), for a permission Android no longer offers to ask. */
fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/**
 * Asks [permissions] with the system dialog; when [mustHave] is still refused and Android will not show its dialog
 * again (« don't ask again », or a second refusal), opens the app's page in Android's settings instead.
 */
@Composable
fun rememberPermissionAsker(
    permissions: Array<String>,
    mustHave: String,
): () -> Unit {
    val context = LocalContext.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val activity = context as? Activity
            if (result[mustHave] != true && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, mustHave)) {
                openAppSettings(context)
            }
        }
    return { launcher.launch(permissions) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveScreen(
    onAddCamera: () -> Unit,
    onMenu: () -> Unit,
) {
    val context = LocalContext.current
    val p = CarColors.palette
    val settings = remember { Settings(context) }
    val state by DashcamService.state.collectAsStateWithLifecycle()
    val statuses by DashcamService.cameraStatus.collectAsStateWithLifecycle()
    val cameras = remember(state.recording) { settings.cameras.filter { it.enabled } }
    var focused by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var est by remember { mutableStateOf<Estimate?>(null) }
    // Stop needs a second tap within 4 s: the big Stop button sits next to Protect, which is pressed in a hurry.
    var stopArmed by remember { mutableStateOf(false) }
    LaunchedEffect(stopArmed) {
        if (stopArmed) {
            delay(4000)
            stopArmed = false
        }
    }
    LaunchedEffect(state.recording) { stopArmed = false }
    val askPermissions = rememberPermissionAsker(wantedPermissions(), Manifest.permission.CAMERA)
    // Single camera shown: Back returns to the grid.
    BackHandler(enabled = focused != null) { focused = null }
    Every(1000) { now = System.currentTimeMillis() }
    Every(10_000, cameras) { est = withContext(Dispatchers.IO) { estimate(context, settings, cameras) } }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // `now` changes every second: a permission given in Android's settings shows up here without a restart.
            val cameraAllowed = now > 0 && granted(context, Manifest.permission.CAMERA)
            when {
                !cameraAllowed ->
                    MessageCard(
                        stringResource(R.string.perm_rationale),
                        stringResource(R.string.perm_allow),
                        Icons.Filled.CameraAlt,
                        Modifier.fillMaxSize(),
                        askPermissions,
                    )
                cameras.isEmpty() ->
                    MessageCard(stringResource(R.string.live_no_camera), stringResource(R.string.camera_add), Icons.Filled.Add, Modifier.fillMaxSize(), onAddCamera)
                !state.recording -> MessageCard(state.error ?: stringResource(R.string.not_recording), modifier = Modifier.fillMaxSize())
                else -> {
                    val shown = cameras.filter { focused == null || it.id == focused }
                    CameraGrid(shown, statuses, single = focused != null) { id -> focused = if (focused == null) id else null }
                }
            }
            if (state.protectedAt > 0 && now - state.protectedAt < 3000) {
                Text(
                    stringResource(R.string.protected_done),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .align(Alignment.Center)
                            .padding(24.dp)
                            .clip(cardShape())
                            .background(Color(0xE01E7A46))
                            .padding(20.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Full screen: « Menu » back to the menu (search, categories, settings).
            MenuButton { onMenu() }
            if (state.recording) {
                // Protect first (the action of an incident), Stop after it and only on a second tap.
                BigButton(stringResource(R.string.protect), Icons.Filled.Lock, p.recordButton, p.onRecordButton, Modifier.initialFocus(state.recording)) {
                    DashcamService.send(context, DashcamService.ACTION_PROTECT)
                }
                BigButton(
                    stringResource(if (stopArmed) R.string.stop_confirm else R.string.stop),
                    Icons.Filled.Stop,
                    if (stopArmed) p.warning else p.surfaceHigh,
                    if (stopArmed) p.background else p.text,
                ) {
                    if (stopArmed) {
                        stopArmed = false
                        DashcamService.send(context, DashcamService.ACTION_STOP)
                    } else {
                        stopArmed = true
                    }
                }
            } else {
                BigButton(stringResource(R.string.record), Icons.Filled.FiberManualRecord, p.recordButton, p.onRecordButton, Modifier.initialFocus(state.recording)) {
                    DashcamService.send(context, DashcamService.ACTION_START)
                }
            }
            Column(Modifier.weight(1f).align(Alignment.CenterVertically), horizontalAlignment = Alignment.End) {
                if (state.recording) {
                    val s = ((now - state.segmentSince) / 1000).coerceAtLeast(0)
                    Text(
                        stringResource(R.string.live_segment, s / 60, s % 60, cameras.size),
                        color = p.text,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                    )
                }
                // « Tap again to stop » is wide: the estimate leaves its room to the length of the clip.
                est?.takeUnless { stopArmed }?.let {
                    Text(
                        stringResource(R.string.live_estimate, duration(context, it.loopSeconds), gigabytes(it.freeBytes)),
                        color = p.textDim,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraGrid(
    cameras: List<CameraConfig>,
    statuses: Map<String, CamStatus>,
    single: Boolean,
    onTap: (String) -> Unit,
) {
    val n = cameras.size
    val cols =
        when {
            n <= 1 -> 1
            n <= 4 -> 2
            n <= 9 -> 3
            else -> 4
        }
    if (n <= 9) {
        val rows = ceil(n / cols.toDouble()).toInt()
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in 0 until rows) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in 0 until cols) {
                        val cam = cameras.getOrNull(r * cols + c)
                        Box(Modifier.weight(1f).fillMaxSize()) {
                            if (cam != null) Tile(cam, statuses[cam.id], single, showToggle = single || n > 1) { onTap(cam.id) }
                        }
                    }
                }
            }
        }
    } else {
        LazyVerticalGrid(
            GridCells.Fixed(cols),
            Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(cameras, key = { it.id }) { cam ->
                Box(Modifier.fillMaxWidth().height(200.dp)) { Tile(cam, statuses[cam.id], single, showToggle = true) { onTap(cam.id) } }
            }
        }
    }
}

/** One camera: live picture (drawn by the recorder into this surface), name, state, problem. */
@Composable
private fun Tile(
    cam: CameraConfig,
    status: CamStatus?,
    single: Boolean,
    showToggle: Boolean,
    onTap: () -> Unit,
) {
    val context = LocalContext.current
    val p = CarColors.palette
    DisposableEffect(cam.id) { onDispose { DashcamService.attachPreview(cam.id, null) } }
    // The picture of a camera: a Material surface touched to enlarge it or show them all (not a hand-made clickable).
    Surface(onClick = onTap, modifier = Modifier.fillMaxSize().carFocus(), shape = cardShape(), color = Color.Black) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        // A narrow tile (two cameras side by side on a phone): the icon goes to the bottom, the name keeps the width.
        val narrow = maxWidth < 240.dp
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(
                        object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) = DashcamService.attachPreview(cam.id, h.surface)

                            override fun surfaceChanged(
                                h: SurfaceHolder,
                                format: Int,
                                width: Int,
                                height: Int,
                            ) = DashcamService.attachPreview(cam.id, h.surface)

                            override fun surfaceDestroyed(h: SurfaceHolder) = DashcamService.attachPreview(cam.id, null)
                        },
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            // Never under the enlarge icon at the other end (32 dp and its margins).
            Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = if (showToggle && !narrow) 60.dp else 10.dp).clip(cardShape()).background(Color(0xB0000000)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val recording = status?.state == CamState.RECORDING
            val stateText = stringResource(if (recording) R.string.state_recording else R.string.state_waiting)
            // On the dark veil over the picture whatever the theme: the light orange of the dark palette.
            Box(Modifier.semantics { contentDescription = stateText }) { Dot(if (recording) p.record else Color(0xFFFFB74D), 14.dp) }
            Spacer(Modifier.width(8.dp))
            Text(cam.name, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (recording && status != null && status.fps > 0) {
                Text(
                    "  ${status.width}×${status.height} · ${status.fps.toInt()} fps",
                    color = Color(0xFFB8C2CF),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showToggle) {
            Icon(
                if (single) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                contentDescription = stringResource(if (single) R.string.camera_show_all else R.string.camera_enlarge),
                tint = Color.White,
                modifier =
                    Modifier
                        .align(if (narrow) Alignment.BottomEnd else Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(cardShape())
                        .background(Color(0xB0000000))
                        .padding(6.dp)
                        .size(32.dp),
            )
        }
        if (status != null && status.state == CamState.WAITING) {
            Text(
                context.getString(DashcamService.problemText(status.problem), cam.name),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .clip(cardShape())
                        .background(Color(0xC0000000))
                        .padding(16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
    }
}

