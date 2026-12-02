package org.librehu.dashcam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Google « Design for Driving » minimums used everywhere: 76 dp targets, 24 sp body text. */
object Car {
    val target = 76.dp
    val gap = 16.dp
    val body = 24.sp
    val small = 20.sp
    val title = 28.sp
}

fun cardShape(): Shape = if (CarColors.palette.square) RoundedCornerShape(0.dp) else RoundedCornerShape(16.dp)

fun pillShape(): Shape = if (CarColors.palette.square) RoundedCornerShape(0.dp) else RoundedCornerShape(38.dp)

/** Visible focus for the steering wheel / panel keys: an accent ring around the focused control. */
@Composable
fun Modifier.carFocus(shape: Shape = cardShape()): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .then(if (focused) Modifier.border(3.dp, CarColors.palette.accent, shape) else Modifier)
}

@Composable
fun PageHeader(
    title: String,
    onBack: (() -> Unit)?,
) {
    val p = CarColors.palette
    Row(Modifier.fillMaxWidth().heightIn(min = Car.target), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier
                    .size(Car.target)
                    .clip(CircleShape)
                    .carFocus(CircleShape)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(org.librehu.dashcam.R.string.back),
                    tint = p.text,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(title, color = p.text, fontSize = Car.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = CarColors.palette.accent, fontSize = Car.small, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

/** A card row: icon, title, optional value / subtitle, chevron when it opens a page. */
@Composable
fun LinkRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tint: Color = CarColors.palette.text,
    chevron: Boolean = true,
    onClick: () -> Unit,
) {
    val p = CarColors.palette
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Car.target + 8.dp)
            .padding(vertical = 4.dp)
            .clip(cardShape())
            .background(p.surface)
            .carFocus()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = Car.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, color = p.textDim, fontSize = Car.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = p.textDim, modifier = Modifier.size(32.dp))
    }
}

/** The same card as [LinkRow], for information only: no click, no focus stop for the steering wheel keys. */
@Composable
fun InfoRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
) {
    val p = CarColors.palette
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Car.target + 8.dp)
            .padding(vertical = 4.dp)
            .clip(cardShape())
            .background(p.surface)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = p.text, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = Car.body)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, color = p.textDim, fontSize = Car.small)
        }
    }
}

@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val p = CarColors.palette
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Car.target + 8.dp)
            .padding(vertical = 4.dp)
            .clip(cardShape())
            .background(p.surface)
            .carFocus()
            // toggleable, not clickable: the on / off state reaches TalkBack (the Switch below only draws it).
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) p.text else p.textDim, fontSize = Car.body)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, color = p.textDim, fontSize = Car.small)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = p.accent, checkedThumbColor = p.onAccent),
        )
    }
}

/** A title and a row of choices (pills): the chosen one filled with the accent. */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    subtitle: String? = null,
    onSelect: (T) -> Unit,
) {
    val p = CarColors.palette
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(cardShape())
            .background(p.surface)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(title, color = p.text, fontSize = Car.body)
        if (!subtitle.isNullOrEmpty()) Text(subtitle, color = p.textDim, fontSize = Car.small)
        Row(
            Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            options.forEach { (value, label) -> Pill(label, value == selected) { onSelect(value) } }
        }
    }
}

@Composable
fun Pill(
    label: String,
    selected: Boolean,
    minWidth: Dp = 96.dp,
    onClick: () -> Unit,
) {
    val p = CarColors.palette
    Box(
        Modifier
            .heightIn(min = Car.target)
            .clip(pillShape())
            .background(if (selected) p.accent else p.surfaceHigh)
            .carFocus(pillShape())
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .widthIn(min = minWidth)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) p.onAccent else p.text, fontSize = Car.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Big action button (record, protect…). */
@Composable
fun BigButton(
    label: String,
    icon: ImageVector,
    container: Color,
    content: Color = Color.White,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .heightIn(min = 96.dp)
            .clip(pillShape())
            .background(container)
            .carFocus(pillShape())
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(36.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = content, fontSize = Car.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Message centred in a card, with an optional big action button below it (empty states, permission). */
@Composable
fun MessageCard(
    text: String,
    action: String? = null,
    actionIcon: ImageVector? = null,
    modifier: Modifier = Modifier,
    onAction: () -> Unit = {},
) {
    val p = CarColors.palette
    Column(
        modifier.fillMaxWidth().clip(cardShape()).background(p.surface).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
    ) {
        Text(text, color = p.textDim, fontSize = Car.body, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && actionIcon != null) BigButton(action, actionIcon, p.accent, p.onAccent, onClick = onAction)
    }
}

/** Small round status dot. */
@Composable
fun Dot(
    color: Color,
    size: Dp = 16.dp,
) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun RowScope.Fill() = Spacer(Modifier.weight(1f))
