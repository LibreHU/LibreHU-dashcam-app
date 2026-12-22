@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package org.librehu.dashcam.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Material 3 Expressive kit of the dashcam (beta = M3E, 21/12/2026). Every control is a material3 component at a
 * size of the m3.material.io specs (buttons and icon buttons M 56 dp, main actions L 96 dp, slider L), never a size
 * of our own; the theme grows every touch area to the car's 76 dp (LocalMinimumInteractiveComponentSize). Text uses
 * the type scale of the theme (body 24 sp, nothing under 20 sp), never a font size of its own.
 */

/** Google « Design for Driving » minimums: 76 dp touch areas (given by the theme), 16 dp between blocks. */
object Car {
    val target = 76.dp
    val gap = 16.dp
}

/** Material 3 Expressive button sizes M (56 dp) and L (96 dp), from the material3 tokens. */
internal val SIZE_M = ButtonDefaults.MediumContainerHeight
internal val SIZE_L = ButtonDefaults.LargeContainerHeight

/** Corners of the blocks: the theme's large shape (16 dp, M3E list items and cards). */
@Composable
fun cardShape(): Shape = MaterialTheme.shapes.large

/** Fully rounded (buttons, chips, bars). */
fun pillShape(): Shape = CircleShape

/** Visible focus for the steering wheel / panel keys: an accent ring around the focused control. */
@Composable
fun Modifier.carFocus(shape: Shape = cardShape()): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused || it.hasFocus }
        .then(if (focused) Modifier.border(3.dp, CarColors.palette.accent, shape) else Modifier)
}

/** Back: a standard icon button, M3E size M (56 dp, icon 24 dp), its shape morphing on press. */
@Composable
fun BackButton(
    onBack: () -> Unit,
    tint: Color = CarColors.palette.text,
) {
    IconButton(
        onClick = onBack,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.minimumInteractiveComponentSize().size(IconButtonDefaults.mediumContainerSize()).carFocus(CircleShape),
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(org.librehu.dashcam.R.string.back),
            tint = tint,
            modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
        )
    }
}

@Composable
fun PageHeader(
    title: String,
    onBack: (() -> Unit)?,
) {
    val p = CarColors.palette
    Row(Modifier.fillMaxWidth().heightIn(min = Car.target), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            BackButton(onBack)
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
    BigButton(
        stringResource(org.librehu.dashcam.R.string.menu),
        Icons.Filled.Menu,
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.onSecondaryContainer,
        modifier,
        size = SIZE_M,
        onClick = onClick,
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = CarColors.palette.accent, style = MaterialTheme.typography.labelLargeEmphasized, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

/** Colours of the rows: the page's surface, text and dimmed text of the palette. */
@Composable
private fun rowColors() =
    ListItemDefaults.segmentedColors(
        containerColor = CarColors.palette.surface,
        contentColor = CarColors.palette.text,
        supportingContentColor = CarColors.palette.textDim,
        leadingContentColor = CarColors.palette.text,
        trailingContentColor = CarColors.palette.textDim,
        selectedContainerColor = CarColors.palette.surface,
        selectedContentColor = CarColors.palette.text,
        selectedSupportingContentColor = CarColors.palette.textDim,
        selectedLeadingContentColor = CarColors.palette.text,
        selectedTrailingContentColor = CarColors.palette.textDim,
    )

/** Padding and gap of the rows (M3E list items on their own, 16 dp corners). */
private val ROW_PADDING = PaddingValues(horizontal = 24.dp, vertical = 12.dp)

/** A row that opens a page: M3E list item (clickable, corners morph on press), icon, title, subtitle, chevron. */
@Composable
fun LinkRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tint: Color = CarColors.palette.text,
    chevron: Boolean = true,
    onClick: () -> Unit,
) {
    ListItem(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 88.dp).carFocus(cardShape()),
        leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp)) } },
        trailingContent = if (chevron) ({ Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(32.dp)) }) else null,
        supportingContent = subtitle?.takeIf { it.isNotEmpty() }?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = rowColors(),
        contentPadding = ROW_PADDING,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** The same row as [LinkRow], for information only: a non-interactive M3E list item, no focus stop. */
