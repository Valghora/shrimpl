package com.example.app.ui.design

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.offset

/** The title over a group of settings: a decorative icon and the words, heard as a heading. */
@Composable
fun SectionTitle(title: String, icon: ImageVector) {
    Row(
        Modifier.padding(start = Sizes.titleInset, top = Sizes.sectionTop, bottom = Sizes.sectionBottom),
        horizontalArrangement = Arrangement.spacedBy(Sizes.sectionIconGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(Sizes.icon))
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics { heading() })
    }
}

/** The width of the control at the end of each item of a group, in px. */
private val LocalControlWidths = staticCompositionLocalOf<SnapshotStateMap<Any, Int>?> { null }

/** The [SettingItem]s of one group, whose texts all wrap [Sizes.textToControl] before the widest control among them. */
@Composable
fun SettingGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val widths = remember { mutableStateMapOf<Any, Int>() }
    CompositionLocalProvider(LocalControlWidths provides widths) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(Sizes.itemGap)) { content() }
    }
}

/**
 * Item [index] of a [SettingGroup] of [count]: [title] over [summary] and [error], [trailing] at its end. [container] is one
 * tone over what the group sits on.
 */
@Composable
fun SettingItem(
    title: String,
    index: Int,
    count: Int,
    summary: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    role: Role? = null,
    onClick: (() -> Unit)? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    trailing: (@Composable () -> Unit)? = null,
) {
    val widths = LocalControlWidths.current
    val key = remember { Any() }
    DisposableEffect(widths) { onDispose { widths?.remove(key) } }
    // The row itself keeps the text clear of this item's own control. Read while measuring, so a control that changes its
    // width moves the texts without recomposing them.
    val beforeWidest = Modifier.layout { measurable, constraints ->
        val widest = widths?.values?.maxOrNull() ?: 0
        val end = when {
            trailing != null -> (widest - (widths?.get(key) ?: 0)).coerceAtLeast(0)
            widest > 0 -> widest + Sizes.textToControl.roundToPx()
            else -> 0
        }
        val text = measurable.measure(constraints.offset(horizontal = -end))
        layout((text.width + end).coerceIn(constraints.minWidth, constraints.maxWidth), text.height) { text.placeRelative(0, 0) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DesignShapes.inGroup(index, count))
            .background(container)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = role, onClick = onClick) else Modifier)
            .heightIn(min = Sizes.setting)
            .padding(horizontal = Sizes.settingSide, vertical = Sizes.settingVertical)
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
        horizontalArrangement = Arrangement.spacedBy(Sizes.textToControl),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).then(beforeWidest), verticalArrangement = Arrangement.spacedBy(Sizes.titleToSummary)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (error != null) Text(error, style = MaterialTheme.typography.bodyMedium, color = Status.ERROR.onSurface)
        }
        if (trailing != null) Box(Modifier.onSizeChanged { widths?.set(key, it.width) }) { trailing() }
    }
}

/** Two to five [OptionCard]s, of which the user picks one: apart from each other, not joined as a [SettingGroup]'s items are. */
@Composable
fun OptionGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.space8)) { content() }
}

/**
 * One option of an [OptionGroup]: [icon], [title] and what it does, with a check while [selected]. [container] is one tone over
 * what the group sits on.
 *
 * Invariant: the corners are the same all around, selected or not.
 */
@Composable
fun OptionCard(
    title: String,
    icon: ImageVector,
    check: ImageVector,
    selected: Boolean,
    onSelect: () -> Unit,
    summary: String? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(DesignShapes.Item)
            .background(if (selected) scheme.primaryContainer else container)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = Sizes.setting)
            .padding(horizontal = Sizes.settingSide, vertical = Sizes.settingVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) scheme.onPrimaryContainer else scheme.primary)
        Column(
            Modifier.weight(1f).padding(start = Sizes.iconToText, end = Sizes.textToControl),
            verticalArrangement = Arrangement.spacedBy(Sizes.titleToSummary),
        ) {
            val name = MaterialTheme.typography.titleMedium
            Text(
                title,
                style = if (selected) name.copy(fontWeight = FontWeight.Bold) else name,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            )
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
            }
        }
        // The check's place is kept, so selecting a card doesn't wrap its text anew.
        Box(Modifier.size(Sizes.icon)) { if (selected) Icon(check, contentDescription = null, tint = scheme.onPrimaryContainer) }
    }
}

/** The one button a list is about: an icon and what it does. [secondary] for another that floats over it. */
@Composable
fun MainButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, secondary: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = Sizes.mainButton),
        shape = DesignShapes.Pill,
        contentPadding = PaddingValues(start = Sizes.mainButtonStart, end = Sizes.mainButtonEnd),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = Sizes.mainButtonShadow),
        colors = if (secondary) ButtonDefaults.buttonColors(scheme.secondaryContainer, scheme.onSecondaryContainer) else ButtonDefaults.buttonColors(),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(Sizes.smallIcon))
        Spacer(Modifier.width(Space.space8))
        Text(text)
    }
}

/**
 * The one that carries on, on a page (Save, Create): as tall as a sheet's, with an icon, and floating. It fades in and out with the
 * [buttonFade] under it, both by one [actionFading].
 */
@Composable
fun ActionButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) = Button(
    onClick = onClick,
    modifier = modifier.heightIn(min = Sizes.actionButton),
    shape = DesignShapes.Pill,
    contentPadding = PaddingValues(start = Sizes.mainButtonStart, end = Sizes.actionButtonEnd),
    elevation = ButtonDefaults.buttonElevation(defaultElevation = Sizes.mainButtonShadow),
) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(Sizes.smallIcon))
    Spacer(Modifier.width(Space.space8))
    Text(text)
}

