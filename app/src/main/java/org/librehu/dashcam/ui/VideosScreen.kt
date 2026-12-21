package org.librehu.dashcam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.librehu.dashcam.R
import org.librehu.dashcam.Settings
import org.librehu.dashcam.storage.Segment
import org.librehu.dashcam.storage.SegmentStore
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale

private sealed interface Filter {
    data object All : Filter

    data object Protected : Filter

    data class Camera(
        val key: String,
    ) : Filter
}

/**
 * Recorded videos, newest first; tap to play, protect / release, delete (second tap within 4 s confirms, with a text
 * saying so; a protected video must be released first).
 */
@Composable
fun VideosScreen(
    onBack: (() -> Unit)?,
    onGoLive: () -> Unit,
    onPlay: (File) -> Unit,
) {
    val context = LocalContext.current
    val p = CarColors.palette
    val store = remember { SegmentStore(context, Settings(context).volume) }
    var refresh by remember { mutableIntStateOf(0) }
    var armed by remember { mutableStateOf<File?>(null) }
    var filter by remember { mutableStateOf<Filter>(Filter.All) }
    var all by remember { mutableStateOf(emptyList<Segment>()) }
    var free by remember { mutableStateOf(0L) }
    LaunchedEffect(armed) {
        if (armed != null) {
            delay(4000)
            armed = null
        }
    }
    LaunchedEffect(refresh) {
        all = withContext(Dispatchers.IO) { store.list() }
        free = withContext(Dispatchers.IO) { store.freeBytes() }
    }
    val cameras = all.map { it.camera }.filter { it.isNotEmpty() }.distinct().sorted()
    val shown =
        all.filter {
            when (val f = filter) {
                Filter.All -> true
                Filter.Protected -> it.protected
                is Filter.Camera -> it.camera == f.key
            }
        }
    Column(Modifier.fillMaxSize()) {
        PageHeader(stringResource(R.string.tab_videos), onBack)
        Text(
            stringResource(R.string.videos_summary, all.size, all.count { it.protected }, gigabytes(free)),
            color = p.textDim,
            fontSize = Car.small,
        )
        Row(
            Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Pill(stringResource(R.string.filter_all), filter == Filter.All) { filter = Filter.All }
            Pill(stringResource(R.string.filter_protected), filter == Filter.Protected) { filter = Filter.Protected }
            cameras.forEach { key -> Pill(key, filter == Filter.Camera(key)) { filter = Filter.Camera(key) } }
        }
        if (shown.isEmpty()) {
            // Empty: the action that fills it (checklist n° 12), not only a sentence.
            MessageCard(stringResource(R.string.no_videos), stringResource(R.string.videos_go_live), Icons.Filled.Videocam, Modifier.fillMaxSize(), onGoLive)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.video.path }) { seg ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 88.dp)
                        .clip(cardShape())
                        .background(p.surface)
                        .carFocus()
                        .clickable(role = Role.Button) { onPlay(seg.video) }
                        .padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (seg.protected) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = null,
                        tint = if (seg.protected) p.warning else p.textDim,
                        modifier = Modifier.size(28.dp),
                    )
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(videoTitle(seg.video), color = p.text, fontSize = Car.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.size_mb, seg.video.length() / 1048576.0) + " · " + seg.video.extension.uppercase(),
                            color = p.textDim,
                            fontSize = Car.small,
                        )
                    }
                    RoundAction(
                        if (seg.protected) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        stringResource(if (seg.protected) R.string.unprotect else R.string.protect),
                        p.text,
                    ) {
                        store.toggleProtect(seg)
                        if (armed == seg.video) armed = null
                        refresh++
                    }
                    when {
                        // Protected: no delete button, release it first (the lock button next to it).
                        seg.protected -> Spacer(Modifier.size(Car.target))
                        armed == seg.video ->
                            ConfirmAction(stringResource(R.string.delete_confirm)) {
                                store.delete(seg)
                                armed = null
                                refresh++
                            }
                        else -> RoundAction(Icons.Filled.Delete, stringResource(R.string.delete), p.textDim) { armed = seg.video }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundAction(
    icon: ImageVector,
    description: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(Car.target)
            .clip(CircleShape)
            .carFocus(CircleShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(32.dp))
    }
}

/** Second tap of a delete: the action spelled out, in the record colour. */
@Composable
private fun ConfirmAction(
    label: String,
    onClick: () -> Unit,
) {
    val p = CarColors.palette
    Box(
        Modifier
            .heightIn(min = Car.target)
            .clip(pillShape())
            .background(p.recordButton)
            .carFocus(pillShape())
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = p.onRecordButton, fontSize = Car.small, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/**
 * 20261130_093012_Avant.ts → date and time in the user's language (« 30/11/2026 09:30:12 · Avant » in French,
 * « 11/30/26, 9:30:12 AM · Avant » in US English); the file name when it does not follow the pattern.
 */
fun videoTitle(video: File): String {
    val s = Segment(video, false)
    val date = runCatching { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).apply { isLenient = false }.parse(s.stamp) }.getOrNull()
    if (s.stamp.length < 15 || date == null) return video.nameWithoutExtension
    val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, Locale.getDefault()).format(date)
    return if (s.camera.isEmpty()) time else "$time · ${s.camera}"
}
