package com.valghora.shrimpl.ui.common

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.R
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Build progress, result and recovery (docs/SHRIMPL_SPEC.md R3.4, R6.2, R6.3, R11.7): the stages with
 * the current one spinning, then the app with Open and Done, or the failure with what can be done about it.
 * Update all and Fix all (R2.4) show one list of their apps from the first build to the end instead. A bottom
 * sheet, or a popup where the window shows two panes (R1.1). While it builds, only Cancel ends it.
 * [actions] is what the buttons do, except Open. [fromApp]: the rebuild page a web app opened (R11.11), which starts
 * with the Confirmation step, for [onConfirm], and says what becomes of the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuildSheet(
    state: BuildState,
    actions: BuildActions,
    onOpen: (String) -> Unit,
    fromApp: Boolean = false,
    onConfirm: () -> Unit = {},
) {
    HoldsBackEarlierBuilds()
    val running = state is BuildState.Running
    // Back, Esc and a tap outside do what the button that ends it does.
    val dismiss = {
        when (state) {
            is BuildState.Running -> Unit
            is BuildState.Confirming, BuildState.NeedsUnknownSources -> actions.cancel()
            is BuildState.Done, is BuildState.BatchDone, is BuildState.Failed -> actions.dismiss()
        }
    }
    // Both are held above the sheet and the popup, so they survive a resize that swaps the two.
    val waiting = state is BuildState.Running && state.waitingForUser && leftUnfinished()
    val openPermission = if (state is BuildState.NeedsUnknownSources) permissionRequest { actions.retry() } else null
    val buttons: @Composable RowScope.(popup: Boolean) -> Unit = { popup ->
        BuildButtons(state, popup, waiting, openPermission, actions, onOpen, onConfirm)
    }
    if (showsPopups()) {
        CenteredPopup(
            title = buildTitle(state),
            onDismiss = dismiss,
            width = SMALL_POPUP_WIDTH,
            leading = if (state is BuildState.Failed) ({ ResultIcon(Tone.ERROR) }) else null,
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
                    if (state is BuildState.Failed) ResultIcon(Tone.ERROR)
                    Text(buildTitle(state), style = MaterialTheme.typography.titleLarge, modifier = Modifier.asHeading())
                }
                // Only what the build is about scrolls, so its buttons stay in sight however many apps it lists.
                val side = if (state.listsApps) 16.dp else 24.dp
                FadingColumn(
                    sheetColor(), Modifier.fillMaxWidth().weight(1f, fill = false),
                    padding = PaddingValues(start = side, end = side, bottom = BUTTON_MARGIN), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) { BuildDetail(state, waiting, fromApp) }
                ButtonRow(Modifier.padding(horizontal = 24.dp)) { buttons(false) }
            }
        }
    }
}

/**
 * How many build sheets the pages of a window show, and reminders to back up the key that follow one, so that the end of an earlier build waits for them (docs/SHRIMPL_SPEC.md
 * R11.13): two at once would hide each other.
 */
class BuildSheets {
    private val open = MutableStateFlow(0)

    fun opened() = open.update { it + 1 }

    fun closed() = open.update { it - 1 }

    /** Returns once none is open. A window that is made again, as when it is turned, closes its sheet and opens it at once. */
    suspend fun awaitNone() {
        while (open.value > 0) {
            open.first { it == 0 }
            delay(MADE_AGAIN_MS)
        }
    }

    private companion object {
        const val MADE_AGAIN_MS = 500L
    }
}

/** The [BuildSheets] of the window; null where nothing waits for them. */
val LocalBuildSheets = staticCompositionLocalOf<BuildSheets?> { null }

/** Has the end of an earlier build wait for as long as this is shown, as a part of the sheet or dialog that it waits for. */
@Composable
fun HoldsBackEarlierBuilds() {
    LocalBuildSheets.current?.let { sheets ->
        DisposableEffect(sheets) {
            sheets.opened()
            onDispose(sheets::closed)
        }
    }
}

/** Whether apps show as rows, which stand further out than the text over them. */
private val BuildState.listsApps: Boolean get() = this is BuildState.Done || this is BuildState.BatchDone || this is BuildState.Running && batch != null

/** The icon of a [Tone.SUCCESS] or [Tone.ERROR] beside words that say the same. */
@Composable
private fun ResultIcon(tone: Tone) =
    Icon(if (tone == Tone.ERROR) ErrorIcon else Symbols.CheckCircle, contentDescription = null, tint = tone.text)

