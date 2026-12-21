package com.valghora.shrimpl.ui.form

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.HexColor
import com.valghora.shrimpl.core.Hsv
import com.valghora.shrimpl.core.Spectrum
import com.valghora.shrimpl.core.Swatches
import com.valghora.shrimpl.ui.common.AppTextField
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlin.math.roundToInt

/** The color dialog's tabs, in order (R3.3). */
private enum class ColorTab(val label: Int) {
    SPECTRUM(R.string.color_tab_hues),
    SWATCHES(R.string.color_tab_grid),
    SLIDERS(R.string.color_tab_slider),
}

/**
 * The color dialog (docs/SHRIMPL_SPEC.md R3.3): Hues, Grid and Slider under a connected
 * button group, then the current and new colors, the hex field, and a reset button that sets [reset]
 * (the site's color; empty for the automatic choice [emptyLabel] names). All three tabs edit one
 * color, which the hex field shows. [onDone] gets the field's text, an empty or invalid one included:
 * the form checks it.
 */
@Composable
internal fun ColorDialog(
    title: String,
    initial: String,
    reset: String,
    emptyLabel: String?,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { ColorPicker(initial, text, reset, emptyLabel) { text = it } },
        confirmButton = { TextButton(onClick = { onDone(text.trim()) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * The color dialog's body (R3.3): the tabs, the chosen tab's picker, and the comparison, hex field
 * and reset row. [text] is the hex field's value, which every picker sets through [onText]. Apart
 * from the dialog so it can be tested where a text field can take focus.
 */
@Composable
internal fun ColorPicker(initial: String, text: String, reset: String, emptyLabel: String?, onText: (String) -> Unit) {
    // Hue and saturation are kept apart from the text, so a gray or black keeps the hue it was
    // reached from and moving brightness back up returns to it.
    val start = parse(text) ?: parse(reset) ?: Hsv(0f, 0f, DEFAULT_GRAY)
    var hue by rememberSaveable { mutableFloatStateOf(start.hue) }
    var saturation by rememberSaveable { mutableFloatStateOf(start.saturation) }
    var brightness by rememberSaveable { mutableFloatStateOf(start.brightness) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val color = Hsv(hue, saturation, brightness)
    fun pick(picked: Hsv) {
        hue = picked.hue
        saturation = picked.saturation
        brightness = picked.brightness
        onText(picked.toHex())
    }
    fun type(typed: String) {
        onText(typed)
        parse(typed)?.let { found ->
            if (found.saturation > 0f && found.brightness > 0f) hue = found.hue
            if (found.brightness > 0f) saturation = found.saturation
            brightness = found.brightness
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TabGroup(ColorTab.entries[tab]) { tab = it.ordinal }
        // Every tab's picker fills the same area, so switching tabs doesn't resize the dialog.
        val area = Modifier.fillMaxWidth().aspectRatio(PICKER_RATIO).clip(RoundedCornerShape(PICKER_CORNER))
        when (ColorTab.entries[tab]) {
            ColorTab.SPECTRUM -> SpectrumPicker(color, ::pick, area)
            ColorTab.SWATCHES -> SwatchPicker(HexColor.normalize(text), ::pick, area)
            ColorTab.SLIDERS -> SliderPicker(color, ::pick)
        }
        ColorRow(text, reset, emptyLabel, ::type)
    }
}

/** [text] as a color, when it is one in any form the field takes ("abc", "#AABBCC"). */
private fun parse(text: String): Hsv? = HexColor.normalize(text)?.let(Hsv::of)

private fun swatchColor(hex: String?): Color? = hex?.let(HexColor::normalize)?.let { Color(it.toColorInt()) }

/**
 * The tabs as a connected button group (Material 3's successor to segmented buttons): one choice,
 * each button at least 48 dp tall and read as a radio button.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabGroup(selected: ColorTab, onSelect: (ColorTab) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        ColorTab.entries.forEach { tab ->
            ToggleButton(
                checked = tab == selected,
                onCheckedChange = { onSelect(tab) },
                shapes = when (tab.ordinal) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    ColorTab.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.weight(1f).heightIn(min = TOUCH).semantics { role = Role.RadioButton },
                contentPadding = PaddingValues(horizontal = TAB_PADDING),
            ) {
                // A third of a phone's dialog is narrow for a label at a large font size: it shrinks to
                // fit on its line rather than being cut off.
                val style = LocalTextStyle.current
                Text(
                    stringResource(tab.label),
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = MIN_TAB_TEXT, maxFontSize = style.fontSize),
                )
            }
        }
    }
}

/**
 * The chosen color in a circle, the hex field as a pill, and the reset button, a round button the
 * field's height, as on Create's website search (R3.1). The circle is decoration: the field beside it
 * says the color.
 */
@Composable
private fun ColorRow(text: String, reset: String, emptyLabel: String?, onType: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val chosen = swatchColor(text) ?: Color.Transparent
        Box(Modifier.size(FIELD).clip(CircleShape).background(chosen).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
        AppTextField(
            value = text,
            onValueChange = onType,
            label = stringResource(R.string.field_hex),
            placeholder = emptyLabel,
            shape = AppShapes.Search,
            inDialog = true,
            modifier = Modifier.weight(1f),
        )
        // An empty reset is the automatic choice (the glyph's black or white), not a color of the site's.
        val label = stringResource(if (reset.isEmpty()) R.string.action_reset_auto else R.string.action_reset_color)
        val atReset = HexColor.normalize(text) == HexColor.normalize(reset) && (reset.isNotEmpty() || text.isBlank())
        WithTooltip(label) {
            FilledTonalIconButton(
                onClick = { onType(reset) },
                enabled = !atReset,
                shape = AppShapes.Control,
                modifier = Modifier.size(FIELD),
            ) { Icon(painterResource(R.drawable.ic_reset_color), contentDescription = label) }
        }
    }
}

/**
 * A two-dimensional picker: tap or drag anywhere on it to choose, so its whole area is the touch
 * target; arrow keys move the choice, and a screen reader hears the color it holds ([state]).
 */
private fun Modifier.plane(
    description: String,
    state: String,
    onPoint: (x: Float, y: Float, size: IntSize) -> Unit,
    onKey: (dx: Int, dy: Int) -> Unit,
): Modifier = this
    .semantics {
        contentDescription = description
        stateDescription = state
    }
    .pointerInput(Unit) { detectTapGestures { onPoint(it.x, it.y, size) } }
    .pointerInput(Unit) { detectDragGestures { change, _ -> onPoint(change.position.x, change.position.y, size) } }
    .onKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (event.key) {
            Key.DirectionLeft -> onKey(-1, 0)
            Key.DirectionRight -> onKey(1, 0)
            Key.DirectionUp -> onKey(0, -1)
            Key.DirectionDown -> onKey(0, 1)
            else -> return@onKeyEvent false
        }
        true
    }
    .focusable()

/** The Hues tab: hue across, white through the full color to black down ([Spectrum]). */
@Composable
private fun SpectrumPicker(color: Hsv, onPick: (Hsv) -> Unit, modifier: Modifier = Modifier) {
    val (x, y) = Spectrum.positionOf(color)
    val hues = remember { (0..6).map { Color(Hsv(it * 60f, 1f, 1f).toHex().toColorInt()) } }
    BoxWithConstraints(
        modifier.testTag(SPECTRUM_TAG)
            .plane(
                stringResource(R.string.color_tab_hues),
                color.toHex(),
                onPoint = { px, py, size -> onPick(Spectrum.at(px / size.width, py / size.height)) },
                onKey = { dx, dy -> onPick(Spectrum.at(x + dx * KEY_STEP_X, y + dy * KEY_STEP_Y)) },
            ),
    ) {
        Canvas(Modifier.matchParentSize()) {
            drawRect(Brush.horizontalGradient(hues))
            drawRect(Brush.verticalGradient(0f to Color.White, 0.5f to Color.White.copy(alpha = 0f), 0.5f to Color.Black.copy(alpha = 0f), 1f to Color.Black))
        }
        Handle(color, x, y, constraints.maxWidth, constraints.maxHeight)
    }
}

/** The ring that marks the chosen point, centered on ([x], [y]) of a [width] by [height] area. */
@Composable
private fun Handle(color: Hsv, x: Float, y: Float, width: Int, height: Int) {
    val half = with(LocalDensity.current) { (HANDLE / 2).roundToPx() }
    Box(
        Modifier.offset { IntOffset((x * width).roundToInt() - half, (y * height).roundToInt() - half) }
            .size(HANDLE).clip(CircleShape).background(Color(color.toHex().toColorInt()))
            .border(3.dp, Color.White, CircleShape).border(1.dp, Color.Black.copy(alpha = 0.5f), CircleShape),
    )
}

/** The Grid tab: [Swatches], with the swatch that is the current color outlined. */
@Composable
private fun SwatchPicker(current: String?, onPick: (Hsv) -> Unit, modifier: Modifier = Modifier) {
    val chosen = current?.let(Swatches::find)
    // A screen reader hears the chosen swatch by name and shade ("Blue, shade 4"); grays count from white.
    val state = when {
        chosen == null -> current.orEmpty()
        chosen.first == 0 -> stringResource(R.string.color_swatch, stringResource(R.string.color_gray), chosen.second + 1)
        else -> stringResource(R.string.color_swatch, stringResource(SWATCH_HUES[chosen.second]), chosen.first)
    }
    val outline = MaterialTheme.colorScheme.primary
    fun pickCell(row: Int, column: Int) {
        onPick(Hsv.of(Swatches.color(row.coerceIn(0, Swatches.ROWS - 1), column.coerceIn(0, Swatches.COLUMNS - 1)))!!)
    }
    Canvas(
        modifier.testTag(SWATCHES_TAG)
            .plane(
                stringResource(R.string.color_tab_grid),
                state,
                onPoint = { px, py, size ->
                    pickCell((py / size.height * Swatches.ROWS).toInt(), (px / size.width * Swatches.COLUMNS).toInt())
                },
                onKey = { dx, dy -> pickCell((chosen?.first ?: 0) + dy, (chosen?.second ?: 0) + dx) },
            ),
    ) {
        val cell = Size(size.width / Swatches.COLUMNS, size.height / Swatches.ROWS)
        for (row in 0 until Swatches.ROWS) {
            for (column in 0 until Swatches.COLUMNS) {
                drawRect(Color(Swatches.color(row, column).toColorInt()), Offset(column * cell.width, row * cell.height), cell)
            }
        }
        chosen?.let { (row, column) ->
            val stroke = 3.dp.toPx()
            drawRect(
                outline,
                Offset(column * cell.width + stroke / 2, row * cell.height + stroke / 2),
                Size(cell.width - stroke, cell.height - stroke),
                style = Stroke(stroke),
            )
        }
    }
}

/**
 * The Slider tab: hue, saturation and brightness with their values, centered in the other tabs' area
 * (the circle beside the hex field shows the color). At large text sizes, where the sliders need more,
 * the area grows with them.
 */
@Composable
private fun SliderPicker(color: Hsv, onPick: (Hsv) -> Unit) {
    Layout(content = { Sliders(color, onPick) }, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
        val width = constraints.maxWidth
        val sliders = measurables.single().measure(constraints.copy(minWidth = width, minHeight = 0, maxHeight = Constraints.Infinity))
        val height = maxOf((width / PICKER_RATIO).roundToInt(), sliders.height)
        layout(width, height) { sliders.place(0, (height - sliders.height) / 2) }
    }
}

/** Hue, saturation and brightness, each a [ColorSlider]. */
@Composable
private fun Sliders(color: Hsv, onPick: (Hsv) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val hues = (0..6).map { Color(Hsv(it * 60f, 1f, 1f).toHex().toColorInt()) }
        ColorSlider(
            stringResource(R.string.color_hue), "${color.hue.roundToInt()}°", color.hue / 360f, Brush.horizontalGradient(hues),
        ) { onPick(color.copy(hue = it * 360f)) }
        ColorSlider(
            stringResource(R.string.color_saturation), "${(color.saturation * 100).roundToInt()}%", color.saturation,
            Brush.horizontalGradient(listOf(color.copy(saturation = 0f), color.copy(saturation = 1f)).map { Color(it.toHex().toColorInt()) }),
        ) { onPick(color.copy(saturation = it)) }
        ColorSlider(
            stringResource(R.string.color_brightness), "${(color.brightness * 100).roundToInt()}%", color.brightness,
            Brush.horizontalGradient(listOf(Color.Black, Color(color.copy(brightness = 1f).toHex().toColorInt()))),
        ) { onPick(color.copy(brightness = it)) }
    }
}

/** A labeled slider from 0 to 1 whose track shows what it changes ([track]). */
@Composable
private fun ColorSlider(label: String, value: String, position: Float, track: Brush, onChange: (Float) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge)
        }
        // The gradient sits behind a slider with clear tracks, so the slider keeps Material's thumb,
        // touch target, keyboard and screen reader handling.
        Box(contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().heightIn(min = 16.dp).clip(CircleShape).background(track))
            Slider(
                value = position,
                onValueChange = onChange,
                modifier = Modifier.semantics { contentDescription = label },
                colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
            )
        }
    }
}

