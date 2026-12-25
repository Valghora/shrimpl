package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R

/** How far a step of a task is: what its mark shows and screen readers hear. */
enum class StepState(internal val spoken: Int) {
    WAITING(R.string.step_not_started),
    CURRENT(R.string.step_in_progress),
    DONE(R.string.step_done),
    FAILED(R.string.step_failed),
}

/**
 * A step of a build (docs/SHRIMPL_SPEC.md R3.4) or of the search for a site (R3.2): a mark, an empty circle until the step
 * is reached, and the step's name, [label].
 */
@Composable
fun StepLine(label: String, state: StepState) {
    Row(
        Modifier.progressStep(stringResource(state.spoken)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(STEP_GAP),
    ) {
        val mark = Modifier.size(STEP_MARK)
        when (state) {
            StepState.WAITING -> Box(mark.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
            StepState.CURRENT -> CircularProgressIndicator(mark, strokeWidth = SPINNER_LINE)
            StepState.DONE -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Tone.SUCCESS.text, modifier = mark)
            StepState.FAILED -> Icon(ErrorIcon, contentDescription = null, tint = Tone.ERROR.text, modifier = mark)
        }
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (state == StepState.WAITING) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** The line of a spinner of 24 dp. */
val SPINNER_LINE = 3.dp

private val STEP_MARK = 24.dp
private val STEP_GAP = 16.dp

/** Where a step's name starts, which what is said under it lines up with. */
val STEP_TEXT_INSET = STEP_MARK + STEP_GAP
