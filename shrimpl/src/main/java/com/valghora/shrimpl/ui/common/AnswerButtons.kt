package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * The buttons of a dialog whose question has two answers (the design standard, components.md, "Sheets, popups and
 * dialogs"), for its `confirmButton`: [cancel], which gives none, at the start with its word in line with the dialog's
 * text, and the answers at the end, [yes] last. Where they don't fit beside each other, as with large text, they are
 * under each other at the end, [yes] at the top, as Material stacks a dialog's buttons.
 */
@Composable
fun AnswerButtons(cancel: Pair<String, () -> Unit>, no: Pair<String, () -> Unit>, yes: Pair<String, () -> Unit>) = Layout(
    content = { listOf(cancel, no, yes).forEach { (label, onClick) -> TextButton(onClick) { Text(label) } } },
) { measurables, constraints ->
    val buttons = measurables.map { it.measure(Constraints(maxWidth = constraints.maxWidth)) }
    val gap = BUTTONS_APART.roundToPx()
    val inset = ButtonDefaults.TextButtonContentPadding.calculateStartPadding(layoutDirection).roundToPx()
    val width = constraints.maxWidth
    if (buttons.sumOf { it.width } + gap * 2 - inset <= width) {
        val height = buttons.maxOf { it.height }
        layout(width, height) {
            val (first, second, last) = buttons
            fun top(of: Int) = (height - of) / 2
            first.placeRelative(-inset, top(first.height))
            second.placeRelative(width - last.width - gap - second.width, top(second.height))
            last.placeRelative(width - last.width, top(last.height))
        }
    } else {
        layout(width, buttons.sumOf { it.height }) {
            var y = 0
            buttons.asReversed().forEach {
                it.placeRelative(width - it.width, y)
                y += it.height
            }
        }
    }
}

/** The space between the answers, as Material leaves between a dialog's buttons. */
private val BUTTONS_APART = 8.dp
