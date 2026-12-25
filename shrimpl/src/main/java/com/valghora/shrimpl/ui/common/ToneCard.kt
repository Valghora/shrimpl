package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.ui.theme.AppShapes

/**
 * The card of a notice (docs/SHRIMPL_SPEC.md R3.3) or a message (R1.7), in the colors of [tone]: [icon], [text], and
 * [buttons], each a label and what it does, the last of them the action where there are two.
 *
 * One button stands beside a one-paragraph text that takes at most two lines there. Two buttons, or a longer text,
 * put the buttons in a row of their own under it, together at the end; where two don't fit on one line, as with large
 * text on a phone, the action goes above the other. The last label always ends where the card's corner begins to
 * curve. The web apps' messages follow the same rule (docs/TEMPLATE_SPEC.md T3.5).
 *
 * A blank line in [text] starts a new paragraph. [iconLabel] is null where the icon is decoration, and
 * [textModifier] goes on every paragraph.
 */
@Composable
internal fun ToneCard(
    tone: Tone,
    icon: ImageVector,
    iconLabel: String?,
    text: String,
    buttons: List<Pair<String, () -> Unit>>,
    modifier: Modifier = Modifier,
    textModifier: Modifier = Modifier,
) {
    val color = tone.content
    val style = MaterialTheme.typography.bodyMedium
    val labelLine = MaterialTheme.typography.labelLarge.lineHeight
    val measurer = rememberTextMeasurer()
    val buttonGap = if (showsTwoPanes()) TWO_PANE_BUTTON_GAP else BUTTON_GAP
    // Paragraphs sit closer together than a whole blank line would.
    val paragraphs = text.split("\n\n")
    Layout(
        contents = listOf(
            { Icon(icon, contentDescription = iconLabel, tint = tone.accent, modifier = Modifier.size(ICON_SIZE)) },
            {
                Column(verticalArrangement = Arrangement.spacedBy(PARAGRAPH_GAP)) {
                    paragraphs.forEach { Text(it, style = style, color = color, modifier = textModifier) }
                }
            },
            { buttons.forEach { (label, onClick) -> ToneButton(label, tone, onClick) } },
            // Both backgrounds are composed; layout draws the one for the card's shape, decided there.
            { Box(Modifier.background(tone.container, AppShapes.NoticeOneLine)) },
            { Box(Modifier.background(tone.container, AppShapes.Notice)) },
        ),
        modifier = modifier.fillMaxWidth(),
    ) { (iconSlot, textSlot, buttonSlot, pillSlot, roundedSlot), constraints ->
        val width = constraints.maxWidth
        val side = SIDE.roundToPx()
        val placedIcon = iconSlot.single().measure(Constraints())
        val textStart = side + placedIcon.width + GAP.roundToPx()
        val buttonsEnd = width - BUTTONS_END.roundToPx()
        val buttonsRoom = (buttonsEnd - side).coerceAtLeast(0)
        val placedButtons = buttonSlot.map { it.measure(Constraints(maxWidth = buttonsRoom)) }
        val buttonHeight = placedButtons.maxOfOrNull { it.height } ?: 0

        val besideEnd = placedButtons.firstOrNull()?.let { buttonsEnd - it.width - GAP.roundToPx() } ?: (width - side)
        val beside = (besideEnd - textStart).coerceAtLeast(0)
        val linesBeside = if (placedButtons.size > 1 || paragraphs.size > 1) Int.MAX_VALUE else measurer.measure(text, style, constraints = Constraints(maxWidth = beside)).lineCount
        if (linesBeside <= MAX_LINES_BESIDE) {
            val placedText = textSlot.single().measure(Constraints(maxWidth = beside))
            val height = maxOf(MIN_HEIGHT.roundToPx(), placedText.height + VERTICAL.roundToPx() * 2, buttonHeight + BUTTON_VERTICAL.roundToPx() * 2)
            layout(width, height) {
                (if (linesBeside == 1) pillSlot else roundedSlot).single().measure(Constraints.fixed(width, height)).place(0, 0)
                placedIcon.placeRelative(side, (height - placedIcon.height) / 2)
                placedText.placeRelative(textStart, (height - placedText.height) / 2)
                placedButtons.forEach { it.placeRelative(buttonsEnd - it.width, (height - it.height) / 2) }
            }
        } else {
            val placedText = textSlot.single().measure(Constraints(maxWidth = (width - side - textStart).coerceAtLeast(0)))
            val textTop = VERTICAL.roundToPx() + TEXT_TOP.roundToPx()
            val textBottom = textTop + placedText.height
            val gap = buttonGap.roundToPx()
            val stacked = placedButtons.sumOf { it.width } + gap * (placedButtons.size - 1) > buttonsRoom
            val rows = when {
                placedButtons.isEmpty() -> emptyList()
                stacked -> placedButtons.reversed().map(::listOf)
                else -> listOf(placedButtons)
            }
            // A label sits centered in its button's 48 dp touch area; the spacing is measured from the label, so the
            // touch area overlaps the space around it (and can reach the edge).
            val labelInset = (buttonHeight - labelLine.roundToPx()) / 2
            val buttonsTop = textBottom + VERTICAL.roundToPx() - labelInset
            val height = if (rows.isEmpty()) textBottom + textTop else buttonsTop + buttonHeight * rows.size - labelInset + VERTICAL.roundToPx()
            layout(width, height) {
                roundedSlot.single().measure(Constraints.fixed(width, height)).place(0, 0)
                // On the middle of the first line, at any text size.
                placedIcon.placeRelative(side, textTop + (style.lineHeight.roundToPx() - placedIcon.height) / 2 + ICON_DROP.roundToPx())
                placedText.placeRelative(textStart, textTop)
                rows.forEachIndexed { row, inRow ->
                    var end = buttonsEnd
                    for (button in inRow.reversed()) {
                        button.placeRelative(end - button.width, buttonsTop + buttonHeight * row)
                        end -= button.width + gap
                    }
                }
            }
        }
    }
}

/**
 * A text button on a card of [tone]. The color is the button's own, not only its label's, so what shows
 * under a pointer, a press and keyboard focus has it too: the theme's primary hardly shows on some of them.
 */
@Composable
private fun ToneButton(label: String, tone: Tone, onClick: () -> Unit) {
    TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = tone.accent)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** The most lines a text takes beside its button; a longer one would make a tall, narrow column. */
private const val MAX_LINES_BESIDE = 2

private val PARAGRAPH_GAP = 8.dp
private val ICON_SIZE = 24.dp

/** The space before the icon, and after a text with no button beside it. */
private val SIDE = 16.dp

/** Between the icon and the text, and between the text and a button beside it. */
private val GAP = 12.dp

/** The least space above and below the text, and above and below the labels in the row under it. */
private val VERTICAL = 12.dp

/** The space over a text with its buttons under it, past [VERTICAL], so it clears the corner's curve. */
private val TEXT_TOP = 3.dp

/** Letters sit a little below the middle of their line, and so does the icon beside them. */
private val ICON_DROP = 1.dp

private val MIN_HEIGHT = 56.dp

/** The least space above and below a button beside the text. */
private val BUTTON_VERTICAL = 4.dp

/** With a button's own 12 dp padding, its label ends 28 dp from the card's end, where the corner's curve begins. */
private val BUTTONS_END = 16.dp

/** With the buttons' own paddings, 40 dp between their labels where the window shows one pane, and 48 dp with two. */
private val BUTTON_GAP = 16.dp
private val TWO_PANE_BUTTON_GAP = 24.dp
