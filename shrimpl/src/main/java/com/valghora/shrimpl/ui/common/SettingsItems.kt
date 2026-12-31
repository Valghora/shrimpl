package com.valghora.shrimpl.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.util.lerp
import androidx.compose.ui.window.DialogProperties
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.theme.AppShapes

// Settings pages in the style of grouped Material 3 Expressive settings: a section title, then the
// items as tonal surfaces a small gap apart, the value or control at the end. A group is rounded on
// the outside and tight where its items meet.

/** The gap between items in a group. */
internal val ITEM_GAP = 3.dp

/** Between the rows of a list the user adds to, takes from or puts in order, which aren't a group: each has [AppShapes.Item] on all its corners. */
internal val LIST_GAP = 4.dp

/** The gap between options to pick one of, which stand apart (docs/DESIGN.md, "Where the user picks one of a few"). */
internal val OPTION_GAP = 8.dp

/**
 * A section's wrap line (R3.3): its items report the width of what they show at their end, and every
 * item's text wraps [TEXT_GAP] before the widest of them, so descriptions keep clear of values and
 * switches and the section's text has one right edge. Measured, not fixed: a longer value or a larger
 * font moves the line.
 */
private class WrapLine {
    private val widths = mutableStateMapOf<Any, Int>()

    /** The widest trailing element in the section, in px. */
    val widest: Int get() = widths.values.maxOrNull() ?: 0

    fun report(item: Any, width: Int) {
        if (widths[item] != width) widths[item] = width
    }

    fun forget(item: Any) {
        widths.remove(item)
    }
}

private val LocalWrapLine = staticCompositionLocalOf<WrapLine?> { null }

/** The space between an item's text and the widest trailing element of its section. */
private val TEXT_GAP = 24.dp

/** The color of a group's items, where the group gives one. */
private val LocalItemContainer = compositionLocalOf<Color?> { null }

/** Whether an item sits in a [SettingsSection], which shapes it by its place in the group. */
val LocalInGroup = staticCompositionLocalOf { false }

/**
 * A titled group of items (docs/SHRIMPL_SPEC.md R3.3). Each visible item is shaped by its place: the
 * first rounded at the top, the last at the bottom, the ones between with small corners, and a lone
 * item rounded all round. Items that come and go (Shevery access, say) are counted as they are.
 * The [icon] before the title is decorative: a screen reader hears the title alone, as a heading. [notices]: what the section has
 * to say, between its title and its items, each with [NOTICE_MARGIN] under it (R1.7).
 */
@Composable
fun SettingsSection(title: String, @DrawableRes icon: Int, modifier: Modifier = Modifier, notices: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth()) {
        SectionTitle(title, icon)
        notices()
        SettingsGroup(content = content)
    }
}

/** The title of a [SettingsSection], and of what stands among those without being items: a decorative [icon] and [title], a heading. */
@Composable
fun SectionTitle(title: String, @DrawableRes icon: Int) = Row(
    Modifier.padding(start = 4.dp, top = 24.dp, bottom = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.asHeading())
}

/**
 * A [SettingsSection]'s items without a title over them, for a page or dialog whose own title says what they are. [container] is the items' color, a
 * dialog's one tone over its own.
 */
@Composable
fun SettingsGroup(modifier: Modifier = Modifier, container: Color = MaterialTheme.colorScheme.surfaceContainer, content: @Composable () -> Unit) {
    val wrapLine = remember { WrapLine() }
    Layout(
        content = { CompositionLocalProvider(LocalInGroup provides true, LocalWrapLine provides wrapLine, LocalItemContainer provides container, content = content) },
        modifier = modifier,
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        // Dialogs and popups an item opens leave empty nodes; they take no place in the group.
        val count = placeables.count { it.height > 0 }
        val gap = ITEM_GAP.roundToPx()
        val height = placeables.sumOf { it.height } + gap * (count - 1).coerceAtLeast(0)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeables.maxOfOrNull { it.width } ?: 0
        layout(width, height) {
            var y = 0
            var index = 0 // among the items that take place
            placeables.forEach { placeable ->
                if (placeable.height == 0) {
                    placeable.place(0, y)
                } else {
                    val position = index++
                    placeable.placeWithLayer(0, y) {
                        shape = groupShape(position, count)
                        clip = true
                    }
                    y += placeable.height + gap
                }
            }
        }
    }
}

/** The shape of item [index] of [count] in a group; one of four, made once, as layout asks on every pass. */
internal fun groupShape(index: Int, count: Int): Shape = when {
    count == 1 -> SINGLE_SHAPE
    index == 0 -> FIRST_SHAPE
    index == count - 1 -> LAST_SHAPE
    else -> MIDDLE_SHAPE
}

