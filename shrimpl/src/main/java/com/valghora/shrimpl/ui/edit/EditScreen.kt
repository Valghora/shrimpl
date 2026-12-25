package com.valghora.shrimpl.ui.edit

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.ui.common.MainActionButton
import com.valghora.shrimpl.ui.common.UninstallDialog
import com.valghora.shrimpl.ui.common.AppMenu
import com.valghora.shrimpl.ui.common.AppMenuItem
import com.valghora.shrimpl.ui.common.AppActions
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.appMenu
import com.valghora.shrimpl.ui.common.atContentEnd
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.LocalMessages
import com.valghora.shrimpl.ui.common.MessageHost
import com.valghora.shrimpl.ui.common.NEW_APP_BUTTON_HEIGHT
import com.valghora.shrimpl.ui.common.PageFocus
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.BackupButton
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.form.categoriesWithErrors
import com.valghora.shrimpl.ui.form.rememberAppSettings
import com.valghora.shrimpl.ui.rememberPageMotion
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.serialization.Serializable

/**
 * What a web app asked to edit here (R11.11): its header color, whose dialog opens in Page, or its icon, in
 * General. [token] is a value of its own for each time it asks.
 */
@Serializable
data class EditRequest(val token: String, val headerColor: Boolean) {
    internal val category get() = if (headerColor) AppOptionGroup.PAGE else AppOptionGroup.GENERAL
}

// Invariant: these keys aren't private, as the saved back stack finds their serializers by reflection.

/** The edit page's categories. */
@Serializable
internal data object CategoriesKey : NavKey

/** One category's settings, over the categories. */
@Serializable
internal data class CategoryKey(val group: AppOptionGroup) : NavKey

/**
 * A web app's settings (docs/SHRIMPL_SPEC.md R2.3): change, save as the next build, uninstall. They are two
 * levels, the categories and one category's settings, which slide as pages do (R1.1); what is changed on any
 * of them is one draft. A [request] opens its category, once. [onBack] and [onClose]
 * are those of [PageTopBar]. [onBackup] opens the backup page (R11.12), given the app when it is installed.
 */