/** The Swatches columns' names, as [Swatches.HUES] orders them. */
private val SWATCH_HUES = listOf(
    R.string.color_red, R.string.color_orange, R.string.color_amber, R.string.color_yellow, R.string.color_lime,
    R.string.color_green, R.string.color_teal, R.string.color_cyan, R.string.color_blue, R.string.color_indigo,
    R.string.color_purple, R.string.color_pink,
)

/** The hex field's height, which the comparison circle and reset button match. */
private val FIELD = 56.dp
private val TOUCH = 48.dp

/** The tabs' side padding, under the default 24 dp so three labels fit across a phone's dialog. */
private val TAB_PADDING = 8.dp

/** The smallest a tab's label shrinks to. */
private val MIN_TAB_TEXT = 11.sp
private val HANDLE = 28.dp
/** Every tab's picker area: the grid's shape, so its swatches are square. */
private val PICKER_RATIO = Swatches.COLUMNS / Swatches.ROWS.toFloat()

private val PICKER_CORNER = 16.dp
private const val DEFAULT_GRAY = 0.5f

/** How far an arrow key moves the Spectrum's point: a 36th of the hues across, a 20th down. */
private const val KEY_STEP_X = 1f / 36
private const val KEY_STEP_Y = 1f / 20

internal const val SPECTRUM_TAG = "color-spectrum"
internal const val SWATCHES_TAG = "color-swatches"
