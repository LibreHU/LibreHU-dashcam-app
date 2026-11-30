package org.librehu.dashcam.ui

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import kotlin.math.ceil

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

@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val p = CarColors.palette
    val settings = remember { Settings(context) }
    val state by DashcamService.state.collectAsState()
    val statuses by DashcamService.cameraStatus.collectAsState()
    val cameras = remember(state.recording) { settings.cameras.filter { it.enabled } }
    var focused by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var est by remember { mutableStateOf<Estimate?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    LaunchedEffect(cameras) {
        while (true) {
            est = withContext(Dispatchers.IO) { estimate(context, settings, cameras) }
            delay(10_000)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                cameras.isEmpty() -> Message(stringResource(R.string.live_no_camera))
                !state.recording -> Message(state.error ?: stringResource(R.string.not_recording))
                else -> {
                    val shown = cameras.filter { focused == null || it.id == focused }
                    CameraGrid(shown, statuses) { id -> focused = if (focused == null) id else null }
                }
            }
            if (state.protectedAt > 0 && now - state.protectedAt < 3000) {
                Text(
                    stringResource(R.string.protected_done),
                    color = Color.White,
                    fontSize = Car.title,
                    modifier = Modifier.align(Alignment.Center).clip(cardShape()).background(Color(0xE01E7A46)).padding(20.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.recording) {
                BigButton(stringResource(R.string.stop), Icons.Filled.Stop, p.surfaceHigh, p.text) {
                    DashcamService.send(context, DashcamService.ACTION_STOP)
                }
                BigButton(stringResource(R.string.protect), Icons.Filled.Lock, p.record) {
                    DashcamService.send(context, DashcamService.ACTION_PROTECT)
                }
            } else {
                BigButton(stringResource(R.string.record), Icons.Filled.FiberManualRecord, p.record) {
                    DashcamService.send(context, DashcamService.ACTION_START)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                if (state.recording) {
                    val s = ((now - state.segmentSince) / 1000).coerceAtLeast(0)
                    Text(
                        stringResource(R.string.live_segment, s / 60, s % 60, cameras.size),
                        color = p.text,
                        fontSize = Car.body,
                        maxLines = 1,
                    )
                }
                est?.let {
                    Text(
                        stringResource(R.string.live_estimate, duration(context, it.loopSeconds), gigabytes(it.freeBytes)),
                        color = p.textDim,
                        fontSize = Car.small,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().clip(cardShape()).background(CarColors.palette.surface), contentAlignment = Alignment.Center) {
        Text(text, color = CarColors.palette.textDim, fontSize = Car.body, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
    }
}

@Composable
private fun CameraGrid(
    cameras: List<CameraConfig>,
    statuses: Map<String, CamStatus>,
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
                            if (cam != null) Tile(cam, statuses[cam.id]) { onTap(cam.id) }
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
                Box(Modifier.fillMaxWidth().height(200.dp)) { Tile(cam, statuses[cam.id]) { onTap(cam.id) } }
            }
        }
    }
}

/** One camera: live picture (drawn by the recorder into this surface), name, state, problem. */
@Composable
private fun Tile(
    cam: CameraConfig,
    status: CamStatus?,
    onTap: () -> Unit,
) {
    val context = LocalContext.current
    val p = CarColors.palette
    DisposableEffect(cam.id) { onDispose { DashcamService.attachPreview(cam.id, null) } }
    Box(
        Modifier
            .fillMaxSize()
            .clip(cardShape())
            .background(Color.Black)
            .carFocus()
            .clickable(role = Role.Button, onClick = onTap),
    ) {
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
            Modifier.align(Alignment.TopStart).padding(10.dp).clip(cardShape()).background(Color(0xB0000000)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val recording = status?.state == CamState.RECORDING
            Dot(if (recording) p.record else p.warning, 14.dp)
            Spacer(Modifier.width(8.dp))
            Text(cam.name, color = Color.White, fontSize = Car.small, maxLines = 1)
            if (recording && status != null && status.fps > 0) {
                Text("  ${status.width}×${status.height} · ${status.fps.toInt()} fps", color = Color(0xFFB8C2CF), fontSize = 16.sp, maxLines = 1)
            }
        }
        if (status != null && status.state == CamState.WAITING) {
            Text(
                context.getString(DashcamService.problemText(status.problem), cam.name),
                color = Color.White,
                fontSize = Car.small,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).clip(cardShape()).background(Color(0xC0000000)).padding(16.dp),
            )
        }
    }
}

