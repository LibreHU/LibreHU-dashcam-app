package org.librehu.dashcam.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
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
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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

/** Rounded block of Material 3 Expressive (24 dp, as LibreHU-service's rows). */
fun cardShape(): Shape = CARD

/** Fully rounded (buttons, chips, bars). */
fun pillShape(): Shape = CircleShape

private val CARD = RoundedCornerShape(24.dp)

/** Rows of a page: 88 dp at least (76 dp target + margin), as LibreHU-service. */
private val ROW = 88.dp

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
        // Page title as LibreHU-service's pages (headline), two lines rather than cut.
        Text(title, style = MaterialTheme.typography.headlineMedium, color = p.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** « Menu »: from a full screen page (Live, Racing) back to the menu with the search and the categories. */
@Composable
fun MenuButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = CarColors.palette
    BigButton(
        androidx.compose.ui.res.stringResource(org.librehu.dashcam.R.string.menu),
        Icons.Filled.Menu,
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.onSecondaryContainer,
        modifier,
        onClick,
    )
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
            .padding(vertical = 4.dp)
            .heightIn(min = ROW)
            .clip(cardShape())
            .background(p.surface)
            .carFocus()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(20.dp))
        }
        RowTexts(title, subtitle)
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
            .padding(vertical = 4.dp)
            .heightIn(min = ROW)
            .clip(cardShape())
            .background(p.surface)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = p.text, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(20.dp))
        }
        RowTexts(title, subtitle)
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
            .padding(vertical = 4.dp)
            .heightIn(min = ROW)
            .clip(cardShape())
            .background(p.surface)
            .carFocus()
            // toggleable, not clickable: the on / off state reaches TalkBack (the Switch below only draws it).
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title, subtitle, enabled)
        Spacer(Modifier.width(16.dp))
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

/** Title (24 sp, medium, two lines at most) and supporting text (22 sp, whole: never cut with « … »). */
@Composable
private fun RowScope.RowTexts(
    title: String,
    subtitle: String?,
    enabled: Boolean = true,
) {
    val p = CarColors.palette
    Column(Modifier.weight(1f)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = if (enabled) p.text else p.textDim,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = p.textDim)
    }
}

/**
 * A title and one choice among a few: a connected button group (Material 3 Expressive), separate buttons over
 * several lines when it does not fit (before: a row that scrolled sideways and hid the last choices).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = p.text)
        if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = p.textDim)
        FitGroup(options.size, Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup()) { i, connected ->
            val (value, label) = options[i]
            val on = value == selected
            val shapes = if (connected) connectedShapes(i, options.size) else connectedShapes(0, 1)
            ToggleButton(
                checked = on,
                onCheckedChange = { onSelect(value) },
                modifier =
                    Modifier
                        // 76 dp both ways: a short label (« 15 », « 1 Go ») made a button narrower than a target.
                        .heightIn(min = Car.target)
                        .widthIn(min = Car.target)
                        .carFocus(shapes.shape)
                        .semantics { role = Role.RadioButton },
                shapes = shapes,
                colors = choiceColors(),
            ) {
                if (on) {
                    Icon(Icons.Filled.Check, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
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
