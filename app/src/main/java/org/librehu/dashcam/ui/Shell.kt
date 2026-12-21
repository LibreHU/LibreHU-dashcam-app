package org.librehu.dashcam.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.dashcam.DashcamService
import org.librehu.dashcam.R
import org.librehu.dashcam.Route
import org.librehu.dashcam.Settings
import java.io.File
import java.text.Normalizer
import java.util.Locale

/*
 * The app's frame, the same as LibreHU-service's (its ui/Shell.kt and ui/SettingsSearch.kt), as every LibreHU app
 * since 21/12/2026 (« je veux que toute les applications ressemble au service avec la barre de recherche ») :
 * on a large screen the menu on the left (the app's name, the search, the categories with their coloured badge and a
 * summary) and the page on the right in a rounded surface; on a phone one column (the menu, then the page with Back).
 * Live and Racing need the whole screen: they open full screen with a « Menu » button back to this frame.
 */

/** Categories of the menu, in order. [full]: opens full screen. */
enum class Category(
    val label: Int,
    val icon: ImageVector,
    val route: Route,
    val full: Boolean = false,
) {
    LIVE(R.string.tab_live, Icons.Filled.Videocam, Route.Live, true),
    RACING(R.string.tab_racing, Icons.Filled.Speed, Route.Racing, true),
    VIDEOS(R.string.tab_videos, Icons.Filled.VideoLibrary, Route.Videos),
    CAMERAS(R.string.set_cameras, Icons.Filled.CameraAlt, Route.Cameras),
    OVERLAY(R.string.set_overlay, Icons.Filled.TextFields, Route.Overlay),
    RECORDING(R.string.set_recording, Icons.Filled.SdStorage, Route.Recording),
    SOUND(R.string.set_sound, Icons.Filled.Mic, Route.Sound),
    STARTUP(R.string.set_startup, Icons.Filled.PowerSettingsNew, Route.Startup),
    RACING_SETTINGS(R.string.racing_settings, Icons.Filled.Tune, Route.RacingSettings),
    ABOUT(R.string.about, Icons.Filled.Info, Route.About),
    ;

    companion object {
        fun of(r: Route): Category =
            when (r) {
                is Route.Camera, Route.AddCamera -> CAMERAS
                else -> entries.firstOrNull { it.route == r } ?: VIDEOS
            }
    }
}