@Composable
private fun buildTitle(state: BuildState): String = when (state) {
    is BuildState.Confirming -> stringResource(R.string.rebuild_title, state.name)
    is BuildState.Running -> if (state.batch != null) {
        stringResource(if (state.batch.fixing) R.string.batch_fixing else R.string.batch_updating)
    } else {
        when (state.kind) {
            BuildKind.CREATE -> stringResource(R.string.build_title_creating, state.name)
            BuildKind.UPDATE -> stringResource(R.string.build_title_updating_one, state.name)
            BuildKind.REINSTALL -> stringResource(R.string.build_title_reinstalling_one, state.name)
        }
    }
    is BuildState.Done -> stringResource(
        when {
            state.fixed -> R.string.build_title_fixed
            state.kind == BuildKind.UPDATE -> R.string.build_title_updated
            else -> R.string.build_title_installed
        },
    )
    is BuildState.BatchDone -> with(state.batch) {
        stringResource(
            when (done) {
                apps.size -> if (fixing) R.string.batch_fixed else R.string.batch_updated
                0 -> if (fixing) R.string.batch_fixed_none else R.string.batch_updated_none
                else -> if (fixing) R.string.batch_fixed_some else R.string.batch_updated_some
            },
        )
    }
    BuildState.NeedsUnknownSources -> stringResource(R.string.build_title_permission)
    is BuildState.Failed -> stringResource(
        when {
            state.otherKey -> R.string.build_title_other_key
            state.message == null && !state.interrupted -> R.string.build_title_not_fixed
            else -> R.string.build_title_failed
        },
    )
}

