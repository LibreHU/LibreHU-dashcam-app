package org.librehu.dashcam.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.dashcam.R
import org.librehu.dashcam.Settings
import org.librehu.dashcam.storage.Segment
import org.librehu.dashcam.storage.SegmentStore
import java.io.File

/** Recorded segments, protected ones first; tap to play, lock / unlock, delete (twice to confirm). */
@Composable
fun VideosScreen(onPlay: (Segment) -> Unit) {
    val context = LocalContext.current
    val store = remember { SegmentStore(context, Settings(context).volume) }
    var refresh by remember { mutableIntStateOf(0) }
    var armedDelete by remember { mutableStateOf<File?>(null) }
    val segments = remember(refresh) { store.list().sortedWith(compareByDescending<Segment> { it.protected }.thenByDescending { it.video.name }) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        val free = store.freeBytes() / (1024 * 1024 * 1024.0)
        Text(
            stringResource(R.string.videos_summary, segments.size, segments.count { it.protected }, free),
            color = Color(0xFFB8C2CF),
            fontSize = 20.sp,
        )
        if (segments.isEmpty()) {
            Text(stringResource(R.string.no_videos), fontSize = 24.sp, color = Color.White, modifier = Modifier.padding(top = 24.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(segments, key = { it.video.path }) { seg ->
                Row(
                    Modifier.fillMaxWidth().height(84.dp).clickable { onPlay(seg) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        if (seg.protected) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = null,
                        tint = if (seg.protected) Color(0xFFFF8A65) else Color(0xFF6B7684),
                        modifier = Modifier.size(32.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(label(seg.video), fontSize = 24.sp, color = Color.White)
                        Text(
                            stringResource(R.string.size_mb, seg.video.length() / 1048576.0) + " · " + seg.video.extension.uppercase(),
                            fontSize = 16.sp,
                            color = Color(0xFF9AA6B5),
                        )
                    }
                    if (!seg.protected) {
                        IconButton(onClick = {
                            store.protect(seg.video)
                            refresh++
                        }, modifier = Modifier.size(76.dp)) {
                            Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.protect), tint = Color.White)
                        }
                    }
                    IconButton(onClick = {
                        if (armedDelete == seg.video) {
                            store.delete(seg)
                            armedDelete = null
                            refresh++
                        } else {
                            armedDelete = seg.video
                        }
                    }, modifier = Modifier.size(76.dp)) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = if (armedDelete == seg.video) MaterialTheme.colorScheme.error else Color(0xFF9AA6B5),
                        )
                    }
                }
                HorizontalDivider(color = Color(0xFF243040))
            }
        }
    }
}

/** 20261130_093012.avi → 30/11/2026 09:30:12. */
private fun label(f: File): String {
    val n = f.nameWithoutExtension
    if (n.length < 15) return n
    return "${n.substring(6, 8)}/${n.substring(4, 6)}/${n.substring(0, 4)}  ${n.substring(9, 11)}:${n.substring(11, 13)}:${n.substring(13, 15)}"
}