/** The whole app: full screen Live / Racing / player, or the menu frame with a page. */
@Composable
fun AppShell() {
    // The activity handles configuration changes itself (manifest): plain state survives the headlights' night mode.
    var full by remember { mutableStateOf<Route?>(Route.Live) }
    var stack by remember { mutableStateOf(listOf<Route>(Route.Videos)) }
    var player by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    /** Phone: the menu is the screen (true) or a page is (false). */
    var menuShown by remember { mutableStateOf(true) }
    val open: (Route) -> Unit = { r ->
        query = ""
        if (r == Route.Live || r == Route.Racing) {
            full = r
        } else {
            full = null
            stack = listOf(r)
            menuShown = false
        }
    }
    val push: (Route) -> Unit = { stack = stack + it }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }
    val toMenu: () -> Unit = {
        full = null
        menuShown = true
    }
    val p = CarColors.palette
    BoxWithConstraints(Modifier.fillMaxSize().background(p.background)) {
        val narrow = maxWidth < 600.dp
        BackHandler(enabled = player != null || full != Route.Live) {
            when {
                player != null -> player = null
                full == Route.Racing -> full = Route.Live
                query.isNotBlank() -> query = ""
                stack.size > 1 -> pop()
                narrow && !menuShown -> menuShown = true
                else -> full = Route.Live
            }
        }
        val path = player
        when {
            path != null -> PlayerScreen(File(path)) { player = null }
            full == Route.Live ->
                Box(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
                    LiveScreen(onAddCamera = { open(Route.Cameras).also { push(Route.AddCamera) } }, onMenu = toMenu)
                }
            full == Route.Racing ->
                Box(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
                    RacingScreen(onChooseGauges = { open(Route.RacingSettings) }, onMenu = toMenu)
                }
            else -> {
                val current = stack.last()
                // Back arrow: on a sub-page always; on a category's page only on a phone (the menu is beside it otherwise).
                val back: (() -> Unit)? = if (stack.size > 1) pop else if (narrow) ({ menuShown = true }) else null
                val page: @Composable () -> Unit = {
                    if (query.isNotBlank()) {
                        SearchResults(query, open)
                    } else {
                        PageFor(current, back, push, pop, { stack = stack.dropLast(1) + it }, open) { player = it.path }
                    }
                }
                if (narrow) {
                    if (menuShown || query.isNotBlank()) {
                        Column(Modifier.fillMaxSize().padding(16.dp)) {
                            MenuPane(Category.of(current), query, { query = it }, open, Modifier.weight(1f), showList = query.isBlank())
                            if (query.isNotBlank()) Box(Modifier.weight(3f).fillMaxWidth()) { page() }
                        }
                    } else {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp, vertical = 8.dp)) { page() }
                    }
                } else {
                    val paneWidth = if (maxWidth < 1100.dp) 360.dp else 420.dp
                    Row(Modifier.fillMaxSize()) {
                        MenuPane(
                            Category.of(current),
                            query,
                            { query = it },
                            open,
                            Modifier.width(paneWidth).fillMaxHeight().padding(start = 16.dp, top = 20.dp, bottom = 16.dp),
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(16.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(start = 24.dp, end = 24.dp, top = 16.dp),
                        ) { page() }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageFor(
    r: Route,
    back: (() -> Unit)?,
    push: (Route) -> Unit,
    pop: () -> Unit,
    replace: (Route) -> Unit,
    open: (Route) -> Unit,
    play: (File) -> Unit,
) {
    when (r) {
        Route.Videos -> VideosScreen(onBack = back, onGoLive = { open(Route.Live) }, onPlay = play)
        Route.Cameras -> CamerasPage(push, back)
        Route.AddCamera -> AddCameraPage(pop) { replace(Route.Camera(it)) }
        is Route.Camera -> CameraPage(r.id, pop)
        Route.Overlay -> OverlayPage(back)
        Route.Recording -> RecordingPage(back)
        Route.Sound -> SoundPage(back)
        Route.Startup -> StartupPage(back)
        Route.RacingSettings -> RacingSettingsPage(back)
        Route.About -> AboutPage(back)
        else -> Unit
    }
}

/** The menu: the app's name, the search, the categories (the current one marked and given the first key focus). */
@Composable
private fun MenuPane(
    current: Category,
    query: String,
    onQuery: (String) -> Unit,
    open: (Route) -> Unit,
    modifier: Modifier = Modifier,
    showList: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            stringResource(R.string.app_name),
            Modifier.padding(start = 16.dp, end = 8.dp),
            style = MaterialTheme.typography.headlineMedium,
            color = c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // Smaller rather than cut on a narrow pane or a phone, never under the title size (as the service).
            autoSize = TextAutoSize.StepBased(minFontSize = 24.sp, maxFontSize = MaterialTheme.typography.headlineMedium.fontSize),
        )
        Spacer(Modifier.height(12.dp))
        SearchField(query, onQuery, Modifier.padding(end = 8.dp))
        Spacer(Modifier.height(12.dp))
        if (showList) {
            val recording = DashcamService.state.collectAsState().value.recording
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (cat in Category.entries) {
                    CategoryRow(cat, cat == current && query.isBlank(), summary(cat, recording)) { open(cat.route) }
                }
            }
        }
    }
}

/** One line under a category, as Android's Settings: what is in it, or its state. */
@Composable
private fun summary(
    cat: Category,
    recording: Boolean,
): String {
    val context = LocalContext.current
    return when (cat) {
        Category.LIVE -> stringResource(if (recording) R.string.state_recording else R.string.state_stopped)
        Category.CAMERAS -> pluralCameras(remember { Settings(context).cameras.size })
        Category.OVERLAY -> stringResource(R.string.set_overlay_sub)
        Category.RECORDING -> stringResource(R.string.set_recording_sub)
        Category.SOUND -> stringResource(R.string.set_sound_sub)
        Category.STARTUP -> stringResource(R.string.set_startup_sub)
        Category.RACING_SETTINGS -> stringResource(R.string.set_racing_sub)
        else -> ""
    }
}

/** Badge colours, as the service's categories: three containers in turn, by kind of page. */
@Composable
private fun badge(cat: Category): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (cat) {
        Category.LIVE, Category.VIDEOS, Category.ABOUT -> c.primaryContainer to c.onPrimaryContainer
        Category.RACING, Category.RACING_SETTINGS -> c.tertiaryContainer to c.onTertiaryContainer
        else -> c.secondaryContainer to c.onSecondaryContainer
    }
}

@Composable
private fun CategoryRow(
    cat: Category,
    selected: Boolean,
    summary: String,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = badge(cat)
    // The current category: scrolled into view, and the first focus for the wheel and front keys.
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) runCatching { view.bringIntoView() } }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(end = 8.dp)
            .bringIntoViewRequester(view)
            .then(if (selected) Modifier.initialFocus(cat) else Modifier)
            .heightIn(min = 88.dp)
            .clip(CircleShape)
            .background(if (selected) c.secondaryContainer else Color.Transparent)
            .carFocus(CircleShape)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Icon(cat.icon, null, tint = fg, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(cat.label),
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) c.onSecondaryContainer else c.onSurface,
                // Two lines: « Enregistrement et stockage » was cut on a 360 dp pane and on a phone.
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The search field, as the service's: a pill on the highest container, 76 dp high, text at the body size. */
@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = RoundedCornerShape(36.dp),
        placeholder = { Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp)) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }, modifier = Modifier.padding(end = 4.dp)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.search_clear), tint = c.onSurface)
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors =
            OutlinedTextFieldDefaults.colors(
                focusedContainerColor = c.surfaceContainerHighest,
                unfocusedContainerColor = c.surfaceContainerHighest,
                focusedTextColor = c.onSurface,
                unfocusedTextColor = c.onSurface,
                focusedBorderColor = c.primary,
                unfocusedBorderColor = Color.Transparent,
                cursorColor = c.primary,
                focusedPlaceholderColor = c.onSurfaceVariant,
                unfocusedPlaceholderColor = c.onSurfaceVariant,
            ),
        modifier = modifier.fillMaxWidth().heightIn(min = 76.dp),
    )
}