@Composable
fun InfoRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
) {
    ListItem(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 88.dp),
        leadingContent = icon?.let { { Icon(it, contentDescription = null, modifier = Modifier.size(32.dp)) } },
        supportingContent = subtitle?.takeIf { it.isNotEmpty() }?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = rowColors(),
        contentPadding = ROW_PADDING,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A setting that switches on and off: the M3E list item that toggles (corners morph on press); the switch shows the
 * state, a screen reader hears a switch.
 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        checked = checked,
        onCheckedChange = onChange,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 88.dp).carFocus(cardShape()).semantics { role = Role.Switch },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        supportingContent = subtitle?.takeIf { it.isNotEmpty() }?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        verticalAlignment = Alignment.CenterVertically,
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        colors = rowColors(),
        contentPadding = ROW_PADDING,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** A block of a page: a Material surface on the page's surface colour with the large corners (16 dp). */
@Composable
fun CardBlock(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
    content: @Composable () -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = cardShape(), color = CarColors.palette.surface, contentColor = CarColors.palette.text) {
        Box(Modifier.padding(padding)) { content() }
    }
}

/**
 * A title and one choice: [Choices] in a block. Connected button group (M3E, size M) for 4 choices at most that fit
 * on one line, a drop-down list otherwise.
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    subtitle: String? = null,
    onSelect: (T) -> Unit,
) {
    val p = CarColors.palette
    CardBlock(Modifier.padding(vertical = 4.dp)) {
        Column {
            Text(title, style = MaterialTheme.typography.bodyLargeEmphasized, color = p.text)
            if (!subtitle.isNullOrEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = p.textDim)
            Spacer(Modifier.height(12.dp))
            Choices(options, selected, onSelect = onSelect)
        }
    }
}

/**
 * One choice among several: a M3E connected button group, size M, Material's own shapes (the chosen one turns round)
 * and ticked; more than 4 choices, or more than fit on one line: a drop-down list.
 */
@Composable
fun <T> Choices(
    options: List<Pair<T, String>>,
    selected: T?,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    val dropdown = @Composable { CarDropdown(options, selected, modifier.fillMaxWidth(), onSelect = onSelect) }
    if (options.size > 4) return dropdown()
    FitGroup(options.size, modifier.fillMaxWidth().selectableGroup(), fallback = dropdown) { i, _ ->
        val (value, label) = options[i]
        val on = value == selected
        val shapes = connectedShapes(i, options.size)
        ToggleButton(
            checked = on,
            onCheckedChange = { onSelect(value) },
            modifier = Modifier.heightIn(min = SIZE_M).carFocus(shapes.shape).semantics { role = Role.RadioButton },
            shapes = shapes,
            colors = choiceColors(),
            contentPadding = ButtonDefaults.contentPaddingFor(SIZE_M),
        ) {
            if (on) {
                Icon(Icons.Filled.Check, null, Modifier.size(ButtonDefaults.iconSizeFor(SIZE_M)))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * A choice among many: a M3E drop-down list. The field shows the value in use; the menu lists the choices with the
 * Expressive item shapes (MenuDefaults.itemShape) and ticks the chosen one; items at the car's touch height.
 */
@Composable
fun <T> CarDropdown(
    options: List<Pair<T, String>>,
    selected: T?,
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: (@Composable (T) -> Unit)? = null,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val shown = options.firstOrNull { it.first == selected }?.second.orEmpty()
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = modifier) {
        TextField(
            value = shown,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = label?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            leadingIcon = if (icon != null && selected != null) ({ icon(selected) }) else null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            colors = ExposedDropdownMenuDefaults.textFieldColors(),
            textStyle = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().carFocus(MaterialTheme.shapes.extraSmall),
        )
        ExposedDropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MenuDefaults.standaloneGroupShape,
            containerColor = MenuDefaults.groupStandardContainerColor,
        ) {
            options.forEachIndexed { i, (v, text) ->
                SelectableDropdownMenuItem(
                    selected = v == selected,
                    onClick = {
                        onSelect(v)
                        open = false
                    },
                    text = { Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    shapes = MenuDefaults.itemShape(i, options.size),
                    leadingIcon = icon?.let { { it(v) } },
                    selectedLeadingIcon = { Icon(Icons.Filled.Check, contentDescription = null) },
                    modifier = Modifier.heightIn(min = Car.target),
                )
            }
        }
    }
}

/**
 * Big action (record, protect, reset): a filled M3E button, size L (96 dp, icon 32 dp, Material's shapes and padding
 * for that size) or [size] M; its shape morphs on press.
 */
@Composable
fun BigButton(
    label: String,
    icon: ImageVector,
    container: Color,
    content: Color = Color.White,
    modifier: Modifier = Modifier,
    size: Dp = SIZE_L,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(size),
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = ButtonDefaults.contentPaddingFor(size),
        modifier = modifier.heightIn(min = size).carFocus(pillShape()),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(size)))
        Spacer(Modifier.width(12.dp))
        val style = ButtonDefaults.textStyleFor(size)
        // Smaller, then on two lines, rather than cut on a phone with a large font (a single word stays on one line).
        Text(label, style = style, maxLines = if (' ' in label) 2 else 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = style.fontSize))
    }
}