private fun itemShape(top: Boolean, bottom: Boolean): Shape {
    val topRadius = if (top) AppShapes.ItemRadius else AppShapes.ItemInnerRadius
    val bottomRadius = if (bottom) AppShapes.ItemRadius else AppShapes.ItemInnerRadius
    return RoundedCornerShape(topStart = topRadius, topEnd = topRadius, bottomStart = bottomRadius, bottomEnd = bottomRadius)
}

private val SINGLE_SHAPE = itemShape(top = true, bottom = true)
private val FIRST_SHAPE = itemShape(top = true, bottom = false)
private val MIDDLE_SHAPE = itemShape(top = false, bottom = false)
private val LAST_SHAPE = itemShape(top = false, bottom = true)

/**
 * One item: [title], an optional [summary] (and an error or hint below it), and [trailing] at the end.
 * Clickable when [onClick] is set; dimmed when not [enabled]. [summaryColor] colors the summary, for a
 * status (R14.3). [container]: the item's own color, one tone over what it sits on (the design
 * standard, color.md, "Surfaces"). Its height eases when it is greyed out or no longer is ([easesAsEnabled]). [button]: a [StatusButton] at the
 * end in place of [trailing], or in a line of its own under the text when it takes more than half the item's width (docs/DESIGN.md).
 */
@Composable
fun SettingsItem(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryColor: Color? = null,
    /** A second line under [summary] in the usual summary color, whatever [summaryColor] is. */
    detail: String? = null,
    error: String? = null,
    errorColor: Color = Tone.ERROR.text,
    hint: String? = null,
    enabled: Boolean = true,
    role: Role? = null,
    onClick: (() -> Unit)? = null,
    container: Color = LocalItemContainer.current ?: MaterialTheme.colorScheme.surfaceContainer,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    button: (@Composable () -> Unit)? = null,
) {
    val wrapLine = LocalWrapLine.current
    val key = remember { Any() }
    var ownTrailing by remember { mutableIntStateOf(0) }
    if (wrapLine != null) {
        DisposableEffect(wrapLine, key) { onDispose { wrapLine.forget(key) } }
    }
    val hasTrailing = trailing != null
    Row(
        modifier
            .fillMaxWidth()
            // Inside a SettingsSection, the section clips each item to its place in the group.
            .then(if (LocalInGroup.current) Modifier else Modifier.clip(AppShapes.Item))
            .background(container)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = role, onClick = onClick) else Modifier)
            .easesAsEnabled(enabled)
            .heightIn(min = 72.dp)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        leading?.invoke()
        // The text wraps TEXT_GAP before the section's widest trailing element (its own trailing element
        // already takes its own width); outside a section, TEXT_GAP before its own. The widths are read
        // while measuring, so a trailing element that changes width moves the text without recomposing.
        val textColumn = Modifier.weight(1f).layout { measurable, constraints ->
            val widest = wrapLine?.widest ?: ownTrailing
            val end = when {
                // The row already keeps ROW_GAP between the text and the item's own trailing element.
                hasTrailing -> (widest - ownTrailing).coerceAtLeast(0) + (TEXT_GAP - ROW_GAP).roundToPx()
                widest > 0 -> widest + TEXT_GAP.roundToPx()
                else -> 0
            }
            val placeable = measurable.measure(constraints.offset(horizontal = -end))
            layout((placeable.width + end).coerceIn(constraints.minWidth, constraints.maxWidth), placeable.height) {
                placeable.place(0, 0)
            }
        }
        val texts = @Composable { modifier: Modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                summary?.takeIf(String::isNotEmpty)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = summaryColor ?: MaterialTheme.colorScheme.onSurfaceVariant)
                }
                detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                when {
                    error != null -> Text(error, style = MaterialTheme.typography.bodyMedium, color = errorColor)
                    hint != null -> Text(
                        stringResource(R.string.hint_discovered, hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
        if (button != null) return@Row TextAndButton(texts, button, wrapLine, key)
        texts(textColumn)
        trailing?.let {
            Box(
                Modifier.onSizeChanged { size ->
                    ownTrailing = size.width
                    wrapLine?.report(key, size.width)
                },
            ) { it() }
        }
    }
}

/**
 * An item's [texts] and the [button] after them, beside them or under them ([SettingsItem]). A button beside the text counts for where the texts of the
 * section wrap.
 */
@Composable
private fun RowScope.TextAndButton(texts: @Composable (Modifier) -> Unit, button: @Composable () -> Unit, wrapLine: WrapLine?, key: Any) {
    var beside by remember { mutableIntStateOf(0) }
    Layout(contents = listOf({ texts(Modifier) }, button), modifier = Modifier.weight(1f)) { (text, buttons), constraints ->
        val width = constraints.maxWidth
        val end = buttons.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val under = end.width > width / 2
        beside = if (under) 0 else end.width
        val room = if (under) 0 else maxOf(wrapLine?.widest ?: 0, end.width) + TEXT_GAP.roundToPx()
        val start = text.first().measure(Constraints(maxWidth = (width - room).coerceAtLeast(0)))
        val height = if (under) start.height + BUTTON_UNDER.roundToPx() + end.height else maxOf(start.height, end.height)
        layout(width, height) {
            start.placeRelative(0, if (under) 0 else (height - start.height) / 2)
            end.placeRelative(width - end.width, if (under) height - end.height else (height - end.height) / 2)
        }
    }
    if (wrapLine != null) LaunchedEffect(wrapLine, beside) { wrapLine.report(key, beside) }
}

/** Between an item's text and a button that is under it. */
private val BUTTON_UNDER = 12.dp

/**
 * Eases an item from the height it has to its new one as [enabled] turns (docs/SHRIMPL_SPEC.md R3.3), since a greyed-out
 * item says what it needs in place of its value. Its height changes at once for everything else: text that wraps anew as
 * the window is resized would lag behind it.
 */
@Composable
private fun Modifier.easesAsEnabled(enabled: Boolean): Modifier {
    val shown = remember { ShownHeight() }
    val from = remember(enabled) { shown.px }
    // Nothing to ease from the first time it shows.
    val progress = remember(enabled) { Animatable(if (from == null) 1f else 0f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(progress) { progress.animateTo(1f, spec) }
    return clipToBounds().layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = from?.let { lerp(it, placeable.height, progress.value) } ?: placeable.height
        shown.px = height
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
}

/** The height an item was last measured with, which nothing waits to hear of; null before the first time. */
private class ShownHeight {
    var px: Int? = null
}

/** The space between an item's leading icon, text and trailing element. */
private val ROW_GAP = 16.dp

/**
 * The switch's colors: Material's, except the check takes the track's color. Material draws it in
 * onPrimaryContainer, which the monochrome wallpaper theme makes black on the near-black thumb; the
 * track and thumb are a pair every scheme keeps apart (R1.6, accessibility skill).
 */
@Composable
internal fun settingsSwitchColors(): SwitchColors =
    SwitchDefaults.colors(checkedIconColor = MaterialTheme.colorScheme.primary)

/** An on/off item; the switch shows a check or a cross, as in the system settings. */
@Composable
fun SwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    hint: String? = null,
    enabled: Boolean = true,
) {
    SettingsItem(
        title = title,
        // The row is the switch for accessibility services: they announce its on or off state.
        modifier = Modifier.semantics { toggleableState = ToggleableState(checked) },
        summary = summary,
        hint = hint,
        enabled = enabled,
        role = Role.Switch,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                colors = settingsSwitchColors(),
                thumbContent = {
                    Icon(
                        if (checked) Symbols.Check else Symbols.Close,
                        contentDescription = null,
                        modifier = Modifier.size(SwitchDefaults.IconSize),
                    )
                },
            )
        },
    )
}

