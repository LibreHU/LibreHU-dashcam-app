@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.librehu.dashcam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.librehu.dashcam.R

/** The most a driver reads at once (Google Design for Driving: 120 characters): past it, the rest is on demand. */
internal const val LONG_TEXT = 120

private val SENTENCE_END = Regex("""[.!?।](?=\s)|[。！？]""")
private val CLAUSE_ENDS = listOf(Regex("""\s?[:;](?=\s)|[：；]"""), Regex("""\s?[(（]"""), Regex(""",(?=\s)|[，、]"""))

/**
 * The start of [text], [LONG_TEXT] characters at most, and whether there is more: cut after a sentence, else before a
 * colon, a bracket or a comma (punctuation of the 20 languages), else between two words.
 */
internal fun splitLong(text: String): Pair<String, Boolean> {
    if (text.length <= LONG_TEXT) return text to false
    SENTENCE_END.findAll(text).map { it.range.last + 1 }.lastOrNull { it in 20..LONG_TEXT }?.let { return text.substring(0, it) to true }
    for (clause in CLAUSE_ENDS) {
        clause.findAll(text).map { it.range.first }.lastOrNull { it in 40..LONG_TEXT }?.let { return text.substring(0, it).trim() to true }
    }
    val cut = text.lastIndexOf(' ', LONG_TEXT - 2).takeIf { it > 40 } ?: (LONG_TEXT - 2)
    return text.substring(0, cut).trim() + " …" to true
}

/** An explanation: whole when it is short, else its start and « More details » (the car's smallest text, 20 sp). */
@Composable
internal fun LongText(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val (head, more) = remember(text) { splitLong(text) }
    var open by rememberSaveable(text) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (open) text else head, style = MaterialTheme.typography.bodySmall, color = color)
        if (more) MoreButton(open) { open = !open }
    }
}

/** « More details » / « Fewer details »: a Material 3 Expressive text button, size S (its touch area: the theme's 76 dp). */
@Composable
internal fun MoreButton(
    open: Boolean,
    onClick: () -> Unit,
) {
    val h = ButtonDefaults.MinHeight
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(h),
        contentPadding = ButtonDefaults.contentPaddingFor(h),
        modifier = Modifier.heightIn(min = h).carFocus(CircleShape),
    ) {
        Text(stringResource(if (open) R.string.ui_less else R.string.ui_more), style = MaterialTheme.typography.labelMedium)
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.padding(start = 4.dp).size(24.dp))
    }
}
