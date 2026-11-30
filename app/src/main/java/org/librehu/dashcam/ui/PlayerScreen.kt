package org.librehu.dashcam.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.librehu.dashcam.record.MjpegAviReader
import org.librehu.dashcam.storage.Segment

/** Plays a segment: MJPEG AVI with our own reader (Android has no AVI / MJPEG player), MP4 with VideoView. */
@Composable
fun PlayerScreen(
    segment: Segment,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().height(76.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(76.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Color.White)
            }
            Text(segment.video.name, color = Color.White, fontSize = 24.sp)
        }
        if (segment.video.extension == "mp4") {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoPath(segment.video.path)
                        setMediaController(android.widget.MediaController(ctx))
                        start()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            MjpegPlayer(segment)
        }
    }
}

@Composable
private fun MjpegPlayer(segment: Segment) {
    val reader = remember(segment) { runCatching { MjpegAviReader(segment.video) }.getOrNull() }
    DisposableEffect(reader) { onDispose { reader?.close() } }
    if (reader == null || reader.frameCount == 0) {
        Text("—", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(24.dp))
        return
    }
    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    val buffer = remember { arrayOf(ByteArray(1 shl 20)) }
    LaunchedEffect(index) {
        bitmap = withContext(Dispatchers.IO) {
            val (b, n) = reader.frame(index, buffer[0])
            buffer[0] = b
            BitmapFactory.decodeByteArray(b, 0, n)
        } ?: bitmap
    }
    LaunchedEffect(playing) {
        val frameMs = (1000.0 / reader.fps).toLong().coerceIn(10, 1000)
        while (playing && index < reader.frameCount - 1) {
            delay(frameMs)
            index++
        }
        if (index >= reader.frameCount - 1) playing = false
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Row(Modifier.fillMaxWidth().height(84.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (!playing && index >= reader.frameCount - 1) index = 0
                playing = !playing
            }, modifier = Modifier.size(76.dp)) {
                Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
            }
            Slider(
                value = index.toFloat(),
                onValueChange = {
                    playing = false
                    index = it.toInt().coerceIn(0, reader.frameCount - 1)
                },
                valueRange = 0f..(reader.frameCount - 1).coerceAtLeast(1).toFloat(),
                modifier = Modifier.weight(1f),
            )
            val s = (index / reader.fps).toInt()
            Text("  %02d:%02d".format(s / 60, s % 60), color = Color.White, fontSize = 22.sp)
        }
    }
}
