package org.librehu.dashcam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
            style = MaterialTheme.typography.bodySmall,
        )
        // Which videos: a M3E connected button group, or a drop-down list with more than 4 choices (before:
        // a row of hand-made pills that scrolled sideways).
        Choices(
            listOf<Pair<Filter, String>>(Filter.All to stringResource(R.string.filter_all), Filter.Protected to stringResource(R.string.filter_protected)) +
                cameras.map { Filter.Camera(it) to it },
            filter,
            Modifier.padding(vertical = 10.dp),
        ) { filter = it }
        if (shown.isEmpty()) {
            // Empty: the action that fills it, not only a sentence.
            MessageCard(stringResource(R.string.no_videos), stringResource(R.string.videos_go_live), Icons.Filled.Videocam, Modifier.fillMaxSize(), onGoLive)
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.video.path }) { seg ->
                // A video: M3E list item (touch: play), its protect and delete keys at the end.
                ListItem(
                    onClick = { onPlay(seg.video) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).carFocus(cardShape()),
                    leadingContent = {
                        Icon(
                            if (seg.protected) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = if (seg.protected) p.warning else p.textDim,
                            modifier = Modifier.size(28.dp),
                        )
                    },
                    supportingContent = {
                        Text(
                            stringResource(R.string.size_mb, seg.video.length() / 1048576.0) + " · " + seg.video.extension.uppercase(),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    trailingContent = { Row(verticalAlignment = Alignment.CenterVertically) { VideoActions(seg, armed, { armed = it }, store) { refresh++ } } },
                    verticalAlignment = Alignment.CenterVertically,
                    shapes = ListItemDefaults.segmentedShapes(0, 1),
                    colors = ListItemDefaults.segmentedColors(containerColor = p.surface, contentColor = p.text, supportingContentColor = p.textDim),
                    contentPadding = PaddingValues(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                ) {
                    // Three lines: the date and the camera stay whole on a phone (360 dp, font 130 %).
                    Text(videoTitle(seg.video), style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Protect / release, then delete (two taps) or nothing for a protected video. */
@Composable
private fun VideoActions(
    seg: Segment,
    armed: File?,
    setArmed: (File?) -> Unit,
    store: SegmentStore,
    refresh: () -> Unit,
) {
    val p = CarColors.palette
    RoundAction(
        if (seg.protected) Icons.Filled.LockOpen else Icons.Filled.Lock,
        stringResource(if (seg.protected) R.string.unprotect else R.string.protect),
        p.text,
    ) {
        store.toggleProtect(seg)
        if (armed == seg.video) setArmed(null)
        refresh()
    }
    when {
        // Protected: no delete button, release it first (the lock button next to it).
        seg.protected -> Spacer(Modifier.minimumInteractiveComponentSize().size(IconButtonDefaults.mediumContainerSize()))
        armed == seg.video ->
            ConfirmAction(stringResource(R.string.delete_confirm)) {
                store.delete(seg)
                setArmed(null)
                refresh()
            }
        else -> RoundAction(Icons.Filled.Delete, stringResource(R.string.delete), p.textDim) { setArmed(seg.video) }
    }
}

/** A key of a video row: a standard M3E icon button, size M (56 dp, icon 24 dp), shape morph on press. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RoundAction(
    icon: ImageVector,
    description: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.minimumInteractiveComponentSize().size(IconButtonDefaults.mediumContainerSize()).carFocus(CircleShape),
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(IconButtonDefaults.mediumIconSize))
    }
}

/** Second tap of a delete: the action spelled out, a filled M3E button size M in the record colour. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ConfirmAction(
    label: String,
    onClick: () -> Unit,
) {
    val p = CarColors.palette
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(SIZE_M),
        colors = ButtonDefaults.buttonColors(containerColor = p.recordButton, contentColor = p.onRecordButton),
        contentPadding = ButtonDefaults.contentPaddingFor(SIZE_M),
        modifier = Modifier.heightIn(min = SIZE_M).carFocus(pillShape()),
    ) {
        Text(label, style = MaterialTheme.typography.labelMediumEmphasized, maxLines = 1)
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
