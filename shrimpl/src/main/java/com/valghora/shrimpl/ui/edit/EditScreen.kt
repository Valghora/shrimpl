package com.valghora.shrimpl.ui.edit

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.ui.common.LocalInPane
import com.valghora.shrimpl.ui.common.MainActionButton
import com.valghora.shrimpl.ui.common.UninstallDialog
import com.valghora.shrimpl.ui.common.AppMenu
import com.valghora.shrimpl.ui.common.AppMenuItem
import com.valghora.shrimpl.ui.common.AppActions
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.appMenu
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.PageTopBar
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.withoutBottom
import com.valghora.shrimpl.ui.form.ProfileFormFields
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.launch

/**
 * A web app's settings (docs/SHRIMPL_SPEC.md R2.3): change, save as the next build, uninstall. A
 * [colorRequest] opens the custom header color's dialog, once for each value (R11.11).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(appId: String, colorRequest: String? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val model = viewModel(key = "edit-$appId") { EditViewModel(context.container, appId) }
    val record by model.record.collectAsStateWithLifecycle()
    val draft by model.draft.collectAsStateWithLifecycle()
    val installed by model.installed.collectAsStateWithLifecycle()
    val otherKey by model.otherKey.collectAsStateWithLifecycle()
    val buildState by model.build.state.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val dirty by model.dirty.collectAsStateWithLifecycle()
    val removed by model.removed.collectAsStateWithLifecycle()
    var confirmUninstall by rememberSaveable { mutableStateOf(false) }
    var confirmRebuild by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val invalidMessage = stringResource(R.string.create_fix_fields)

    // R2.3: changes not saved are discarded on leaving the page (not when the window is only
    // recreated, by a rotation or resize, say).
    val activity = LocalActivity.current
    DisposableEffect(appId) {
        onDispose { if (activity?.isChangingConfigurations != true) model.reset() }
    }
    LifecycleResumeEffect(appId) {
        model.refresh()
        onPauseOrDispose {}
    }
    // R2.3: an app that leaves the list while its page is open (uninstalled or removed from home)
    // takes its page with it.
    LaunchedEffect(removed) {
        if (removed) onBack()
    }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            model.messageShown()
        }
    }

    val current = record
    val form = draft
    if (current == null || form == null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.edit_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val paneWidth = maxWidth
        val scroll = rememberScrollState()
        // R2.3: once something is changed, Save floats at the bottom with one pane, where Create does, and
        // sits in the bar before the menu beside the list.
        val saveFloats = !LocalInPane.current
        var saveHeight by remember { mutableIntStateOf(0) }
        // R11.10: live settings save at once; anything else asks before the rebuild.
        val save: () -> Unit = {
            when (model.saveKind()) {
                EditViewModel.SaveKind.INVALID -> scope.launch { snackbar.showSnackbar(invalidMessage) }
                EditViewModel.SaveKind.LIVE -> model.saveLive()
                EditViewModel.SaveKind.REBUILD -> confirmRebuild = true
            }
        }
        Scaffold(
            topBar = {
                PageTopBar(
                    title = current.profile.name,
                    paneWidth = paneWidth,
                    scroll = scroll,
                    floatingButton = false,
                    // Beside the list the arrow closes the detail pane (docs/DEVIATIONS.md).
                    navigation = {
                        TooltipIconButton(stringResource(R.string.action_back), onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    actions = {
                        if (dirty && !saveFloats) {
                            Button(onClick = save, shape = AppShapes.Control, modifier = Modifier.padding(end = 4.dp)) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                Text(stringResource(R.string.action_save))
                            }
                        }
                        // Invariant: the menu sits in a Box with its button, so it opens under the button. A
                        // DropdownMenu anchors to its parent; in the bar's Row that is the whole bar, which put
                        // the menu at the bar's start (found on a device, 2026-11-03).
                        Box {
                            TooltipIconButton(stringResource(R.string.action_more), { menu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.action_more))
                            }
                            // R2.3: the home menu without Edit, and without Update: this page saves a rebuild
                            // instead. Until the install is checked it offers Rebuild and Remove.
                            val state = installed?.let { AppState.of(otherKey, it, updateAvailable = false) } ?: AppState.NONE
                            val actions = appMenu(
                                state,
                                installed,
                                AppActions(
                                    open = { InstalledApps.open(context, current.packageName) },
                                    edit = null,
                                    rebuild = model::rebuild,
                                    uninstall = { confirmUninstall = true },
                                    fix = model::fix,
                                    remove = { model.remove(onBack) },
                                ),
                            )
                            AppMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                actions.forEach { (label, action) ->
                                    AppMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                        menu = false
                                        action()
                                    })
                                }
                            }
                        }
                    },
                )
            },
            floatingActionButton = {
                if (dirty && saveFloats) {
                    MainActionButton(stringResource(R.string.action_save), Icons.Filled.Check, save, Modifier.onSizeChanged { saveHeight = it.height })
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Box(Modifier.padding(padding.withoutBottom()).fillMaxSize()) {
                ProfileFormFields(
                    draft = form,
                    onChange = model::update,
                    hints = emptyMap(),
                    notes = when {
                        installed == false -> listOf(Notice(Notice.Kind.INFO, stringResource(R.string.edit_not_installed)))
                        // R11.7: saving uninstalls the app first, which clears its site data.
                        otherKey -> listOf(Notice(Notice.Kind.CAUTION, stringResource(R.string.edit_other_key)))
                        else -> emptyList()
                    },
                    storedImage = model::storedImage,
                    storedVersion = record?.let { it.appId to it.updatedAt },
                    bottomInset = padding.calculateBottomPadding(),
                    scrollState = scroll,
                    floatingButton = false,
                    buttonHeight = if (dirty) with(LocalDensity.current) { saveHeight.toDp() } else 0.dp,
                    colorRequest = colorRequest,
                )
            }
        }
    }

    if (confirmRebuild) {
        AlertDialog(
            onDismissRequest = { confirmRebuild = false },
            title = { Text(stringResource(R.string.rebuild_title, current.profile.name)) },
            text = { Text(stringResource(R.string.rebuild_text, current.profile.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRebuild = false
                    if (!model.save()) scope.launch { snackbar.showSnackbar(invalidMessage) }
                }) { Text(stringResource(R.string.action_rebuild)) }
            },
            dismissButton = { TextButton(onClick = { confirmRebuild = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (confirmUninstall) {
        UninstallDialog(current.profile.name, onConfirm = { keep ->
            confirmUninstall = false
            model.uninstall(keep, onBack)
        }, onDismiss = { confirmUninstall = false })
    }
    RecoveredAppsConfirmation(model.build)
    buildState?.let { state ->
        BuildSheet(
            state = state,
            onCancel = model.build::cancel,
            onShowInstaller = model.build::showInstaller,
            onRetry = model.build::retry,
            onFix = model.build::fixFailed,
            onOpen = { InstalledApps.open(context, it) },
            onDone = model.build::dismiss,
        )
    }
}
