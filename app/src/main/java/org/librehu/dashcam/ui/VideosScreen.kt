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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.librehu.dashcam.R
import org.librehu.dashcam.Settings
import org.librehu.dashcam.storage.Segment
import org.librehu.dashcam.storage.SegmentStore
import java.io.File

private sealed interface Filter {
    data object All : Filter

    data object Protected : Filter

    data class Camera(
        val key: String,
    ) : Filter
}

/** Recorded videos, newest first; tap to play, protect / release, delete (second tap confirms). */
@Composable
fun VideosScreen(onPlay: (File) -> Unit) {
    val context = LocalContext.current
    val p = CarColors.palette
    val store = remember { SegmentStore(context, Settings(context).volume) }
    var refresh by remember { mutableIntStateOf(0) }
    var armed by remember { mutableStateOf<File?>(null) }
    var filter by remember { mutableStateOf<Filter>(Filter.All) }
    var all by remember { mutableStateOf(emptyList<Segment>()) }
    var free by remember { mutableStateOf(0L) }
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
        PageHeader(stringResource(R.string.tab_videos), null)
        Text(
            stringResource(R.string.videos_summary, all.size, all.count { it.protected }, gigabytes(free)),
            color = p.textDim,
            fontSize = Car.small,
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Pill(stringResource(R.string.filter_all), filter == Filter.All) { filter = Filter.All }
            Pill(stringResource(R.string.filter_protected), filter == Filter.Protected) { filter = Filter.Protected }
            cameras.forEach { key -> Pill(key, filter == Filter.Camera(key)) { filter = Filter.Camera(key) } }
        }
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize().clip(cardShape()).background(p.surface), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.no_videos), color = p.textDim, fontSize = Car.body)
            }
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
                        Text(label(seg), color = p.text, fontSize = Car.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        refresh++
                    }
                    RoundAction(Icons.Filled.Delete, stringResource(R.string.delete), if (armed == seg.video) p.record else p.textDim) {
                        if (armed == seg.video) {
                            store.delete(seg)
                            armed = null
                            refresh++
                        } else {
                            armed = seg.video
                        }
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

/** 20261130_093012_Avant.ts → « 30/11/2026 09:30:12 · Avant ». */
private fun label(s: Segment): String {
    val n = s.stamp
    if (n.length < 15) return s.video.nameWithoutExtension
    val time = "${n.substring(6, 8)}/${n.substring(4, 6)}/${n.substring(0, 4)}  ${n.substring(9, 11)}:${n.substring(11, 13)}:${n.substring(13, 15)}"
    return if (s.camera.isEmpty()) time else "$time · ${s.camera}"
}