@Composable
fun EditScreen(
    appId: String,
    request: EditRequest? = null,
    onBack: (() -> Unit)?,
    onClose: () -> Unit,
    onBackup: (appId: String?) -> Unit,
) {
    val leave = onBack ?: onClose
    val context = LocalContext.current
    val model = viewModel(key = "edit-$appId") { EditViewModel(context.container, appId) }
    val record by model.record.collectAsStateWithLifecycle()
    val draft by model.draft.collectAsStateWithLifecycle()
    val installed by model.installed.collectAsStateWithLifecycle()
    val otherKey by model.otherKey.collectAsStateWithLifecycle()
    val buildState by model.build.state.collectAsStateWithLifecycle()
    val removed by model.removed.collectAsStateWithLifecycle()
    var confirmUninstall by rememberSaveable { mutableStateOf(false) }
    var confirmRebuild by rememberSaveable { mutableStateOf(false) }
    var menu by rememberSaveable { mutableStateOf(false) }

    // R2.3: changes not saved are discarded on leaving the page (not when the window is only
    // recreated, by a rotation or resize, say), which the screen in front says. With the app gone from the
    // list there is nothing to bring them back to.
    val activity = LocalActivity.current
    val sharedMessages = LocalMessages.current
    DisposableEffect(appId) {
        onDispose {
            val left = if (activity?.isChangingConfigurations == true) null else model.discard()
            val listed = { context.container.store.get(appId) != null }
            if (left != null && listed()) {
                sharedMessages.show(discardedMessage { if (listed()) context.container.broughtBack.value = left })
            }
        }
    }
    LaunchedEffect(model) {
        context.container.broughtBack.collect { changes ->
            if (changes == null || changes.appId != appId) return@collect
            model.bringBack(changes)
            context.container.broughtBack.compareAndSet(changes, null)
        }
    }
    // Save and Discard go once there is nothing to save. The page takes the focus before they do (R1.1).
    val focus = remember { PageFocus() }
    var buttonsHaveFocus by remember { mutableStateOf(false) }
    var dirty by remember(model) { mutableStateOf(model.dirty.value) }
    LaunchedEffect(model) {
        model.dirty.collect { next ->
            if (!next && buttonsHaveFocus) focus.hold()
            dirty = next
        }
    }
    LifecycleResumeEffect(appId) {
        model.refresh()
        onPauseOrDispose {}
    }
    // R2.3: an app that leaves the list while its page is open (uninstalled or removed from home)
    // takes its page with it.
    LaunchedEffect(removed) {
        if (removed) leave()
    }
    val current = record
    val form = draft
    if (current == null || form == null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.edit_missing), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    // Saved, so a request opens its category once, not again when the window is recreated.
    var answered by rememberSaveable { mutableStateOf(request?.token) }
    var openColor by rememberSaveable { mutableStateOf(request?.headerColor == true) }
    val pages = rememberNavBackStack(*listOfNotNull(CategoriesKey, request?.let { CategoryKey(it.category) }).toTypedArray())
    val open: (AppOptionGroup) -> Unit = { group ->
        while (pages.size > 1) pages.removeAt(pages.lastIndex)
        pages.add(CategoryKey(group))
    }
    LaunchedEffect(request) {
        if (request == null || request.token == answered) return@LaunchedEffect
        answered = request.token
        openColor = request.headerColor
        if (pages.last() != CategoryKey(request.category)) open(request.category)
    }
    // R11.10: live settings save at once; anything else asks before the rebuild.
    val save: () -> Unit = {
        when (model.saveKind()) {
            EditViewModel.SaveKind.INVALID -> {
                model.messages.show(AppMessage.fixFirst())
                // What needs fixing may be in a category that isn't on screen.
                val wrong = categoriesWithErrors(form.form)
                if (wrong.none { pages.last() == CategoryKey(it) }) wrong.firstOrNull()?.let(open)
            }
            EditViewModel.SaveKind.LIVE -> model.saveLive()
            EditViewModel.SaveKind.REBUILD -> confirmRebuild = true
        }
    }
    // R3.3: shown at once, as nothing is saved yet, and Undo hides them again.
    val showAll: () -> Unit = {
        model.showAllHidden()?.let { changes ->
            model.messages.show(AppMessage(Tone.SUCCESS, undo = { model.bringBack(changes) }) { it.getString(R.string.hidden_elements_shown) })
        }
    }
    val currentSave by rememberUpdatedState(save)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnClose by rememberUpdatedState(onClose)
    BoxWithConstraints(Modifier.fillMaxSize().then(focus.modifier)) {
        val paneWidth = maxWidth
        var saveHeight by remember { mutableIntStateOf(0) }
        Scaffold(
            // R2.3: once something is changed, Discard and Save float at the bottom, where Create does.
            floatingActionButton = {
                if (dirty) {
                    SaveButtons(
                        onDiscard = { model.discard()?.let { changes -> model.messages.show(discardedMessage { model.bringBack(changes) }) } },
                        onSave = save,
                        modifier = Modifier.atContentEnd(paneWidth).onSizeChanged { saveHeight = it.height }.onFocusChanged { buttonsHaveFocus = it.hasFocus },
                    )
                }
            },
            snackbarHost = { MessageHost(model.messages, focus = focus) },
        ) { padding ->
            val bottomInset by rememberUpdatedState(padding.calculateBottomPadding())
            val buttonHeight = with(LocalDensity.current) { if (dirty) saveHeight.toDp() else 0.dp }
            val currentButtonHeight by rememberUpdatedState(buttonHeight)
            val motion = rememberPageMotion()
            // Save and the messages stay in place while the pages under them slide.
            NavDisplay(
                backStack = pages,
                onBack = { pages.removeLastOrNull() },
                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
                transitionSpec = { motion.forward },
                popTransitionSpec = { motion.back },
                predictivePopTransitionSpec = { motion.back },
                entryProvider = entryProvider {
                    entry<CategoriesKey> {
                        CategoriesPage(
                            title = record?.profile?.name.orEmpty(),
                            settings = rememberAppSettings(draft ?: form, model::update, model::storedImage, record?.let { it.appId to it.updatedAt }, onShowAll = showAll),
                            notes = when {
                                installed == false -> listOf(Notice(Notice.Kind.INFO, stringResource(R.string.edit_not_installed)))
                                // R11.7: saving uninstalls the app first, which clears its site data.
                                otherKey -> listOf(Notice(Notice.Kind.CAUTION, stringResource(R.string.edit_other_key)))
                                else -> emptyList()
                            },
                            messages = model.messages,
                            onOpen = open,
                            onBack = currentOnBack,
                            onClose = currentOnClose,
                            bottomInset = bottomInset,
                            buttonHeight = currentButtonHeight,
                        ) {
                            BackupButton { onBackup(appId.takeIf { installed == true }) }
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
                                        remove = { model.remove(leave) },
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
                        }
                    }
                    entry<CategoryKey> { key ->
                        CategoryPage(
                            group = key.group,
                            settings = rememberAppSettings(
                                draft ?: form, model::update, model::storedImage, record?.let { it.appId to it.updatedAt },
                                openColor = openColor, onColorOpened = { openColor = false }, onShowAll = showAll,
                            ),
                            onBack = { pages.removeLastOrNull() },
                            onClose = currentOnClose,
                            bottomInset = bottomInset,
                            buttonHeight = currentButtonHeight,
                        )
                    }
                },
            )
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
                    if (!model.save()) model.messages.show(AppMessage.fixFirst())
                }) { Text(stringResource(R.string.action_rebuild)) }
            },
            dismissButton = { TextButton(onClick = { confirmRebuild = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    if (confirmUninstall) {
        UninstallDialog(current.profile.name, onConfirm = { keep ->
            confirmUninstall = false
            model.uninstall(keep, leave)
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

/** "Changes discarded" (R2.3), with an Undo that runs [undo]. */
private fun discardedMessage(undo: () -> Unit) = AppMessage(Tone.SUCCESS, undo = undo) { it.getString(R.string.edit_discarded) }

/** Discard, a text button as in a web app's own Settings (docs/TEMPLATE_SPEC.md T5.13), and Save after it. */
@Composable
private fun SaveButtons(onDiscard: () -> Unit, onSave: () -> Unit, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = onDiscard,
            modifier = Modifier.heightIn(min = NEW_APP_BUTTON_HEIGHT),
            shape = AppShapes.Control,
            contentPadding = PaddingValues(horizontal = 20.dp),
        ) { Text(stringResource(R.string.action_discard)) }
        MainActionButton(stringResource(R.string.action_save), Icons.Filled.Check, onSave)
    }
}
