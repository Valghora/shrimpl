package com.valghora.shrimpl.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.ui.common.isMediumWidth
import com.valghora.shrimpl.ui.common.rememberFullSheetState
import com.valghora.shrimpl.ui.common.sheetColor
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.launch

/**
 * The App icon picker (docs/SHRIMPL_SPEC.md R2.7): every icon, [current] marked, the one tapped ringed
 * as the web app icon tiles are (R10.1). Apply hands the choice to [onApply], only once it differs
 * from [current]; Cancel or dismissing calls [onDismiss]. A full-height bottom sheet in a compact
 * window, a dialog in a wider one (R1.1, R1.3), the buttons floating over the icons in the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppIconPicker(current: AppIcon, onApply: (AppIcon) -> Unit, onDismiss: () -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(current) }
    val title = stringResource(R.string.app_icon)
    val apply = stringResource(R.string.action_apply)
    val cancel = stringResource(R.string.action_cancel)
    if (isMediumWidth()) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = sheetColor(),
            title = { Text(title, Modifier.semantics { heading() }) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Note(Modifier.padding(bottom = 16.dp))
                    IconGrid(chosen, current, { chosen = it })
                }
            },
            confirmButton = { TextButton(onClick = { onApply(chosen) }, enabled = chosen != current) { Text(apply) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(cancel) } },
        )
    } else {
        val sheetState = rememberFullSheetState()
        val scope = rememberCoroutineScope()
        // Both buttons slide the sheet away before it leaves the composition, as a swipe or Back does.
        val close: (() -> Unit) -> Unit = { then -> scope.launch { sheetState.hide() }.invokeOnCompletion { then() } }
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = sheetColor()) {
            // The buttons float over the icons with nothing behind them, as Done does in the Changelog:
            // the icons scroll under them, and the space under the last row lets it scroll clear.
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp).navigationBarsPadding()) {
                Column {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 8.dp).semantics { heading() },
                    )
                    Note(Modifier.padding(horizontal = 8.dp).padding(bottom = 16.dp))
                    IconGrid(
                        chosen,
                        current,
                        { chosen = it },
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = BUTTON_CLEARANCE),
                    )
                }
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { close(onDismiss) }) { Text(cancel) }
                    Button(onClick = { close { onApply(chosen) } }, enabled = chosen != current) { Text(apply) }
                }
            }
        }
    }
}

@Composable
private fun Note(modifier: Modifier) {
    Text(
        stringResource(R.string.app_icon_note),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** The icons in as many columns of at least [CELL_MIN] as fit, one radio group. */
@Composable
private fun IconGrid(chosen: AppIcon, current: AppIcon, onChoose: (AppIcon) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.selectableGroup()) {
        val columns = (maxWidth / CELL_MIN).toInt().coerceAtLeast(1)
        val cell = maxWidth / columns
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AppIcon.entries.chunked(columns).forEach { row ->
                Row {
                    row.forEach { icon -> Tile(icon, icon == chosen, icon == current, { onChoose(icon) }, Modifier.width(cell)) }
                }
            }
        }
    }
}

@Composable
private fun Tile(icon: AppIcon, selected: Boolean, current: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .clip(AppShapes.MenuItem)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(RING_SIZE)
                .border(BorderStroke(3.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent), CircleShape),
            contentAlignment = Alignment.Center,
        ) { AppIconImage(icon, ICON_SIZE) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(icon.label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (current) {
                Text(
                    stringResource(R.string.app_icon_current),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * [icon] as the launcher shows it in a circle [size] across: its layers' middle two thirds, which an
 * adaptive icon's mask keeps. Clear's empty background shows as a grey checkerboard, so its white
 * glyph stays visible on a light sheet. Decorative: the label beside it names the icon.
 */
@Composable
fun AppIconImage(icon: AppIcon, size: Dp, modifier: Modifier = Modifier) {
    val layer = size * LAYER_SCALE
    Box(modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        val background = icon.background
        if (background == null) {
            Checkerboard(Modifier.size(size))
        } else {
            Image(painterResource(background), contentDescription = null, modifier = Modifier.requiredSize(layer))
        }
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.requiredSize(layer))
    }
}

@Composable
private fun Checkerboard(modifier: Modifier) {
    Canvas(modifier) {
        val square = size.width / CHECKER_SQUARES
        for (row in 0 until CHECKER_SQUARES) {
            for (column in 0 until CHECKER_SQUARES) {
                drawRect(
                    if ((row + column) % 2 == 0) CHECKER_DARK else CHECKER_LIGHT,
                    topLeft = Offset(column * square, row * square),
                    size = Size(square, square),
                )
            }
        }
    }
}

/** An adaptive icon's layers are 108 dp, of which a launcher's mask shows the middle 72. */
private const val LAYER_SCALE = 1.5f
private const val CHECKER_SQUARES = 6

// Two dark greys, so the white glyph keeps its contrast on either.
private val CHECKER_DARK = Color(0xFF3C4043)
private val CHECKER_LIGHT = Color(0xFF5F6368)

private val ICON_SIZE = 56.dp
private val RING_SIZE = 72.dp
private val CELL_MIN = 80.dp

/** Room under the last row for the floating buttons, so it can scroll clear of them. */
private val BUTTON_CLEARANCE = 80.dp
