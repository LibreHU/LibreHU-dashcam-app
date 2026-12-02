package org.librehu.dashcam

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.dashcam.ui.AddCameraPage
import org.librehu.dashcam.ui.CameraPage
import org.librehu.dashcam.ui.CamerasPage
import org.librehu.dashcam.ui.Car
import org.librehu.dashcam.ui.CarColors
import org.librehu.dashcam.ui.CarTheme
import org.librehu.dashcam.ui.Dot
import org.librehu.dashcam.ui.LiveScreen
import org.librehu.dashcam.ui.OverlayPage
import org.librehu.dashcam.ui.PlayerScreen
import org.librehu.dashcam.ui.RacingScreen
import org.librehu.dashcam.ui.RacingSettingsPage
import org.librehu.dashcam.ui.RecordingPage
import org.librehu.dashcam.ui.SettingsRoot
import org.librehu.dashcam.ui.SoundPage
import org.librehu.dashcam.ui.StartupPage
import org.librehu.dashcam.ui.ThemeFollower
import org.librehu.dashcam.ui.VideosScreen
import org.librehu.dashcam.ui.carFocus
import org.librehu.dashcam.ui.cardShape
import java.io.File

/** Pages of the app; the first four are the rail's. */
sealed interface Route {
    data object Live : Route

    data object Videos : Route

    data object Racing : Route

    data object Settings : Route

    data object Cameras : Route

    data object AddCamera : Route

    data class Camera(
        val id: String,
    ) : Route

    data object Overlay : Route

    data object Recording : Route

    data object Sound : Route

    data object Startup : Route

    data object RacingSettings : Route

    data class Player(
        val path: String,
    ) : Route
}

/** One activity: a rail of four destinations on the left (Android Auto style), short pages on the right. */
class MainActivity : ComponentActivity() {
    private lateinit var theme: ThemeFollower

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings(this).migrate()
        // Permissions: asked from the Live screen, with the reason first (PermissionCard), not in bulk at start-up.
        theme = ThemeFollower(this)
        setContent { CarTheme { App() } }
    }

    override fun onStart() {
        super.onStart()
        theme.start()
    }

    override fun onStop() {
        theme.stop()
        super.onStop()
    }
}

@Composable
private fun App() {
    var stack by remember { mutableStateOf(listOf<Route>(Route.Live)) }
    val current = stack.last()
    val push: (Route) -> Unit = { stack = stack + it }
    val back: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }
    BackHandler(enabled = stack.size > 1, onBack = back)
    val p = CarColors.palette
    if (current is Route.Player) {
        PlayerScreen(File(current.path), back)
        return
    }
    Row(Modifier.fillMaxSize().background(p.background)) {
        Rail(stack.first()) { stack = listOf(it) }
        Box(Modifier.fillMaxSize().padding(start = 8.dp, end = Car.gap, top = 12.dp, bottom = 12.dp)) {
            when (current) {
                Route.Live -> LiveScreen(onAddCamera = { stack = listOf(Route.Settings, Route.Cameras, Route.AddCamera) })
                Route.Videos -> VideosScreen { push(Route.Player(it.path)) }
                Route.Racing -> RacingScreen(onChooseGauges = { stack = listOf(Route.Settings, Route.RacingSettings) })
                Route.Settings -> SettingsRoot(push)
                Route.Cameras -> CamerasPage(push, back)
                Route.AddCamera -> AddCameraPage(back) { stack = stack.dropLast(1) + Route.Camera(it) }
                is Route.Camera -> CameraPage(current.id, back)
                Route.Overlay -> OverlayPage(back)
                Route.Recording -> RecordingPage(back)
                Route.Sound -> SoundPage(back)
                Route.Startup -> StartupPage(back)
                Route.RacingSettings -> RacingSettingsPage(back)
                is Route.Player -> Unit
            }
        }
    }
}

@Composable
private fun Rail(
    selected: Route,
    onSelect: (Route) -> Unit,
) {
    val p = CarColors.palette
    val recording by DashcamService.state.collectAsState()
    Column(
        Modifier.width(112.dp).fillMaxHeight().background(p.surface).padding(vertical = 12.dp).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RailItem(stringResource(R.string.tab_live), Icons.Filled.Videocam, selected == Route.Live, recording.recording) { onSelect(Route.Live) }
        RailItem(stringResource(R.string.tab_videos), Icons.Filled.VideoLibrary, selected == Route.Videos) { onSelect(Route.Videos) }
        RailItem(stringResource(R.string.tab_racing), Icons.Filled.Speed, selected == Route.Racing) { onSelect(Route.Racing) }
        RailItem(stringResource(R.string.tab_settings), Icons.Filled.Settings, selected == Route.Settings) { onSelect(Route.Settings) }
    }
}

@Composable
private fun RailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    recording: Boolean = false,
    onClick: () -> Unit,
) {
    val p = CarColors.palette
    Column(
        Modifier
            .width(96.dp)
            .clip(cardShape())
            .background(if (selected) p.surfaceHigh else p.surface)
            .carFocus()
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Icon(icon, contentDescription = null, tint = if (selected) p.accent else p.textDim, modifier = Modifier.size(36.dp))
            if (recording) {
                val rec = stringResource(R.string.state_recording)
                Box(Modifier.align(Alignment.TopEnd).semantics { contentDescription = rec }) { Dot(p.record, 12.dp) }
            }
        }
        Spacer(Modifier.height(4.dp))
        // Two lines allowed: long labels (some languages, larger font scale) wrap instead of being cut.
        Text(
            label,
            color = if (selected) p.text else p.textDim,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        )
    }
}