/** How a page's action buttons and their fade come and go: Material's default for fades, at a third of its speed. */
val actionFading = spring<Float>(stiffness = 178f)

/** An icon-only button: [label] names the action to screen readers and in the tooltip, which [tooltip] can add a shortcut to. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TooltipIconButton(label: String, icon: ImageVector, onClick: () -> Unit, tooltip: String = label, inTopBar: Boolean = false) {
    val position = if (inTopBar) TooltipAnchorPosition.Below else TooltipAnchorPosition.Above
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(position),
        tooltip = { PlainTooltip { Text(tooltip) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick = onClick) { Icon(icon, contentDescription = label) }
    }
}

/** What fades out under floating buttons: clear [fade] above them ([Sizes.mainButtonFade] for a list's main button), solid [color] from [Sizes.buttonMargin] below their upper edge. */
fun Modifier.buttonFade(color: Color, fade: Dp = Sizes.buttonFade): Modifier = drawBehind {
    val end = (fade + Sizes.buttonMargin).toPx()
    drawRect(Brush.verticalGradient(0f to color.copy(alpha = 0f), 0.7f to color.copy(alpha = 0.94f), 1f to color, endY = end))
}

/**
 * The card of a notice and of a message (the skill's references/components.md, "Notices and messages"). One button sits
 * beside a text of at most two lines; one button of a longer text, and two of any, sit in a row under it, which stacks
 * where it doesn't fit. [buttons] go from Dismiss to the one that acts. The label of the last ends where the corner
 * begins to curve.
 */
@Composable
fun StatusCard(
    status: Status,
    icon: ImageVector,
    iconLabel: String?,
    text: String,
    buttons: List<Pair<String, () -> Unit>>,
    twoPanes: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyMedium
    val labelLine = MaterialTheme.typography.labelLarge.lineHeight
    val measurer = rememberTextMeasurer()
    Layout(
        contents = listOf(
            { Icon(icon, iconLabel, Modifier.size(Sizes.icon), status.onCard) },
            { Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, scheme.onSurface, style = style) },
            {
                buttons.forEach { (label, onClick) -> TextButton(onClick) { Text(label) } }
            },
            { Box(Modifier.background(scheme.surfaceContainerHighest, DesignShapes.Pill)) },
            { Box(Modifier.background(scheme.surfaceContainerHighest, DesignShapes.Card)) },
        ),
        modifier = modifier.fillMaxWidth(),
    ) { (iconSlot, textSlot, buttonSlot, pill, card), constraints ->
        val width = constraints.maxWidth
        val side = Sizes.cardSide.roundToPx()
        val gap = Sizes.cardGap.roundToPx()
        val vertical = Sizes.cardVertical.roundToPx()
        val placedIcon = iconSlot.single().measure(Constraints())
        val textStart = side + placedIcon.width + gap
        val end = width - Sizes.cardButtonsEnd.roundToPx()
        val placed = buttonSlot.map { it.measure(Constraints(maxWidth = (end - side).coerceAtLeast(0))) }
        val buttonHeight = placed.maxOfOrNull { it.height } ?: 0
        val beside = ((placed.firstOrNull()?.let { end - it.width - gap } ?: (width - side)) - textStart).coerceAtLeast(0)
        val lines = if (placed.size > 1) Int.MAX_VALUE else measurer.measure(text, style, constraints = Constraints(maxWidth = beside)).lineCount
        if (lines <= MAX_LINES_BESIDE) {
            val words = textSlot.single().measure(Constraints(maxWidth = beside))
            val height = maxOf(Sizes.card.roundToPx(), words.height + vertical * 2, buttonHeight + Space.space4.roundToPx() * 2)
            layout(width, height) {
                (if (lines == 1) pill else card).single().measure(Constraints.fixed(width, height)).place(0, 0)
                placedIcon.placeRelative(side, (height - placedIcon.height) / 2)
                words.placeRelative(textStart, (height - words.height) / 2)
                placed.forEach { it.placeRelative(end - it.width, (height - it.height) / 2) }
            }
        } else {
            val words = textSlot.single().measure(Constraints(maxWidth = (width - side - textStart).coerceAtLeast(0)))
            val textTop = vertical + Sizes.cardTextTop.roundToPx()
            val textBottom = textTop + words.height
            val between = (if (twoPanes) Sizes.cardButtonGapTwoPanes else Sizes.cardButtonGap).roundToPx()
            val stacked = placed.sumOf { it.width } + between * (placed.size - 1) > end - side
            val rows = if (placed.isEmpty()) emptyList() else if (stacked) placed.reversed().map(::listOf) else listOf(placed)
            // The space is measured from the label, which sits in the middle of the button's touch area.
            val labelInset = (buttonHeight - labelLine.roundToPx()) / 2
            val buttonsTop = textBottom + vertical - labelInset
            val height = if (rows.isEmpty()) textBottom + textTop else buttonsTop + buttonHeight * rows.size - labelInset + vertical
            layout(width, height) {
                card.single().measure(Constraints.fixed(width, height)).place(0, 0)
                placedIcon.placeRelative(side, textTop + (style.lineHeight.roundToPx() - placedIcon.height) / 2 + Sizes.cardIconDrop.roundToPx())
                words.placeRelative(textStart, textTop)
                rows.forEachIndexed { row, inRow ->
                    var x = end
                    inRow.reversed().forEach { button ->
                        button.placeRelative(x - button.width, buttonsTop + buttonHeight * row)
                        x -= button.width + between
                    }
                }
            }
        }
    }
}

/** The most lines a text takes beside its button; a longer one would make a tall, narrow column. */
private const val MAX_LINES_BESIDE = 2

/** Material's dimming of what can't be used. */
const val DISABLED_ALPHA = 0.38f
