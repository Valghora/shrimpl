package com.valghora.shrimpl.ui.common

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.valghora.shrimpl.R
import com.valghora.shrimpl.build.WebAppFactory
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.delay

/**
 * Build progress, result and recovery (docs/SHRIMPL_SPEC.md R3.4, R6.2, R6.3, R11.7): the stages with
 * the current one spinning, then Open and Done, or the failure with what can be done about it. A bottom
 * sheet, or a popup where the window shows two panes (R1.1). While it builds, only Cancel ends it.
 * [fromApp]: the rebuild page a web app opened (R11.11), which starts with the Confirmation step, for
 * [onConfirm], and says what becomes of the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildSheet(
    state: BuildState,
    onCancel: () -> Unit,
    onShowInstaller: () -> Unit,
    onRetry: (withSystemInstaller: Boolean) -> Unit,
    onFix: () -> Unit,
    onOpen: (String) -> Unit,
    onDone: () -> Unit,
    fromApp: Boolean = false,
    onConfirm: () -> Unit = {},
) {
    val running = state is BuildState.Running
    val dismiss = { if (!running) onDone() }
    // Both are held above the sheet and the popup, so they survive a resize that swaps the two.
    val waiting = state is BuildState.Running && state.waitingForUser && leftUnfinished()
    val openPermission = if (state is BuildState.NeedsUnknownSources) permissionRequest { onRetry(false) } else null
    val buttons: @Composable RowScope.(popup: Boolean) -> Unit = { popup ->
        BuildButtons(state, popup, waiting, openPermission, onCancel, onShowInstaller, onRetry, onFix, onOpen, onDone, onConfirm)
    }
    if (showsPopups()) {
        CenteredPopup(
            title = buildTitle(state),
            onDismiss = dismiss,
            width = SMALL_POPUP_WIDTH,
            leading = if (state is BuildState.Failed) ({ FailedIcon() }) else null,
            buttons = { buttons(true) },
        ) {
            // Only a change of state changes the height, and it eases there, as in the sheet.
            Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) { BuildDetail(state, waiting, fromApp) }
        }
    } else {
        FullSheet(onDismiss = dismiss, dismissible = !running) {
            // Only a change of state (built, failed) changes the sheet's height, and it eases there; a build's
            // own steps keep one height (R3.4).
            Column(Modifier.fillMaxWidth().animateContentSize().padding(bottom = BUTTON_MARGIN).navigationBarsPadding()) {
                Row(
                    Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (state is BuildState.Failed) FailedIcon()
                    Text(buildTitle(state), style = MaterialTheme.typography.titleLarge, modifier = Modifier.asHeading())
                }
                // Only what came of the build scrolls, so its buttons stay in sight however many apps it lists.
                FadingColumn(
                    sheetColor(), Modifier.fillMaxWidth().weight(1f, fill = false),
                    padding = PaddingValues(start = 24.dp, end = 24.dp, bottom = BUTTON_MARGIN), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { BuildDetail(state, waiting, fromApp) }
                ButtonRow(Modifier.padding(horizontal = 24.dp)) { buttons(false) }
            }
        }
    }
}

@Composable
private fun FailedIcon() = Icon(ErrorIcon, contentDescription = null, tint = MaterialTheme.colorScheme.error)

@Composable
private fun buildTitle(state: BuildState): String = when (state) {
    is BuildState.Confirming -> stringResource(R.string.rebuild_title, state.name)
    is BuildState.Running -> when (state.kind) {
        BuildKind.CREATE -> stringResource(R.string.build_title_creating, state.name)
        BuildKind.UPDATE -> state.batch?.let { stringResource(R.string.build_title_updating, state.name, it.index, it.total) }
            ?: stringResource(R.string.build_title_updating_one, state.name)
        BuildKind.REINSTALL -> state.batch?.let { stringResource(R.string.build_title_reinstalling, state.name, it.index, it.total) }
            ?: stringResource(R.string.build_title_reinstalling_one, state.name)
    }
    is BuildState.Done -> stringResource(R.string.build_title_done, state.record.profile.name)
    is BuildState.BatchDone ->
        pluralStringResource(if (state.fixed) R.plurals.batch_fixed else R.plurals.batch_updated, state.updated.size, state.updated.size)
    BuildState.NeedsUnknownSources -> stringResource(R.string.build_title_permission)
    is BuildState.Failed -> stringResource(if (state.otherKey) R.string.build_title_other_key else R.string.build_title_failed)
}

/** What shows between the title and the buttons: the stages, or what came of the build. */
@Composable
private fun BuildDetail(state: BuildState, waiting: Boolean, fromApp: Boolean) {
    when (state) {
        is BuildState.Confirming -> {
            RebuildText(state.name)
            ConfirmationRow(done = false)
            WebAppFactory.Stage.entries.forEach { StageRow(it, current = null) }
        }
        is BuildState.Running -> {
            // The rebuild page's text and first step stay, so it keeps its height as the build starts.
            if (fromApp) {
                RebuildText(state.name)
                ConfirmationRow(done = true)
            }
            val waitingLabel = stringResource(R.string.step_waiting_for_you)
            // Fix (R11.7) uninstalls the old copy first; the build's stages wait until it's gone.
            state.uninstalling?.let { inProgress ->
                val label = if (waiting && inProgress) waitingLabel else stringResource(R.string.stage_uninstalling)
                StepRow(label, done = !inProgress, current = inProgress, reached = true)
            }
            WebAppFactory.Stage.entries.forEach { stage ->
                val current = if (state.uninstalling == true) null else state.stage
                StageRow(stage, current, waitingLabel.takeIf { waiting && stage == current && stage == WebAppFactory.Stage.INSTALLING })
            }
        }
        is BuildState.Done -> Unit
        is BuildState.BatchDone -> {
            if (state.updated.isNotEmpty()) Text(state.updated.joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            if (state.failed.isNotEmpty()) {
                Text(stringResource(R.string.batch_failed), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                state.failed.forEach { (name, why) -> Text(stringResource(R.string.batch_failed_item, name, why), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        BuildState.NeedsUnknownSources -> Text(stringResource(R.string.build_permission_detail))
        is BuildState.Failed -> {
            // Android's own message names a code, not what to do; for another key the sheet says both.
            val detail = when {
                !state.otherKey -> state.message
                state.canFix -> stringResource(R.string.build_other_key_detail)
                else -> stringResource(R.string.build_other_key_detail_no_fix)
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium)
            if (fromApp) state.name?.let { Text(stringResource(R.string.rebuild_page_failed, it), style = MaterialTheme.typography.bodyMedium) }
            if (state.offerSystemInstaller) Text(stringResource(R.string.build_method_unavailable))
        }
    }
}

/** What rebuilding does to the app [name], which is open while its Settings ask for it (R11.11). */
@Composable
private fun RebuildText(name: String) =
    Text(stringResource(R.string.rebuild_page_text, name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ConfirmationRow(done: Boolean) = StepRow(stringResource(R.string.stage_confirmation), done, current = !done, reached = true)

/** The buttons of [state], one row at every step of a build, so the sheet or popup keeps its height (R6.5). */
@Composable
private fun BuildButtons(
    state: BuildState,
    popup: Boolean,
    waiting: Boolean,
    openPermission: (() -> Unit)?,
    onCancel: () -> Unit,
    onShowInstaller: () -> Unit,
    onRetry: (withSystemInstaller: Boolean) -> Unit,
    onFix: () -> Unit,
    onOpen: (String) -> Unit,
    onDone: () -> Unit,
    onConfirm: () -> Unit,
) {
    when (state) {
        is BuildState.Confirming -> {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            MainButton(R.string.action_rebuild, popup, onConfirm)
        }
        is BuildState.Running -> {
            // While the system is in charge, Cancel waits until the user has left its screen unfinished.
            TextButton(onClick = onCancel, enabled = !state.withSystem || waiting) { Text(stringResource(R.string.action_cancel)) }
            AnimatedVisibility(waiting, enter = fadeIn(), exit = fadeOut()) { MainButton(R.string.action_show_installer, popup, onShowInstaller) }
        }
        is BuildState.Done -> {
            TextButton(onClick = onDone) { Text(stringResource(R.string.action_done)) }
            MainButton(R.string.action_open, popup) { onOpen(state.record.packageName) }
        }
        is BuildState.BatchDone -> MainButton(R.string.action_done, popup, onDone)
        BuildState.NeedsUnknownSources -> {
            TextButton(onClick = onDone) { Text(stringResource(R.string.action_cancel)) }
            MainButton(R.string.action_open_settings, popup) { openPermission?.invoke() }
        }
        is BuildState.Failed -> {
            TextButton(onClick = onDone) { Text(stringResource(R.string.action_close)) }
            // Trying again fails the same way every time: Fix is the way forward, when Shrimpl can do it.
            if (state.otherKey) {
                if (state.canFix) MainButton(R.string.action_fix, popup, onFix)
            } else {
                if (state.offerSystemInstaller) {
                    val label: @Composable RowScope.() -> Unit = { Text(stringResource(R.string.action_use_system_installer)) }
                    if (popup) {
                        TextButton(onClick = { onRetry(true) }, content = label)
                    } else {
                        OutlinedButton(onClick = { onRetry(true) }, shape = AppShapes.Control, content = label)
                    }
                }
                MainButton(R.string.action_try_again, popup) { onRetry(false) }
            }
        }
    }
}

/** The button that carries on: filled in a sheet, a text button in a popup as in Material's dialogs. */
@Composable
private fun MainButton(label: Int, popup: Boolean, onClick: () -> Unit) {
    if (popup) {
        TextButton(onClick = onClick) { Text(stringResource(label)) }
    } else {
        Button(onClick = onClick, shape = AppShapes.Control) { Text(stringResource(label)) }
    }
}

/**
 * One build stage; [current] null: the build hasn't started (Fix is still uninstalling, or the rebuild page asks). [label]
 * replaces the stage's name, for Installing while the system waits for the user.
 */
@Composable
private fun StageRow(stage: WebAppFactory.Stage, current: WebAppFactory.Stage?, label: String? = null) {
    val name = when (stage) {
        WebAppFactory.Stage.RENDERING_ICON -> R.string.stage_rendering_icon
        WebAppFactory.Stage.BUILDING -> R.string.stage_building
        WebAppFactory.Stage.SIGNING -> R.string.stage_signing
        WebAppFactory.Stage.VERIFYING -> R.string.stage_verifying
        WebAppFactory.Stage.INSTALLING -> R.string.stage_installing
    }
    StepRow(
        label ?: stringResource(name),
        done = current != null && stage.ordinal < current.ordinal,
        current = stage == current,
        reached = current != null && stage.ordinal <= current.ordinal,
    )
}

/** A step of the build sheet: a check when [done], a spinner when [current], dimmed until [reached]. */
@Composable
private fun StepRow(label: String, done: Boolean, current: Boolean, reached: Boolean) {
    val state = stringResource(
        when {
            done -> R.string.step_done
            current -> R.string.step_in_progress
            else -> R.string.step_not_started
        },
    )
    Row(Modifier.progressStep(state), verticalAlignment = Alignment.CenterVertically) {
        when {
            done -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            current -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            else -> Spacer(Modifier.size(24.dp))
        }
        Spacer(Modifier.width(16.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (reached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Whether the user has left the system's confirmation screen unfinished (R6.5), while it waits for
 * them. Shrimpl coming back to the front after that screen covered it counts once it has stayed in
 * front for [RETURN_MS]: approving also brings Shrimpl back, and the install that follows usually ends
 * the wait sooner. Staying in front for [UNCOVERED_MS] counts too, for a screen that never covers
 * Shrimpl (a window beside it). The screen opening, which takes a moment, doesn't count.
 */
@Composable
private fun leftUnfinished(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Composed as the wait starts, often just as the screen covers Shrimpl: start from where it stands.
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var covered by rememberSaveable { mutableStateOf(!resumed) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose {
            resumed = false
            covered = true
        }
    }
    val left by produceState(false, resumed, covered) {
        value = false
        if (resumed) {
            delay(if (covered) RETURN_MS else UNCOVERED_MS)
            value = true
        }
    }
    return left
}

private const val RETURN_MS = 1500L
private const val UNCOVERED_MS = 3000L

/** Asks for the permission to install apps (R6.3): the result opens its settings page, and [onGranted] runs on return with it. */
@Composable
private fun permissionRequest(onGranted: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (opened && context.packageManager.canRequestPackageInstalls()) onGranted()
        onPauseOrDispose { }
    }
    return {
        opened = true
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
    }
}
