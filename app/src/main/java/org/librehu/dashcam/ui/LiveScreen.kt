package org.librehu.dashcam.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.librehu.dashcam.DashcamService
import org.librehu.dashcam.LivePreview
import org.librehu.dashcam.R

/** Live picture (USB cameras), recording state, and the two big buttons: record / stop, protect. */
@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val state by DashcamService.state.collectAsState()
    val jpeg by LivePreview.jpeg.collectAsState()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(jpeg) {
        val data = jpeg ?: return@LaunchedEffect
        bitmap = withContext(Dispatchers.Default) {
            val o = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeByteArray(data, 0, data.size, o)
        } ?: bitmap
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Row(Modifier.fillMaxSize().padding(16.dp)) {
        Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black), contentAlignment = Alignment.Center) {
            val b = bitmap
            if (b != null && state.recording) {
                Image(b.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else {
                Text(
                    stringResource(if (state.recording) R.string.no_preview else R.string.not_recording),
                    color = Color(0xFFB8C2CF),
                    fontSize = 24.sp,
                )
            }
            if (state.recording) {
                Row(Modifier.align(Alignment.TopStart).padding(12.dp).background(Color(0xAA000000)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(Color(0xFFFF3B30)))
                    val s = ((now - state.segmentSince) / 1000).coerceAtLeast(0)
                    Text("  REC  %02d:%02d  ${state.file ?: ""}".format(s / 60, s % 60), color = Color.White, fontSize = 20.sp)
                }
            }
            if (state.protectedNow) {
                Text(
                    stringResource(R.string.protected_done),
                    color = Color.White,
                    fontSize = 28.sp,
                    modifier = Modifier.align(Alignment.Center).background(Color(0xCC1E7A46)).padding(16.dp),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.width(220.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (state.recording) {
                BigButton(stringResource(R.string.stop), Icons.Filled.Stop, Color(0xFF3A4350)) {
                    DashcamService.send(context, DashcamService.ACTION_STOP)
                }
                BigButton(stringResource(R.string.protect), Icons.Filled.Lock, Color(0xFFB3261E)) {
                    DashcamService.send(context, DashcamService.ACTION_PROTECT)
                }
            } else {
                BigButton(stringResource(R.string.record), Icons.Filled.FiberManualRecord, Color(0xFFB3261E)) {
                    DashcamService.send(context, DashcamService.ACTION_START)
                }
            }
            state.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 18.sp)
            }
        }
    }
}

@Composable
fun BigButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(96.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp))
        Text("  $label", fontSize = 24.sp)
    }
}
