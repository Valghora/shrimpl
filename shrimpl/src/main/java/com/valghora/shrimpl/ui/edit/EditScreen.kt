package com.valghora.shrimpl.ui.edit

import android.icu.text.ListFormatter
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.runtime.R.string as MenuText
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.ui.common.ConfirmDialog
import com.valghora.shrimpl.ui.common.DialogBody
import com.valghora.shrimpl.ui.common.ActionButton
import com.valghora.shrimpl.ui.common.ActionButtons
import com.valghora.shrimpl.ui.common.PageScaffold
import com.valghora.shrimpl.ui.common.RemoveDialog
import com.valghora.shrimpl.ui.common.SideActionButton
import com.valghora.shrimpl.ui.common.Symbols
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
import com.valghora.shrimpl.ui.common.PageFocus
import com.valghora.shrimpl.ui.common.PageShortcutKeys
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.BackupButton
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.dataLater
import com.valghora.shrimpl.ui.common.showAppInfo
import com.valghora.shrimpl.ui.common.windowMenu
import com.valghora.shrimpl.ui.form.categoriesWithErrors
import com.valghora.shrimpl.ui.form.MenuArranging
import com.valghora.shrimpl.ui.form.MenuPages
import com.valghora.shrimpl.ui.form.rememberAppSettings
import com.valghora.shrimpl.ui.form.title
import com.valghora.shrimpl.ui.rememberPageMotion
import kotlinx.serialization.Serializable

// Invariant: these keys aren't private, as the saved back stack finds their serializers by reflection.

/** The edit page's categories. */
@Serializable
internal data object CategoriesKey : NavKey

/** One category's settings, over the categories. */
@Serializable
internal data class CategoryKey(val group: AppOptionGroup) : NavKey

/** What counts for all of the app's menus, over Menu or a search. */
@Serializable
internal data object MenuSettingsKey : NavKey

/** The open submenu of one of the app's menus, over Menu or a search. */
@Serializable
internal data object SubmenuKey : NavKey

/** What can be added to one of the app's menus, or [inSubmenu] to its open submenu, over the page of that. */
@Serializable
internal data class MenuAddKey(val inSubmenu: Boolean) : NavKey

/** Which buttons float over the page: Add, and Discard and Save. */
private data class Floating(val adds: Boolean, val saves: Boolean)

/**
 * A web app's settings (docs/SHRIMPL_SPEC.md R2.3): change, save as the next build, uninstall. They are two
 * levels, the categories and one category's settings, which slide as pages do (R1.1); what is changed on any
 * of them is one draft. Each new [request], the app's own (R11.11), goes back to the categories. [onBack] and [onClose]
 * are those of [PageTopBar]. [onBackup] opens the backup page (R11.12), given the app unless it isn't installed.
 */