/** What shows between the title and the buttons: the stages, the apps, or what came of the build. */
@Composable
private fun BuildDetail(state: BuildState, waiting: Boolean, fromApp: Boolean) {
    when (state) {
        is BuildState.Confirming -> {
            RebuildText(state.name)
            ConfirmationRow(done = false)
            BuildStage.entries.forEach { StageRow(it, current = null) }
        }
        is BuildState.Running -> if (state.batch != null) {
            BatchList(state.batch, building = state, waiting)
        } else {
            // The rebuild page's text and first step stay, so it keeps its height as the build starts.
            if (fromApp) {
                RebuildText(state.name)
                ConfirmationRow(done = true)
            }
            // What the step that is Android's says in place of its name.
            val label = if (state.withSystem) systemStep(state, waiting) else null
            // Fix (R11.7) uninstalls the old copy first; the build's stages wait until it's gone.
            state.uninstalling?.let { inProgress ->
                StepLine(label.takeIf { inProgress } ?: stringResource(R.string.stage_uninstalling), if (inProgress) StepState.CURRENT else StepState.DONE)
            }
            BuildStage.entries.forEach { stage ->
                val current = if (state.uninstalling == true) null else state.stage
                StageRow(stage, current, label.takeIf { stage == current })
            }
        }
        is BuildState.Done -> SettingsGroup { AppRow(state.record.profile.name, state.record.packageName) { ResultIcon(Tone.SUCCESS) } }
        is BuildState.BatchDone -> {
            // The rows of a sheet stand further out than its text.
            if (state.offerSystemInstaller) Explanation(stringResource(R.string.batch_method_unavailable), Modifier.padding(horizontal = if (showsPopups()) 0.dp else 8.dp))
            BatchList(state.batch, building = null, waiting = false)
        }
        BuildState.NeedsUnknownSources -> Explanation(stringResource(R.string.build_permission_detail))
        is BuildState.Failed -> {
            // Android's own message names a code, not what to do; for another key the sheet says both.
            // R11.11: the app keeps the changes itself, whatever happens to this page.
            val kept = state.name.takeIf { fromApp && !state.uninstalled }
            val detail = when {
                state.interrupted -> stringResource(if (kept != null) R.string.build_interrupted_kept else R.string.build_interrupted)
                !state.otherKey -> state.message
                state.canFix -> stringResource(R.string.build_other_key_detail)
                else -> stringResource(R.string.build_other_key_detail_no_fix)
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            kept?.let { Explanation(stringResource(R.string.rebuild_page_failed, it)) }
            if (state.uninstalled) Explanation(stringResource(R.string.build_uninstalled))
            if (state.offerSystemInstaller) Explanation(stringResource(R.string.build_method_unavailable))
        }
    }
}

/**
 * Every app of [batch] and what has come of it, one list from the first build to the end, so its height stays. The
 * app of [building] shows its stage, or that it is [waiting] for the user. The list follows the builds: each app
 * scrolls into sight as its turn comes, and at the end the first that isn't done.
 */
@Composable
private fun BatchList(batch: Batch, building: BuildState.Running?, waiting: Boolean) {
    val current = batch.apps.indexOfFirst { it.result == BatchApp.Result.Building || building == null && it.result != BatchApp.Result.Done }
    val inSight = remember { BringIntoViewRequester() }
    LaunchedEffect(current) { inSight.bringIntoView() }
    SettingsGroup {
        batch.apps.forEachIndexed { index, app ->
            val result = app.result
            // While the run goes on, an app that is uninstalled can still come back.
            val lost = app.uninstalled && building == null
            AppRow(
                app.name,
                app.packageName,
                // Read as one item, and again once it is done or waits for the user: hearing every stage of every app
                // would be too much.
                Modifier
                    .semantics(mergeDescendants = true) {
                        if (result != BatchApp.Result.Waiting && (result != BatchApp.Result.Building || waiting)) liveRegion = LiveRegionMode.Polite
                    }
                    .then(if (index == current) Modifier.bringIntoViewRequester(inSight) else Modifier),
                summary = if (lost) stringResource(R.string.batch_app_uninstalled) else when (result) {
                    BatchApp.Result.Waiting -> stringResource(if (building == null) R.string.step_not_started else R.string.batch_app_waiting)
                    BatchApp.Result.Building -> building?.let { systemStep(it, waiting) } ?: when {
                        building?.uninstalling == true -> stringResource(R.string.stage_uninstalling)
                        else -> building?.stage?.let { stageName(it) }
                    }
                    BatchApp.Result.Done -> stringResource(if (batch.fixing) R.string.batch_app_fixed else R.string.batch_app_updated)
                    BatchApp.Result.Cancelled -> stringResource(R.string.batch_app_cancelled)
                    // Built alone, the app's page says why. For another key it is what My Apps shows, and Fix is there.
                    is BatchApp.Result.Failed -> stringResource(
                        if (result.otherKey) R.string.status_fix_required else if (batch.fixing) R.string.batch_app_fix_failed else R.string.batch_app_update_failed,
                    )
                },
                summaryColor = if (lost || result is BatchApp.Result.Failed) Tone.ERROR.text else null,
                // The icon can change with the build, as its settings do.
                version = result == BatchApp.Result.Done,
            ) {
                when (result) {
                    BatchApp.Result.Building -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = SPINNER_LINE)
                    BatchApp.Result.Done -> ResultIcon(Tone.SUCCESS)
                    is BatchApp.Result.Failed -> ResultIcon(Tone.ERROR)
                    BatchApp.Result.Waiting, BatchApp.Result.Cancelled -> if (lost) ResultIcon(Tone.ERROR) else Spacer(Modifier.size(24.dp))
                }
            }
        }
    }
}

/** What the step of [state] that is Android's says in place of its name: that it waits for the user, or is being cancelled (R6.5). */
@Composable
private fun systemStep(state: BuildState.Running, waiting: Boolean): String? = when {
    state.cancelling -> stringResource(R.string.step_cancelling)
    waiting -> stringResource(R.string.step_waiting_for_you)
    else -> null
}

/** The app [name] with its launcher icon, which is loaded again for another [version]. */
@Composable
private fun AppRow(
    name: String,
    packageName: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    summaryColor: Color? = null,
    version: Any? = null,
    trailing: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, packageName, version) {
        value = withContext(Dispatchers.IO) { InstalledApps.icon(context, packageName) }.asImageBitmap()
    }
    SettingsItem(
        name,
        modifier,
        summary = summary,
        summaryColor = summaryColor,
        container = MaterialTheme.colorScheme.surfaceContainerHigh,
        // The space is kept while it loads, so the name doesn't move.
        leading = { Box(Modifier.size(40.dp)) { icon?.let { Image(it, contentDescription = null, Modifier.fillMaxSize()) } } },
        trailing = trailing,
    )
}

/** What rebuilding does to the app [name], which is open while its Settings ask for it (R11.11). */
@Composable
private fun RebuildText(name: String) = Explanation(stringResource(R.string.rebuild_page_text, name))