/** Message centred in a block, with an optional big action button below it (empty states, permission). */
@Composable
fun MessageCard(
    text: String,
    action: String? = null,
    actionIcon: ImageVector? = null,
    modifier: Modifier = Modifier,
    onAction: () -> Unit = {},
) {
    val p = CarColors.palette
    CardBlock(modifier, padding = PaddingValues(24.dp)) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            Text(text, color = p.textDim, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            if (action != null && actionIcon != null) BigButton(action, actionIcon, p.accent, p.onAccent, onClick = onAction)
        }
    }
}

/** Small round status dot: a Material badge. */
@Composable
fun Dot(
    color: Color,
    size: Dp = 16.dp,
) {
    Badge(Modifier.size(size), containerColor = color)
}

/**
 * Material 3 Expressive slider, size L (m3.material.io Sliders > Specs: track 56 dp with 16 dp corners, handle
 * 68 x 4 dp); with an [icon] inside the track (24 dp), moved past the handle when the active track is too short.
 */
@Composable
fun CarSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = SliderDefaults.colors()
    val painter = icon?.let { rememberVectorPainter(it) }
    val onActive = MaterialTheme.colorScheme.onPrimary
    val onInactive = MaterialTheme.colorScheme.onSecondaryContainer
    val state = remember(valueRange) { SliderState(value, 0, valueRange) }
    // The value comes from the caller (the position played, or the one being dragged).
    SideEffect { if (state.value != value) state.value = value }
    Slider(
        state = state,
        onValueChange = {
            state.value = it
            onValueChange(it)
        },
        modifier = modifier,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
        interactionSource = interaction,
        thumb = { SliderDefaults.Thumb(interaction, colors = colors, thumbSize = DpSize(4.dp, 68.dp)) },
        track = { st ->
            SliderDefaults.Track(
                st,
                trackCornerSize = 16.dp,
                colors = colors,
                modifier =
                    Modifier.height(56.dp).drawWithContent {
                        drawContent()
                        if (painter == null) return@drawWithContent
                        val iconPx = 24.dp.toPx()
                        val pad = 16.dp.toPx()
                        val active = size.width * state.coercedValueAsFraction
                        val inActive = active >= iconPx + pad * 2
                        val left = if (inActive) pad else active + pad
                        if (left + iconPx <= size.width) {
                            translate(left, (size.height - iconPx) / 2) {
                                with(painter) { draw(Size(iconPx, iconPx), colorFilter = ColorFilter.tint(if (inActive) onActive else onInactive)) }
                            }
                        }
                    },
            )
        },
    )
}

@Composable
fun RowScope.Fill() = Spacer(Modifier.weight(1f))