@Composable
fun EditScreen(
    appId: String,
    request: String? = null,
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
    var confirmChange by rememberSaveable { mutableStateOf(false) }
    var confirmInstead by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    val updatedBy by model.updatedBy.collectAsStateWithLifecycle()
    val instead by model.instead.collectAsStateWithLifecycle()
    val away by model.away.collectAsStateWithLifecycle()
    val atHome by model.atHome.collectAsStateWithLifecycle()
    val takesShortcuts by model.takesShortcuts.collectAsStateWithLifecycle()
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

    val onLater: (String) -> Unit = { sharedMessages.show(dataLater(it)) }
    // R3.3: shown at once, as nothing is saved yet, and Undo hides them again.
    val showAll: () -> Unit = {
        model.showAllHidden()?.let { changes ->
            model.messages.show(AppMessage(Tone.SUCCESS, undo = { model.bringBack(changes) }) { it.getString(R.string.hidden_elements_shown) })
        }
    }
    val pages = rememberNavBackStack(CategoriesKey)
    val arranging = rememberSaveable(appId, saver = MenuArranging.Saver) { MenuArranging() }
    val menuPages = remember(pages, arranging) {
        // A page that is sliding away can still be selected on, as with a double click.
        val add = { page: NavKey -> if (pages.last() is CategoryKey || pages.last() == CategoriesKey) pages.add(page) }
        MenuPages(arranging, { add(MenuSettingsKey) }, { add(SubmenuKey) }, { add(MenuAddKey(inSubmenu = false)) })
    }
    val settings by rememberUpdatedState(
        rememberAppSettings(form, model::update, model::storedImage, current.appId to current.updatedAt, onShowAll = showAll, atHome = atHome, own = current.backend),
    )
    // R11.9: a submenu that isn't there any more, as the app put another in its place or its making was discarded, takes its pages with it.
    val gone = pages.any { it == SubmenuKey || it == MenuAddKey(inSubmenu = true) } && arranging.openIn(form.form.menu) == null
    LaunchedEffect(gone) {
        // A change made here can take a frame to come back in the draft.
        repeat(2) { withFrameNanos {} }
        if (gone) while (pages.last() is SubmenuKey || pages.last() is MenuAddKey) pages.removeAt(pages.lastIndex)
    }
    val open: (AppOptionGroup) -> Unit = { group ->
        while (pages.size > 1) pages.removeAt(pages.lastIndex)
        arranging.press = MenuPress.LINK
        pages.add(CategoryKey(group))
    }
    // Saved, so a request is answered once, not again when the window is recreated.
    var answered by rememberSaveable { mutableStateOf(request) }
    LaunchedEffect(request) {
        if (request == answered) return@LaunchedEffect
        answered = request
        while (pages.size > 1) pages.removeAt(pages.lastIndex)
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
            EditViewModel.SaveKind.TO_WINDOW, EditViewModel.SaveKind.TO_INSTALLED, EditViewModel.SaveKind.TO_BUILDER -> confirmChange = true
        }
    }
    // R1.1: from a category's settings, Ctrl+F goes back to the categories, over which the search is. Ctrl+S is Save, while
    // there is one.
    var toSearch by remember { mutableStateOf(false) }
    PageShortcutKeys(
        onSearch = {
            while (pages.size > 1) pages.removeAt(pages.lastIndex)
            toSearch = true
        },
        onSave = {
            if (dirty) save()
            dirty
        },
    )
    val awayNotes = listOfNotNull(away?.let { Notice(Notice.Kind.CAUTION, awayNote(it, instead)) })
    val useInstead = instead?.let { stringResource(R.string.action_build_with, nameOf(it)) to { confirmInstead = true } }
    val currentSave by rememberUpdatedState(save)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnClose by rememberUpdatedState(onClose)
    PageScaffold(
        model.messages,
        // Each page under it has its own, which slides with it.
        topBar = {},
        focus = focus,
        // R2.3: once something is changed, Discard and Save float at the bottom, where Create does.
        buttons = { paneWidth ->
            val adds = pages.last() == SubmenuKey || pages.last() == CategoryKey(AppOptionGroup.MENU) && settings.arrangesMenus
            ActionButtons(Floating(adds, dirty).takeIf { adds || dirty }, Modifier.atContentEnd(paneWidth).onFocusChanged { buttonsHaveFocus = it.hasFocus }) { shown ->
                if (shown.saves) SideActionButton(stringResource(R.string.action_discard)) { model.discard()?.let { changes -> model.messages.show(discardedMessage { model.bringBack(changes) }) } }
                if (shown.adds) ActionButton(stringResource(MenuText.site_menu_add), Symbols.Add, tonal = true) { if (pages.last() !is MenuAddKey) pages.add(MenuAddKey(inSubmenu = pages.last() == SubmenuKey)) }
                if (shown.saves) WithTooltip(stringResource(R.string.tooltip_save)) { ActionButton(stringResource(R.string.action_save), Symbols.Check, onClick = save) }
            }
        },
    ) {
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
                        settings = settings,
                        notes = when {
                            away != null -> awayNotes
                            installed == false -> listOf(Notice(Notice.Kind.INFO, stringResource(R.string.edit_not_installed)))
                            // R11.7: saving uninstalls the app first, which clears its site data.
                            otherKey -> listOf(Notice(Notice.Kind.CAUTION, stringResource(R.string.edit_other_key)))
                            else -> emptyList()
                        },
                        noteAction = useInstead,
                        messages = model.messages,
                        toSearch = toSearch,
                        onAtSearch = { toSearch = false },
                        menuPages = menuPages,
                        onOpen = open,
                        onBack = currentOnBack,
                        onClose = currentOnClose,
                    ) {
                        BackupButton { onBackup(appId.takeIf { installed != false }) }
                        // Invariant: the menu sits in a Box with its button, so it opens under the button. A
                        // DropdownMenu anchors to its parent, and in the bar's Row that is the whole bar
                        // (docs/BUILD_NOTES.md "Compose dropdown menus").
                        Box {
                            TooltipIconButton(stringResource(R.string.action_more), { menu = true }) {
                                Icon(Symbols.MoreVert, contentDescription = stringResource(R.string.action_more))
                            }
                            // R2.3: the home menu without Edit, and without Update: this page saves a rebuild
                            // instead. Until the install is checked it offers Rebuild and Remove.
                            val state = installed?.let { AppState.of(otherKey, it, updateAvailable = false, waiting = current.waits, away = away != null) } ?: AppState.NONE
                            val window = model.isDirect(current)
                            val doing = AppActions(
                                open = { model.open(context) },
                                edit = null,
                                rebuild = model::rebuild,
                                uninstall = { if (away != null) context.showAppInfo(current.packageName) else confirmUninstall = true },
                                fix = model::fix,
                                remove = { if (window) confirmRemove = true else model.remove(leave, onLater) },
                            )
                            val actions = if (window) windowMenu(doing, model::addShortcut.takeIf { takesShortcuts }) else appMenu(state, installed, doing)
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
                        notes = awayNotes,
                        noteAction = useInstead,
                        messages = model.messages,
                        settings = settings,
                        menuPages = menuPages,
                        focus = focus,
                        onBack = { pages.removeLastOrNull() },
                        onClose = currentOnClose,
                    )
                }
                entry<MenuSettingsKey> { MenuSettingsPage(settings, { pages.removeLastOrNull() }, currentOnClose) }
                entry<SubmenuKey> { SubmenuPage(settings, arranging, { pages.removeLastOrNull() }, currentOnClose) }
                entry<MenuAddKey> { key ->
                    // A new submenu opens in the place of this page.
                    val onSubmenu = { pages[pages.lastIndex] = SubmenuKey }
                    MenuAddPage(settings, arranging, key.inSubmenu, onSubmenu, { pages.removeLastOrNull() }, currentOnClose)
                }
            },
        )
    }

    if (confirmRebuild) {
        AlertDialog(
            onDismissRequest = { confirmRebuild = false },
            title = { Text(stringResource(R.string.rebuild_title, current.profile.name)) },
            text = { DialogBody { Text(stringResource(R.string.rebuild_text, current.profile.name)) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmRebuild = false
                    if (!model.save()) model.messages.show(AppMessage.fixFirst())
                }) { Text(stringResource(R.string.action_rebuild)) }
            },
            dismissButton = { TextButton(onClick = { confirmRebuild = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    val builder = context.container.backends.of(form.backend) as? BuildingBackend
    if (confirmChange && builder != null && !model.isDirect(current)) {
        BuildWithDialog(builder, current.profile.name, installed != false, builder.ref in updatedBy, model.lost(), onConfirm = {
            confirmChange = false
            if (!model.save()) model.messages.show(AppMessage.fixFirst())
        }, onDismiss = { confirmChange = false })
    } else if (confirmChange) {
        val toWindow = builder == null
        // R17.10: the user has to uninstall it first.
        val missing = away?.name?.takeIf { toWindow && installed != false }
        ConfirmDialog(
            title = stringResource(if (toWindow) R.string.change_to_web_title else R.string.change_to_native_title, current.profile.name),
            text = if (toWindow) changeToWebText(model.lost(), asks = installed != false, missing) else listOfNotNull(
                stringResource(R.string.change_to_native_text), builder?.let { lostWithText(it, model.lost()) },
            ).joinToString("\n\n"),
            action = stringResource(if (missing != null) R.string.action_open_settings else R.string.action_change),
            onConfirm = {
                confirmChange = false
                if (missing != null) context.showAppInfo(current.packageName) else if (toWindow) model.changeToWindow() else if (!model.save()) model.messages.show(AppMessage.fixFirst())
            },
            onDismiss = { confirmChange = false },
        )
    }
    instead?.takeIf { confirmInstead }?.let {
        BuildWithDialog(it, current.profile.name, installed != false, it.ref in updatedBy, model.lostWith(it), onConfirm = {
            confirmInstead = false
            model.buildWith(it.ref)
        }, onDismiss = { confirmInstead = false })
    }
    if (confirmRemove) {
        RemoveDialog(current.profile.name, onConfirm = {
            confirmRemove = false
            model.remove(leave, onLater)
        }, onDismiss = { confirmRemove = false })
    }
    if (confirmUninstall) {
        UninstallDialog(current.profile.name, onConfirm = { keep ->
            confirmUninstall = false
            model.uninstall(keep, leave)
        }, onDismiss = { confirmUninstall = false })
    }
    RecoveredAppsConfirmation(model.build)
    buildState?.let { state ->
        BuildSheet(state, model.build)
    }
}

/** "Changes discarded" (R2.3), with an Undo that runs [undo]. */
private fun discardedMessage(undo: () -> Unit) = AppMessage(Tone.SUCCESS, undo = undo) { it.getString(R.string.edit_discarded) }

/**
 * Asks before [builder] builds the app [name] in place of what did (R17.10). An [installed] copy survives that only if [sameKey]: it has the
 * builder's own. [lost] are its settings that this one doesn't follow.
 */
@Composable
private fun BuildWithDialog(
    builder: BuildingBackend, name: String, installed: Boolean, sameKey: Boolean, lost: List<AppOption>, onConfirm: () -> Unit, onDismiss: () -> Unit,
) {
    val its = nameOf(builder)
    val change = if (!installed) R.string.change_builder_text_new else if (sameKey) R.string.change_builder_text_same_key else R.string.change_builder_text
    ConfirmDialog(
        title = stringResource(R.string.change_builder_title, name, its),
        text = listOfNotNull(stringResource(change, its), lostWithText(builder, lost)).joinToString("\n\n"),
        action = stringResource(R.string.action_change),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** What the page calls [builder]: Shrimpl for the one in it, or the plugin's name. */
@Composable
private fun nameOf(builder: BuildingBackend) = builder.key.keptBy(LocalResources.current)

/** What the page of an app says whose plugin can't be used (R17.10), and that [instead], if any, can build it. */
@Composable
private fun awayNote(away: Away, instead: BuildingBackend?) = if (instead != null) stringResource(R.string.edit_plugin_gone_instead, away.name, nameOf(instead)) else stringResource(
    when (away.why) {
        Away.Why.GONE -> R.string.edit_plugin_gone
        Away.Why.NOT_ALLOWED, Away.Why.STOPPED -> R.string.edit_plugin_not_allowed
        Away.Why.TOO_NEW -> R.string.edit_plugin_needs_newer
    },
    away.name,
)

/**
 * What becomes of an installed app that is to open in a window (R2.3), a paragraph each: [lost] are its settings that a window can't have. The
 * plugin [missing], if any, would have to uninstall it.
 */
@Composable
private fun changeToWebText(lost: List<AppOption>, asks: Boolean, missing: String?): String {
    return listOfNotNull(
        stringResource(R.string.change_to_web_text),
        if (lost.isEmpty()) null else stringResource(R.string.change_to_web_lost, listed(lost)),
        if (missing != null) stringResource(R.string.change_to_web_missing, missing) else if (asks) stringResource(R.string.change_to_web_asks) else null,
    ).joinToString("\n\n")
}

/** That [builder] doesn't follow the settings [lost]; null when there are none. */
@Composable
private fun lostWithText(builder: BuildingBackend, lost: List<AppOption>): String? =
    if (lost.isEmpty()) null else stringResource(R.string.change_builder_lost, nameOf(builder), listed(lost))

/** The names of [settings] on the page, as the user's language lists them. */
@Composable
private fun listed(settings: List<AppOption>): String = ListFormatter.getInstance(LocalConfiguration.current.locales[0]).format(settings.map { stringResource(it.title) })
