package org.librehu.dashcam

import android.os.Bundle
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import org.librehu.dashcam.ui.initialFocus
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import org.librehu.dashcam.ui.AddCameraPage
import org.librehu.dashcam.ui.CameraPage
import org.librehu.dashcam.ui.CamerasPage
import org.librehu.dashcam.ui.Car
import org.librehu.dashcam.ui.CarColors
import org.librehu.dashcam.ui.AppShell
import org.librehu.dashcam.ui.CarTheme
import org.librehu.dashcam.ui.Dot
import org.librehu.dashcam.ui.LiveScreen
import org.librehu.dashcam.ui.OverlayPage
import org.librehu.dashcam.ui.PlayerScreen
import org.librehu.dashcam.ui.RacingScreen
import org.librehu.dashcam.ui.RacingSettingsPage
import org.librehu.dashcam.ui.RecordingPage
import org.librehu.dashcam.ui.SoundPage
import org.librehu.dashcam.ui.StartupPage
import org.librehu.dashcam.ui.ThemeFollower
import org.librehu.dashcam.ui.VideosScreen
import org.librehu.dashcam.ui.carFocus
import org.librehu.dashcam.ui.cardShape
import java.io.File

/** Pages of the app (ui/Shell.kt: categories of the menu, Live and Racing full screen). */
sealed interface Route {
    data object Live : Route

    data object Videos : Route

    data object Racing : Route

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

    data object About : Route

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
        // Light / dark before the first frame (no flash of the default dark theme).
        theme.refresh()
        setContent { CarTheme { AppShell() } }
    }

    override fun onStart() {
        super.onStart()
        theme.start()
    }

    /**
     * The manifest keeps the activity on a uiMode change (headlights → night mode): without LibreHU Launcher, only
     * this call made the app follow Android's night mode (before 21/12/2026 it stayed light at night).
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        theme.refresh()
    }

    override fun onStop() {
        theme.stop()
        super.onStop()
    }
}