/** Something the search finds: a category or one of its settings, by the label shown on its page. */
internal class SearchEntry(
    val route: Route,
    val title: String,
    /** The category it is in (empty for a category). */
    val path: String,
    /** Title and path without case nor accents. */
    val text: String,
)

internal object SearchIndex {
    /** The settings of each page, by their on-screen labels (the same strings as the pages). */
    private val SETTINGS: Map<Category, List<Int>> =
        mapOf(
            Category.VIDEOS to listOf(R.string.filter_protected, R.string.protect, R.string.delete),
            Category.CAMERAS to
                listOf(
                    R.string.camera_add, R.string.camera_name, R.string.camera_enabled, R.string.camera_mode, R.string.set_size,
                    R.string.camera_fps, R.string.camera_quality, R.string.camera_overlay, R.string.camera_flip, R.string.camera_mirror,
                    R.string.camera_audio, R.string.camera_delete,
                ),
            Category.OVERLAY to
                listOf(
                    R.string.ov_time, R.string.ov_speed, R.string.ov_position, R.string.ov_camera, R.string.ov_text, R.string.ov_engine,
                    R.string.ov_gforce, R.string.overlay_position, R.string.overlay_size, R.string.overlay_color, R.string.speed_source,
                    R.string.speed_unit, R.string.overlay_address,
                ),
            Category.RECORDING to listOf(R.string.set_segment, R.string.set_free, R.string.set_volume, R.string.set_gps),
            Category.SOUND to listOf(R.string.mic_source, R.string.mic_usb_pick),
            Category.STARTUP to
                listOf(R.string.set_acc, R.string.set_after_acc, R.string.set_autostart, R.string.set_screen_off, R.string.set_keep_alive, R.string.set_toasts),
            Category.RACING_SETTINGS to
                listOf(R.string.speed_source, R.string.racing_gauges, R.string.racing_gforce, R.string.g_source, R.string.g_calibrate, R.string.g_invert),
        )

    fun normalise(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)

    fun build(context: Context): List<SearchEntry> {
        val out = ArrayList<SearchEntry>()
        for (cat in Category.entries) {
            val name = context.getString(cat.label)
            out += SearchEntry(cat.route, name, "", normalise(name))
            for (id in SETTINGS[cat].orEmpty()) {
                val t = context.getString(id)
                out += SearchEntry(cat.route, t, name, normalise("$t $name"))
            }
        }
        return out
    }

    /** Entries holding every word of [query], best first (title starting with it, then title, then the rest). */
    fun find(
        entries: List<SearchEntry>,
        query: String,
    ): List<SearchEntry> {
        val q = normalise(query.trim())
        if (q.isEmpty()) return emptyList()
        val words = q.split(Regex("\\s+"))
        return entries
            .filter { e -> words.all { e.text.contains(it) } }
            .sortedBy { e ->
                val t = normalise(e.title)
                when {
                    t.startsWith(q) -> 0
                    t.contains(q) -> 1
                    else -> 2
                } * 10 + (if (e.path.isEmpty()) 0 else 1)
            }.distinctBy { it.route to it.title }
    }
}

/** Results: each opens its page (Live and Racing full screen). */
@Composable
private fun SearchResults(
    query: String,
    open: (Route) -> Unit,
) {
    val context = LocalContext.current
    val all = remember { SearchIndex.build(context) }
    val hits = remember(query) { SearchIndex.find(all, query) }
    if (hits.isEmpty()) {
        Text(
            stringResource(R.string.search_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(hits, key = { it.route.toString() + "/" + it.title }) { e ->
            LinkRow(e.title, e.path.ifEmpty { null }, null) { open(e.route) }
        }
    }
}

/** About: the version and the licence (was the last row of the old Settings page). */
@Composable
fun AboutPage(onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(stringResource(R.string.about), onBack)
        InfoRow(
            "LibreHU Dashcam ${org.librehu.dashcam.BuildConfig.VERSION_NAME}",
            stringResource(R.string.about_text),
            Icons.Filled.Info,
        )
    }
}