/** What a step means or what to do about it, under or beside what it is about. */
@Composable
private fun Explanation(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun ConfirmationRow(done: Boolean) = StepLine(stringResource(R.string.stage_confirmation), if (done) StepState.DONE else StepState.CURRENT)

/** The buttons of [state], one row at every step of a build, so the sheet or popup keeps its height (R6.5). */
@Composable
private fun BuildButtons(
    state: BuildState,
    popup: Boolean,
    waiting: Boolean,
    openPermission: (() -> Unit)?,
    actions: BuildActions,
    onOpen: (String) -> Unit,
    onConfirm: () -> Unit,
) {
    when (state) {
        is BuildState.Confirming -> {
            TextButton(onClick = actions::cancel) { Text(stringResource(R.string.action_cancel)) }
            MainButton(R.string.action_rebuild, popup, onConfirm)
        }
        is BuildState.Running -> {
            // While the system is in charge, Cancel waits until the user has left its screen unfinished, if there is one.
            TextButton(onClick = actions::cancel, enabled = !state.withSystem || waiting || state.agreed && !state.cancelling) { Text(stringResource(R.string.action_cancel)) }
            AnimatedVisibility(waiting, enter = fadeIn(), exit = fadeOut()) { MainButton(R.string.action_show_installer, popup, actions::showInstaller) }
        }
        is BuildState.Done -> {
            TextButton(onClick = actions::dismiss) { Text(stringResource(R.string.action_done)) }
            MainButton(R.string.action_open, popup) { onOpen(state.record.packageName) }
        }
        is BuildState.BatchDone -> if (state.batch.apps.any { it.canTryAgain }) {
            TextButton(onClick = actions::dismiss) { Text(stringResource(R.string.action_done)) }
            if (state.offerSystemInstaller) SystemInstallerButton(actions)
            MainButton(R.string.action_try_again, popup) { actions.retry() }
        } else {
            MainButton(R.string.action_done, popup, actions::dismiss)
        }
        BuildState.NeedsUnknownSources -> {
            TextButton(onClick = actions::cancel) { Text(stringResource(R.string.action_cancel)) }
            MainButton(R.string.action_open_settings, popup) { openPermission?.invoke() }
        }
        is BuildState.Failed -> {
            TextButton(onClick = actions::dismiss) { Text(stringResource(R.string.action_close)) }
            // Trying again fails the same way every time: Fix is the way forward, when Shrimpl can do it.
            if (state.otherKey) {
                if (state.canFix) MainButton(R.string.action_fix, popup, actions::fixFailed)
            } else {
                if (state.offerSystemInstaller) SystemInstallerButton(actions)
                MainButton(R.string.action_try_again, popup) { actions.retry() }
            }
        }
    }
}

/** Goes on with the system installer where the chosen method stopped working (R6.2). */
@Composable
private fun SystemInstallerButton(actions: BuildActions) =
    TextButton(onClick = { actions.retry(withSystemInstaller = true) }) { Text(stringResource(R.string.action_use_system_installer)) }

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
private fun StageRow(stage: BuildStage, current: BuildStage?, label: String? = null) = StepLine(
    label ?: stageName(stage),
    when {
        current == null || stage.ordinal > current.ordinal -> StepState.WAITING
        stage == current -> StepState.CURRENT
        else -> StepState.DONE
    },
)

@Composable
private fun stageName(stage: BuildStage): String = stringResource(
    when (stage) {
        BuildStage.RENDERING_ICON -> R.string.stage_rendering_icon
        BuildStage.BUILDING -> R.string.stage_building
        BuildStage.SIGNING -> R.string.stage_signing
        BuildStage.VERIFYING -> R.string.stage_verifying
        BuildStage.INSTALLING -> R.string.stage_installing
    },
)

/**
 * Whether the user has left the system's confirmation screen unfinished (R6.5), while it waits for
 * them. Shrimpl coming back to the front after that screen covered it counts once it has stayed in
 * front for [RETURN_MS]: approving also brings Shrimpl back, and the install that follows usually ends
 * the wait sooner. Staying in front for [UNCOVERED_MS] counts too, for a screen that never covers
 * Shrimpl (a window beside it). The screen opening, which takes a moment, doesn't count.
 */
@Composable
fun leftUnfinished(): Boolean {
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
