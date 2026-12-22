@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.librehu.dashcam.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.pm.PackageInfoCompat
import org.librehu.dashcam.R

/*
 * Infos: the Appropriate Legal Notices of the app (GNU AGPL v3 section 5 d) and the notices of the other projects it
 * uses. Version, copyright, licence (AGPL-3.0-or-later with the additional terms of its section 7: keep "Based on
 * LibreHU", mark a modified version as such), source code (section 13), contact, and the licence texts
 * (res/raw/licence_*.txt).
 */

/** A project whose code, resources or data the app uses: author, licence, and the licence text to show. */
internal class InfoNotice(
    val name: String,
    val author: String,
    val licence: String,
    val text: Int,
)

/** Source code of the app, offered to every user (AGPL section 13). */
private const val INFO_SOURCE = "https://github.com/LibreHU/LibreHU-dashcam-app"

internal val INFO_NOTICES =
    listOf(
        InfoNotice("Media3 ExoPlayer", "Google", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("Jetpack Compose, AndroidX, Material 3", "Google, The Android Open Source Project", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("Kotlin, kotlinx.coroutines", "JetBrains", "Apache-2.0", R.raw.licence_apache),
        InfoNotice("Google Sans Flex", "Google", "SIL OFL 1.1", R.raw.licence_ofl_google_sans_flex),
    )

/** Version name and code of the installed app. */
private fun versionOf(context: Context): String =
    runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})"
    }.getOrDefault("?")

/** The Infos page, inside a page that already scrolls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InfoColumn(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val version = remember { versionOf(context) }
    var shown by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val agpl = stringResource(R.string.info_licence_text)
    val terms = stringResource(R.string.info_terms)
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.app_name), color = c.onSurface, style = t.titleSmallEmphasized)
        Text(stringResource(R.string.info_version, version), color = c.onSurfaceVariant, style = t.bodySmall)
        Text(stringResource(R.string.info_based_on), color = c.primary, style = t.labelMedium)
        for (line in listOf(stringResource(R.string.info_copyright), stringResource(R.string.info_licence), stringResource(R.string.info_source, INFO_SOURCE), stringResource(R.string.info_contact))) {
            Text(line, color = c.onSurface, style = t.bodySmall)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            InfoButton(agpl) { shown = agpl to R.raw.licence_agpl }
            InfoButton(terms) { shown = terms to R.raw.licence_terms }
        }
        Text(stringResource(R.string.info_others), color = c.primary, style = t.labelMedium, modifier = Modifier.padding(top = 12.dp).semantics { heading() })
        Text(stringResource(R.string.info_others_hint), color = c.onSurfaceVariant, style = t.bodySmall)
        // A Material 3 Expressive segmented list (2 dp gaps, m3.material.io Lists > Specs): a touch opens the licence.
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            INFO_NOTICES.forEachIndexed { i, n ->
                ListItem(
                    onClick = { shown = n.name to n.text },
                    modifier = Modifier.fillMaxWidth().carFocus(MaterialTheme.shapes.large),
                    supportingContent = { Text("${n.author} · ${n.licence}", style = t.bodySmall) },
                    verticalAlignment = Alignment.CenterVertically,
                    shapes = ListItemDefaults.segmentedShapes(i, INFO_NOTICES.size),
                    colors = ListItemDefaults.segmentedColors(containerColor = c.surfaceContainerHigh),
                ) {
                    Text(n.name, style = t.labelMedium)
                }
            }
        }
    }
    shown?.let { (title, res) -> LicenceTextDialog(title, res) { shown = null } }
}

/** A licence, full screen. */
@Composable
private fun LicenceTextDialog(
    title: String,
    res: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val paragraphs =
        remember(res) {
            runCatching { context.resources.openRawResource(res).bufferedReader().use { it.readText() } }
                .getOrDefault("")
                .split("\n\n")
                .map { it.trim('\n') }
                .filter { it.isNotBlank() }
        }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).semantics { heading() })
                    InfoButton(stringResource(R.string.info_close), onDismiss)
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(paragraphs) { p -> Text(p, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }
        }
    }
}

/** A tonal button of the Material 3 Expressive size M (56 dp; its touch area is the car's 76 dp, see the theme). */
@Composable
private fun InfoButton(
    label: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(SIZE_M),
        modifier = Modifier.heightIn(min = SIZE_M).carFocus(CircleShape),
        contentPadding = ButtonDefaults.contentPaddingFor(SIZE_M),
    ) {
        Text(label, style = ButtonDefaults.textStyleFor(SIZE_M))
    }
}
