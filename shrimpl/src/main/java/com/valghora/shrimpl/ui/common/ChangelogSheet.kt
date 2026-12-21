package com.valghora.shrimpl.ui.common

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
 * dismissing calls [onDone]. When any note requires an app update, a legend under the title explains
 * its mark.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogSheet(releases: List<Changelog.Release>, version: String, onDone: () -> Unit) {
    val title = stringResource(R.string.changelog_title)
    val scroll = rememberScrollState()
    val marked = releases.any { release -> release.sections.any { section -> section.items.any(Changelog::requiresAppUpdate) } }
    if (isMediumWidth()) {
        AlertDialog(
            onDismissRequest = onDone,
            // On the sheet's color, not the dialog default (surfaceContainerHigh), which would hide the closed cards.
            containerColor = sheetColor(),
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(title, Modifier.semantics { heading() })
                    if (marked) Legend()
                }
            },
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
            // under the last card lets that card scroll clear of it. The sheet fills its full height
            // whatever the cards hold, so opening or closing one never moves where the sheet rests,
            // which could leave it fighting a drag.
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp).navigationBarsPadding()) {
                Column {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(horizontal = 8.dp).padding(bottom = 12.dp).semantics { heading() },
                    )
                    if (marked) Legend(Modifier.padding(horizontal = 8.dp).padding(bottom = 12.dp))
                    Versions(
                        releases,
                        version,
                        scroll,
                        Modifier.weight(1f).verticalScroll(scroll).padding(bottom = DONE_CLEARANCE),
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
    // Read only when a card opens, so not state: written on every placement, it mustn't invalidate anything.
    val tops = remember(releases.size) { IntArray(releases.size) }
    LaunchedEffect(open) {
        if (!opened || open < 0) return@LaunchedEffect
        // The cards' new positions are known once the frame with the new open card is laid out.
        withFrameNanos { }
        tops.getOrNull(open)?.let { scroll.animateScrollTo(it) }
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
                modifier = Modifier.onPlaced { if (index < tops.size) tops[index] = it.positionInParent().y.roundToInt() },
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

/** The legend of the app update mark (R14.7): the mark, then what it means. */
@Composable
private fun Legend(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(MARK_WIDTH), contentAlignment = Alignment.CenterStart) { Mark(appUpdate = true) }
        Text(
            stringResource(R.string.changelog_requires_app_update),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A note's mark, in the primary color: a ring for a note that requires an app update (R14.7), a dot
 * otherwise. Only the shape tells them apart, and the legend names the ring.
 */
@Composable
private fun Mark(appUpdate: Boolean) {
    if (appUpdate) {
        Box(Modifier.size(10.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
    } else {
        Box(Modifier.padding(start = 2.dp).size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

/** A release's notes: each heading, then its items as a list. The first heading sits right under the card's header. */
@Composable
private fun Notes(release: Changelog.Release, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        release.sections.forEachIndexed { index, section ->
            if (section.heading.isNotEmpty()) {
                Text(
                    section.heading,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = if (index == 0) 0.dp else 4.dp).semantics { heading() },
                )
            }
            section.items.forEach { item -> Note(item) }
        }
    }
}

/**
 * One note beside its [Mark], centered on the note's first line. A note that requires an app update
 * shows the mark in place of its closing sentence, and screen readers hear the legend's words first.
 */
@Composable
private fun Note(item: String) {
    val appUpdate = Changelog.requiresAppUpdate(item)
    val label = stringResource(R.string.changelog_requires_app_update)
    val style = MaterialTheme.typography.bodyMedium
    val lineHeight = with(LocalDensity.current) { style.lineHeight.toDp() }
    Row(Modifier.semantics(mergeDescendants = true) {}) {
        Box(
            Modifier.width(MARK_WIDTH).height(lineHeight).then(if (appUpdate) Modifier.semantics { contentDescription = label } else Modifier),
            contentAlignment = Alignment.CenterStart,
        ) { Mark(appUpdate) }
        Text(
            buildAnnotatedString {
                Changelog.runs(Changelog.withoutAppUpdate(item)).forEach { run ->
                    if (run.bold) withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(run.text) } else append(run.text)
                }
            },
            style = style,
        )
    }
}

/** The width a mark takes before its text. */
private val MARK_WIDTH = 18.dp

/** The space under the last card: Done's height and the margin under it, and a gap above it. */
private val DONE_CLEARANCE = 80.dp
