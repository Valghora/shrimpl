package com.valghora.shrimpl.ui.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.valghora.shrimpl.ui.common.OPTION_GAP
import com.valghora.shrimpl.ui.theme.AppShapes

/**
 * A few [options] as buttons side by side, over what they change: one choice, each at least 48 dp tall and read as a radio button. They stand apart
 * with the same corners, selected or not, unlike Material's connected button group (docs/DEVIATIONS.md).
 */
@Composable
internal fun <T> OptionButtons(options: List<T>, selected: T, label: @Composable (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(OPTION_GAP)) {
        options.forEach { option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                shapes = ToggleButtonShapes(AppShapes.Control, AppShapes.Control, AppShapes.Control),
                modifier = Modifier.weight(1f).heightIn(min = HEIGHT).semantics { role = Role.RadioButton },
                contentPadding = PaddingValues(horizontal = PADDING),
            ) {
                // A third of a phone's dialog is narrow for a label at a large font size: it shrinks to
                // fit on its line rather than being cut off.
                val style = LocalTextStyle.current
                Text(
                    label(option),
                    fontWeight = if (option == selected) FontWeight.Bold else null,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = MIN_TEXT, maxFontSize = style.fontSize),
                )
            }
        }
    }
}

private val HEIGHT = 48.dp

/** Under the default 24 dp, so three labels fit across a phone's dialog. */
private val PADDING = 8.dp

/** The smallest a label shrinks to. */
private val MIN_TEXT = 11.sp
