package com.valghora.shrimpl.ui.rebuild

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.build.WebAppFactory
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.ui.common.BuildKind
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.LocalMessages
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The rebuild page (docs/SHRIMPL_SPEC.md R11.11), over whatever screen Shrimpl shows: the build sheet,
 * whose first step waits for the user. [onLeave]: it closed without a rebuild, so the app it was opened
 * from comes back. Once the app is rebuilt it opens again by itself.
 */
@Composable
fun RebuildPage(model: RebuildViewModel, onLeave: () -> Unit) {
    val context = LocalContext.current
    val state by model.state.collectAsStateWithLifecycle()
    val latestOnLeave by rememberUpdatedState(onLeave)
    LaunchedEffect(model) { model.left.collect { latestOnLeave() } }
    val messages = LocalMessages.current
    LaunchedEffect(model, messages) { model.refused.collect(messages::show) }
    RecoveredAppsConfirmation(model.build)

    val shown = state ?: return
    val done = shown as? BuildState.Done
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Android lets Shrimpl open the app only while it is in front, where it is back a moment after the
    // system's installer. A user who went elsewhere meanwhile isn't pulled away: the page offers Open.
    var offersOpen by remember(done) { mutableStateOf(false) }
    if (done != null) {
        LaunchedEffect(done) {
            val inFront = withTimeoutOrNull(RETURN_MS) { lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) } } != null
            if (inFront && InstalledApps.open(context, done.record.packageName)) model.finished() else offersOpen = true
        }
    }
    BuildSheet(
        state = if (done == null || offersOpen) shown else BuildState.Running(WebAppFactory.Stage.INSTALLING, done.record.profile.name, BuildKind.UPDATE),
        fromApp = true,
        onCancel = model::cancel,
        onConfirm = model::confirm,
        onShowInstaller = model.build::showInstaller,
        onRetry = model.build::retry,
        onFix = model.build::fixFailed,
        onOpen = {
            InstalledApps.open(context, it)
            model.finished()
        },
        onDone = { if (done == null) model.cancel() else model.finished() },
    )
}

private const val RETURN_MS = 3000L