/** An item whose value is picked from a menu: the current label and a down arrow at the end. */
@Composable
fun <T> DropdownItem(
    title: String,
    value: T,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsItem(
        title = title,
        summary = summary,
        enabled = enabled,
        role = Role.DropdownList,
        onClick = { open = true },
        trailing = {
            Box {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        options.firstOrNull { it.first == value }?.second.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    Icon(Symbols.KeyboardArrowDown, contentDescription = null)
                }
                AppMenu(expanded = open, onDismissRequest = { open = false }) {
                    options.forEach { (option, label) ->
                        AppMenuItem(
                            text = { Text(label) },
                            onClick = {
                                open = false
                                onSelect(option)
                            },
                            trailingIcon = if (option == value) ({ Icon(Symbols.Check, contentDescription = null) }) else null,
                        )
                    }
                }
            }
        },
    )
}

/** An item that opens another page or a dialog: a chevron at the end, and a decorative [icon], if any, before the title. */
@Composable
fun NavigationItem(
    title: String,
    onClick: () -> Unit,
    summary: String? = null,
    detail: String? = null,
    error: String? = null,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    SettingsItem(
        title = title,
        summary = summary,
        detail = detail,
        error = error,
        enabled = enabled,
        onClick = onClick,
        leading = icon?.let { { Icon(painterResource(it), contentDescription = null, tint = MaterialTheme.colorScheme.primary) } },
        trailing = { Chevron() },
    )
}

/** Marks an item that opens a page or a dialog. Decorative. */
@Composable
fun Chevron() = Icon(Symbols.KeyboardArrowRight, contentDescription = null)

