package org.librehu.dashcam

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.dashcam.storage.Segment
import org.librehu.dashcam.ui.LiveScreen
import org.librehu.dashcam.ui.PlayerScreen
import org.librehu.dashcam.ui.SettingsScreen
import org.librehu.dashcam.ui.VideosScreen

/** Three screens (live, videos, settings) sized for a car screen: 76 dp touch targets, 24 sp text. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
            .launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION))
        val colors =
            darkColorScheme(
                primary = Color(0xFF4AA3FF),
                background = Color(0xFF0B0F15),
                surface = Color(0xFF121924),
                error = Color(0xFFFF5A5F),
            )
        setContent {
            MaterialTheme(colorScheme = colors) {
                App()
            }
        }
    }
}

private enum class Tab { LIVE, VIDEOS, SETTINGS }

@Composable
private fun App() {
    var tab by remember { mutableStateOf(Tab.LIVE) }
    var playing by remember { mutableStateOf<Segment?>(null) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val current = playing
        if (current != null) {
            PlayerScreen(current) { playing = null }
            return@Column
        }
        Row(Modifier.fillMaxWidth().height(76.dp).background(MaterialTheme.colorScheme.surface), horizontalArrangement = Arrangement.SpaceEvenly) {
            TabButton(stringResource(R.string.tab_live), Icons.Filled.Videocam, tab == Tab.LIVE) { tab = Tab.LIVE }
            TabButton(stringResource(R.string.tab_videos), Icons.Filled.VideoLibrary, tab == Tab.VIDEOS) { tab = Tab.VIDEOS }
            TabButton(stringResource(R.string.tab_settings), Icons.Filled.Settings, tab == Tab.SETTINGS) { tab = Tab.SETTINGS }
        }
        Box(Modifier.fillMaxSize()) {
            when (tab) {
                Tab.LIVE -> LiveScreen()
                Tab.VIDEOS -> VideosScreen { playing = it }
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}

@Composable
private fun TabButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = if (selected) MaterialTheme.colorScheme.primary else Color(0xFFB8C2CF)
    TextButton(onClick = onClick, modifier = Modifier.height(76.dp).padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = color)
            Text("  $label", color = color, fontSize = 24.sp)
        }
    }
}
