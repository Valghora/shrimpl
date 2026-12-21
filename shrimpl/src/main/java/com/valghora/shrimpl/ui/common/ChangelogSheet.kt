package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.update.Changelog
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * The Changelog (docs/SHRIMPL_SPEC.md R14.7): the [releases] given, newest first, each in a card that opens to
 * its notes. The newest opens first, and opening one closes the one that was open. Unreleased notes
 * are titled with the installed [version]. A bottom sheet in a compact window, a dialog in a wider one,
 * by the window size class (R1.1). The sheet opens at full height with a drag handle (R1.3); Done or
 * dismissing calls [onDone].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogSheet(releases: List<Changelog.Release>, version: String, onDone: () -> Unit) {
    val title = stringResource(R.string.changelog_title)
    val scroll = rememberScrollState()
    if (isMediumWidth()) {
        AlertDialog(
            onDismissRequest = onDone,
            // On the sheet's color, not the dialog default (surfaceContainerHigh), which would hide the closed cards.
            containerColor = sheetColor(),
            title = { Text(title, Modifier.semantics { heading() }) },
            text = { Versions(releases, version, scroll, Modifier.verticalScroll(scroll)) },
            confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.action_done)) } },
        )
    } else {
        val sheetState = rememberFullSheetState()
        val scope = rememberCoroutineScope()
        // Done slides the sheet away before it leaves the composition, as a swipe or Back does.
        val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDone() } }
        ModalBottomSheet(onDismissRequest = onDone, sheetState = sheetState, containerColor = sheetColor()) {
            // Done floats over the notes, with nothing behind it: they scroll under it, and the space
            // under the last card lets that card scroll clear of it.
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
                Column {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 12.dp).semantics { heading() },
                    )
                    Versions(
                        releases,
                        version,
                        scroll,
                        Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(bottom = DONE_CLEARANCE),
                    )
                }
                Button(onClick = close, modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 16.dp)) {
                    Text(stringResource(R.string.action_done))
                }
            }
        }
    }
}

/**
 * One card per release; [open] is the index of the open one, kept across recreation. Opening a card
 * scrolls [scroll], the list's own, to that card's top (R14.7): closing the card that was open above
 * it would otherwise leave the view in the middle of the new card's notes.
 */
@Composable
private fun Versions(releases: List<Changelog.Release>, version: String, scroll: ScrollState, modifier: Modifier) {
    var open by rememberSaveable { mutableIntStateOf(0) }
    // Set only by a tap, so the newest card opening by itself, or recreation, doesn't move the list.
    var opened by remember { mutableStateOf(false) }
    val tops = remember { mutableStateMapOf<Int, Int>() }
    LaunchedEffect(open) {
        if (!opened || open < 0) return@LaunchedEffect
        // The cards' new positions are known once the frame with the new open card is laid out.
        withFrameNanos { }
        tops[open]?.let { scroll.animateScrollTo(it) }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        releases.forEachIndexed { index, release ->
            VersionCard(
                stringResource(R.string.changelog_version, release.version ?: version),
                release,
                expanded = index == open,
                onToggle = {
                    opened = true
                    open = if (open == index) -1 else index
                },
                modifier = Modifier.onPlaced { tops[index] = it.positionInParent().y.roundToInt() },
            )
        }
    }
}

/**
 * A release's card: its header, a button screen readers hear with its state, and once open its notes
 * under their headings. The open card takes the higher container color.
 */
@Composable
private fun VersionCard(
    title: String,
    release: Changelog.Release,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (expanded) colors.surfaceContainerHighest else colors.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button, onClick = onToggle)
                    .semantics { stateDescription = state }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
            }
            if (expanded) Notes(release, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
        }
    }
}

/** A release's notes: each heading, then its items as a bulleted list. */
@Composable
private fun Notes(release: Changelog.Release, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        release.sections.forEach { section ->
            if (section.heading.isNotEmpty()) {
                Text(
                    section.heading,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                )
            }
            section.items.forEach { item -> Bullet(item) }
        }
    }
}

@Composable
private fun Bullet(item: String) {
    Row {
        Text("•", Modifier.width(16.dp), style = MaterialTheme.typography.bodyMedium)
        Text(
            buildAnnotatedString {
                Changelog.runs(item).forEach { run ->
                    if (run.bold) withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(run.text) } else append(run.text)
                }
            },
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The space under the last card: Done's height and the margin under it, and a gap above it. */
private val DONE_CLEARANCE = 80.dp
