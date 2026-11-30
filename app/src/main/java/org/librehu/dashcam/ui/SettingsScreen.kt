package org.librehu.dashcam.ui

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.librehu.dashcam.BuildConfig
import org.librehu.dashcam.R
import org.librehu.dashcam.Settings
import org.librehu.dashcam.storage.SegmentStore
import org.librehu.dashcam.uvc.UvcCameras

/** Settings: camera, segment length, picture size, free space kept, volume, start / screen-off / GPS switches. */
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val s = remember { Settings(context) }
    var tick by remember { mutableIntStateOf(0) }
    val cameras =
        remember(tick) {
            val uvc = UvcCameras.list().map { it.id to context.getString(R.string.camera_usb, it.name, it.node) }
            val cam2 =
                runCatching {
                    val m = context.getSystemService(CameraManager::class.java)
                    m.cameraIdList.map { id ->
                        val facing = m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
                        val kind =
                            when (facing) {
                                CameraCharacteristics.LENS_FACING_FRONT -> R.string.facing_front
                                CameraCharacteristics.LENS_FACING_BACK -> R.string.facing_back
                                else -> R.string.facing_external
                            }
                        id to context.getString(R.string.camera_android, id, context.getString(kind))
                    }
                }.getOrDefault(emptyList())
            uvc + cam2
        }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section(stringResource(R.string.set_camera))
        if (cameras.isEmpty()) Text(stringResource(R.string.no_camera_found), color = Color(0xFFB8C2CF), fontSize = 20.sp)
        cameras.forEach { (id, label) ->
            Choice(label, s.camera == id) {
                s.camera = id
                tick++
            }
        }
        OutlinedButton(onClick = { tick++ }, modifier = Modifier.heightIn(min = 76.dp)) { Text(stringResource(R.string.refresh), fontSize = 22.sp) }

        Section(stringResource(R.string.set_segment))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(1, 3, 5).forEach { m ->
                Choice(stringResource(R.string.minutes, m), s.segmentMinutes == m, Modifier.weight(1f)) {
                    s.segmentMinutes = m
                    tick++
                }
            }
        }

        Section(stringResource(R.string.set_size))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(720, 1080).forEach { h ->
                Choice("${h}p", s.height == h, Modifier.weight(1f)) {
                    s.height = h
                    tick++
                }
            }
        }

        Section(stringResource(R.string.set_free))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(1024, 2048, 5120).forEach { mb ->
                Choice(stringResource(R.string.size_gb, mb / 1024), s.keepFreeMb == mb, Modifier.weight(1f)) {
                    s.keepFreeMb = mb
                    tick++
                }
            }
        }

        Section(stringResource(R.string.set_volume))
        SegmentStore.volumes(context).forEach { (i, label) ->
            Choice(label, s.volume == i || (s.volume < 0 && i == 0 && SegmentStore.volumes(context).size == 1)) {
                s.volume = i
                tick++
            }
        }

        Toggle(stringResource(R.string.set_autostart), s.autoStart) {
            s.autoStart = it
            tick++
        }
        Toggle(stringResource(R.string.set_screen_off), s.recordScreenOff) {
            s.recordScreenOff = it
            tick++
        }
        Toggle(stringResource(R.string.set_gps), s.gps) {
            s.gps = it
            tick++
        }

        Section(stringResource(R.string.about))
        Text(
            "LibreHU Dashcam ${BuildConfig.VERSION_NAME}\n" + stringResource(R.string.about_text),
            color = Color(0xFFB8C2CF),
            fontSize = 18.sp,
        )
    }
}

@Composable
private fun Section(title: String) {
    Text(title, color = MaterialTheme.colorScheme.primary, fontSize = 24.sp, modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onClick: () -> Unit,
) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier.heightIn(min = 76.dp), colors = ButtonDefaults.buttonColors()) {
            Text(label, fontSize = 22.sp)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 76.dp)) {
            Text(label, fontSize = 22.sp, color = Color.White)
        }
    }
}

@Composable
private fun Toggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(76.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 24.sp, color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
