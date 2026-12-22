package org.librehu.dashcam.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.view.SurfaceView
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.librehu.dashcam.R
import org.librehu.dashcam.record.MjpegAviReader

/** Plays a video: MPEG-TS / MP4 with Media3 ExoPlayer (seekable, sound), MJPEG AVI with our own reader. */
@Composable
fun PlayerScreen(
    file: File,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().height(Car.target), verticalAlignment = Alignment.CenterVertically) {
            BackButton(onBack, tint = Color.White)
            Text(videoTitle(file), color = Color.White, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (file.extension == "avi") MjpegPlayer(file) else ExoVideo(file)
    }
}

@Composable
private fun ExoVideo(file: File) {
    val context = LocalContext.current
    // One player per file: it is released with it.
    val player = remember(file) { ExoPlayer.Builder(context).build() }
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var length by remember { mutableLongStateOf(0L) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        player.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(file)))
        player.prepare()
        player.playWhenReady = true
        val l =
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    playing = isPlaying
                }

                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                }
            }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            player.release()
        }
    }
    Every(250, player) {
        position = player.currentPosition
        length = player.duration.coerceAtLeast(0)
    }
    // Another app on the screen: no sound of a video nobody sees.
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    if (failed) {
        Unreadable()
        return
    }
    Column(Modifier.fillMaxSize()) {
        AndroidView(factory = { SurfaceView(it).also(player::setVideoSurfaceView) }, modifier = Modifier.weight(1f).fillMaxWidth())
        Controls(
            playing = playing,
            fraction = if (length > 0) position.toFloat() / length else 0f,
            seconds = position / 1000,
            total = length / 1000,
            onPlay = { if (player.isPlaying) player.pause() else player.play() },
            onSeek = { f -> if (length > 0) player.seekTo((f * length).toLong()) },
        )
    }
}

@Composable
private fun MjpegPlayer(file: File) {
    val reader = remember(file) { runCatching { MjpegAviReader(file) }.getOrNull() }
    DisposableEffect(reader) { onDispose { reader?.close() } }
    if (reader == null || reader.frameCount == 0) {
        Unreadable()
        return
    }
    var index by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var seekTo by remember { mutableFloatStateOf(-1f) }
    // One picture at a time, always the latest asked for. Never cancelled by the next one: with a big picture, slower to
    // decode than the video's frame time, no picture ever came out (and two decodes shared the buffer).
    LaunchedEffect(reader) {
        var buffer = ByteArray(1 shl 20)
        snapshotFlow { index }.conflate().collect { i ->
            val picture =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val (b, n) = reader.frame(i, buffer)
                        buffer = b
                        BitmapFactory.decodeByteArray(b, 0, n)
                    }.getOrNull()
                }
            if (picture != null) bitmap = picture
        }
    }
    // Another app on the screen: paused, no sound of a video nobody sees.
    LifecycleStartEffect(reader) { onStopOrDispose { playing = false } }
    LaunchedEffect(playing, seekTo) {
        if (!playing) return@LaunchedEffect
        val frameMs = (1000.0 / reader.fps).toLong().coerceIn(10, 1000)
        val start = index
        // Sound from the same moment, written to an AudioTrack while the pictures follow the clock.
        val audio = if (reader.audioRate > 0 && reader.audioChunks > 0) launch(Dispatchers.IO) { playPcm(reader, start / reader.fps) } else null
        val t0 = System.currentTimeMillis()
        while (playing && index < reader.frameCount - 1) {
            delay(frameMs / 2)
            val target = start + ((System.currentTimeMillis() - t0) / frameMs).toInt()
            if (target != index) index = target.coerceAtMost(reader.frameCount - 1)
        }
        audio?.cancel()
        if (index >= reader.frameCount - 1) playing = false
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        }
        Controls(
            playing = playing,
            fraction = index / (reader.frameCount - 1).coerceAtLeast(1).toFloat(),
            seconds = (index / reader.fps).toLong(),
            total = (reader.frameCount / reader.fps).toLong(),
            onPlay = {
                if (!playing && index >= reader.frameCount - 1) index = 0
                playing = !playing
            },
            onSeek = { f ->
                index = (f * (reader.frameCount - 1)).toInt().coerceIn(0, reader.frameCount - 1)
                seekTo = f
            },
        )
    }
}

/** A video that cannot be read: a clip cut by a power loss, a damaged card. Back stays in the header above. */
@Composable
private fun Unreadable() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(R.string.video_unreadable), color = Color.White, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

/** Plays the PCM sound of [reader] from [fromSeconds] until cancelled. */
private suspend fun playPcm(
    reader: MjpegAviReader,
    fromSeconds: Double,
) {
    val rate = reader.audioRate
    val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val track =
        AudioTrack
            .Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(min, rate / 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    try {
        var skip = (fromSeconds * rate * 2).toLong() and -2L
        track.play()
        for (i in 0 until reader.audioChunks) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) break
            val n = reader.audioChunkLength(i)
            if (skip >= n) {
                skip -= n
                continue
            }
            val b = reader.audioChunk(i)
            track.write(b, skip.toInt(), n - skip.toInt())
            skip = 0
        }
    } finally {
        runCatching { track.stop() }
        track.release()
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Controls(
    playing: Boolean,
    fraction: Float,
    seconds: Long,
    total: Long,
    onPlay: () -> Unit,
    onSeek: (Float) -> Unit,
) {
    val p = CarColors.palette
    Row(Modifier.fillMaxWidth().height(96.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // Play / pause: the player's main key, a filled M3E icon button size M (56 dp), its shape morphing on press.
        FilledIconButton(
            onClick = onPlay,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.minimumInteractiveComponentSize().size(IconButtonDefaults.mediumContainerSize()).carFocus(CircleShape),
        ) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
                modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
            )
        }
        // Position: M3E slider size L (track 56 dp, handle 68 dp).
        CarSlider(
            value = fraction.coerceIn(0f, 1f),
            onValueChange = onSeek,
            valueRange = 0f..1f,
            modifier = Modifier.weight(1f).carFocus(pillShape()).padding(horizontal = 12.dp),
        )
        // Position and length: « 01:23 / 03:00 ».
        Text(
            String.format(Locale.ROOT, "%02d:%02d / %02d:%02d", seconds / 60, seconds % 60, total / 60, total % 60),
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}