/** A text value shown as the summary; selecting it opens the dialog that edits it. */
@Composable
fun TextValueItem(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String? = null,
    hint: String? = null,
    placeholder: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    SettingsItem(
        title = title,
        summary = value.ifEmpty { placeholder.orEmpty() },
        error = error,
        hint = hint,
        onClick = { editing = true },
        trailing = { Chevron() },
    )
    if (editing) {
        TextDialog(title, value, placeholder, keyboardType, onDone = {
            editing = false
            onValueChange(it)
        }, onDismiss = { editing = false })
    }
}

/** A dialog with one text field; [onDone] gets the text as typed, by Okay or Enter. */
@Composable
fun TextDialog(
    title: String,
    initial: String,
    placeholder: String?,
    keyboardType: KeyboardType,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    SettingDialog(title, onOkay = { onDone(text) }, onDismiss = onDismiss) {
        DialogField(title, text, { text = it }, keyboardType, placeholder = placeholder, onOkay = { onDone(text) })
    }
}

/**
 * A field of a dialog, where Enter and the on-screen keyboard's action key are Okay, as in the last or only one, or without
 * [onOkay] go on to the next field.
 */
@Composable
internal fun DialogField(
    label: String,
    text: String,
    onType: (String) -> Unit,
    keyboardType: KeyboardType,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    onOkay: (() -> Unit)?,
) {
    val focus = LocalFocusManager.current
    val onEnter: () -> Unit = onOkay ?: { focus.moveFocus(FocusDirection.Next) }
    AppTextField(
        value = text,
        onValueChange = onType,
        label = label,
        placeholder = placeholder,
        inDialog = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = if (onOkay != null) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { onEnter() }, onNext = { onEnter() }),
        modifier = modifier.onEnter(onEnter),
    )
}

/** The dialog that edits a setting's text (docs/SHRIMPL_SPEC.md R3.3): a [WideDialog] with Cancel and Okay, which is off unless it [canOkay]. */
@Composable
fun SettingDialog(title: String, onOkay: () -> Unit, onDismiss: () -> Unit, canOkay: Boolean = true, content: @Composable () -> Unit) = WideDialog(
    title,
    onDismiss,
    confirmButton = { TextButton(onClick = onOkay, enabled = canOkay) { Text(stringResource(R.string.action_ok)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    content = content,
)

/**
 * A setting's dialog (docs/SHRIMPL_SPEC.md R3.3): [content] under [title]. Each is Material's widest, or the window's
 * width less a margin, whatever it holds, and its content scrolls where the window is short. One that holds a [list] has the
 * size of a popup where those show ([showsPopups]).
 */
@Composable
fun WideDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    list: Boolean = false,
    content: @Composable () -> Unit,
) {
    val size = if (list && showsPopups()) {
        Modifier.padding(vertical = POPUP_MARGIN).width(minOf(POPUP_WIDTH, windowWidth() - POPUP_MARGIN * 2)).heightIn(max = POPUP_MAX_HEIGHT)
    } else {
        Modifier.width(minOf(DIALOG_WIDTH, windowWidth() - DIALOG_MARGIN * 2))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = size,
        title = { Text(title) },
        text = { DialogBody(Modifier.fillMaxWidth()) { content() } },
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        // The platform's own width would be narrower than this one on some windows.
        properties = DialogProperties(usePlatformDefaultWidth = false),
    )
}

/** Material's widest dialog, and the least space it leaves at the window's sides (docs/WINDOW_SIZES.md). */
private val DIALOG_WIDTH = 560.dp
private val DIALOG_MARGIN = 24.dp

/** A filled circle in [color], outlined so light colors show on light surfaces. */
@Composable
fun ColorSwatch(color: Color?, modifier: Modifier = Modifier, size: Int = 32) {
    Box(
        modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color ?: MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

internal const val DISABLED_ALPHA = 0.38f

/**
 * A row's status button (R6.2, R14.3): as wide as the widest of [labels], whichever it shows, so it never
 * changes size between states; [label] in the middle, or a spinner while [busy], when it is disabled and
 * reads as [busyDescription] to screen readers. One that isn't [enabled] is dimmed by its row.
 */
@Composable
fun StatusButton(
    label: String,
    labels: List<String>,
    busy: Boolean,
    busyDescription: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        shape = AppShapes.Control,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = container,
            disabledContentColor = content,
        ),
        modifier = if (busy) Modifier.semantics { contentDescription = busyDescription } else Modifier,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Every label and the spinner, laid out but unseen, give the button its widest size in any
            // language and text size, so switching between them never resizes it.
            labels.forEach { Text(it, Modifier.alpha(0f).clearAndSetSemantics {}) }
            Spacer(Modifier.size(SPINNER_SIZE))
            if (busy) {
                CircularProgressIndicator(Modifier.size(SPINNER_SIZE), color = content, strokeWidth = 2.dp)
            } else {
                Text(label)
            }
        }
    }
}

private val SPINNER_SIZE = 18.dp
