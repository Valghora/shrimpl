package com.valghora.shrimpl.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.container
import com.valghora.shrimpl.ui.common.CenteredEmptyState
import com.valghora.shrimpl.ui.common.EmptyStateText
import com.valghora.shrimpl.ui.common.NewWebAppButton
import com.valghora.shrimpl.ui.common.PaneCard
import com.valghora.shrimpl.ui.common.PaneSide
import com.valghora.shrimpl.ui.common.PitchText
import com.valghora.shrimpl.ui.common.paneBackground
import com.valghora.shrimpl.ui.common.paneDirective
import com.valghora.shrimpl.ui.common.windowWidth
import com.valghora.shrimpl.ui.create.CreateScreen
import com.valghora.shrimpl.ui.edit.EditScreen
import com.valghora.shrimpl.ui.home.HomeScreen
import com.valghora.shrimpl.ui.settings.SettingsScreen
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.serialization.Serializable

// Destinations (docs/SHRIMPL_SPEC.md R2). The back stack is saved, so the open screen survives
// rotation, folding, resizing and process death.

/** The app list, the list pane in two panes. */
@Serializable
data object HomeKey : NavKey

// Edit, Create and Settings are detail panes: beside the list on wide windows, full screen otherwise.

/** A web app's settings. [request]: a value of its own for each time the app itself asks for them (R11.11). */
@Serializable
data class EditKey(val appId: String, val request: String? = null) : NavKey

/** The configuration page for a new web app. */
@Serializable
data object CreateKey : NavKey

/** Shrimpl's own settings, or the page of [plugin] under them (R17.9). [request]: a value of its own for each time something asks for that page. */
@Serializable
data class SettingsKey(val plugin: String? = null, val request: String? = null) : NavKey {
    companion object {
        /** The page of [plugin]. */
        fun of(plugin: String) = SettingsKey(plugin, UUID.randomUUID().toString())

        /** The page of the plugin whose signing key has no copy, where it is exported (R5.3); the settings themselves if there is none. */
        fun toBackUp(backends: Backends): SettingsKey = backends.toBackUp?.let { of(it.ref.id) } ?: SettingsKey()
    }
}

/**
 * Navigation 3 with Material's list-detail scene strategy (adaptive skill step 4): "My Apps" is
 * the list pane, and a web app's settings, a new web app or Shrimpl's settings the detail pane, side
 * by side when the window has room and one at a time otherwise. Each entry gets its own saved state
 * and ViewModels. [pages]: what keyboard shortcuts (R1.1, Tier 2 Keyboard_Shortcuts), notifications and
 * web apps open. [onBackup]: a page asks for the backup page (R11.12), of the app whose page it is, if any.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ShrimplNavigation(pages: Flow<NavKey>, onBackup: (appId: String?) -> Unit) {
    val backStack = rememberNavBackStack(HomeKey)
    // R1.1: the list pane is Material's 412 dp, three tiles across as on a phone, and the detail takes
    // the rest; an Extra-large window (a Googlebook's full screen) widens it to four tiles of the same
    // size, as the detail has room to spare beside its 720 dp column.
    val startInset = WindowInsets.safeDrawing.only(WindowInsetsSides.Start).asPaddingValues()
        .calculateStartPadding(LocalLayoutDirection.current)
    val windowWidth = windowWidth()
    val directive = paneDirective().copy(
        defaultPanePreferredWidth = startInset + if (windowWidth >= EXTRA_LARGE_WIDTH) WIDE_LIST_PANE_WIDTH else LIST_PANE_WIDTH,
        horizontalPartitionSpacerSize = PANE_GAP,
    )
    // Back closes what the detail pane shows, even when both panes stay on screen (Material's default
    // pops until the panes change, which would leave Shrimpl from two panes). The panes can't be
    // resized (R1.1).
    val listDetail = rememberListDetailSceneStrategy<NavKey>(
        backNavigationBehavior = BackNavigationBehavior.PopUntilContentChange,
        directive = directive,
    )
    // Two panes: both are cards on the window background.
    val twoPane = directive.maxHorizontalPartitions > 1
    val currentTwoPane by rememberUpdatedState(twoPane)
    val show: (NavKey) -> Unit = { key -> backStack.showDetail(key, replace = currentTwoPane) }

    // R3.5: a detail page has one to go back to only when another is under it: opened over it with one pane.
    val before: (NavKey) -> (() -> Unit)? = { key -> if (backStack.indexOf(key) > 1) ({ backStack.remove(key) }) else null }
    val close = { while (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }

    LaunchedEffect(backStack) {
        pages.collect { page -> show(page) }
    }
    // R2.3: Undo after an app's page was left with changes opens it again, and the page takes them.
    val container = LocalContext.current.container
    LaunchedEffect(backStack) {
        container.broughtBack.filterNotNull().collect { changes -> show(EditKey(changes.appId)) }
    }

    val motion = rememberPageMotion()
    NavDisplay(
        backStack = backStack,
        modifier = Modifier.background(paneBackground()),
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        sceneStrategies = listOf(listDetail),
        transitionSpec = { motion.forward },
        popTransitionSpec = { motion.back },
        predictivePopTransitionSpec = { motion.back },
        entryProvider = entryProvider {
            val listPane = ListDetailSceneStrategy.listPane(
                detailPlaceholder = {
                    PaneCard(twoPane, PaneSide.END) { DetailPlaceholder(onCreate = { show(CreateKey) }) }
                },
            )
            val detailPane = ListDetailSceneStrategy.detailPane()
            // A detail page beside the list slides in over the pane's last page (R1.1).
            val detailCard: @Composable (@Composable () -> Unit) -> Unit = { page ->
                PaneCard(twoPane, PaneSide.END) { SlideInOnce(twoPane, motion.swap, page) }
            }
            entry<HomeKey>(metadata = listPane) {
                PaneCard(twoPane, PaneSide.START) {
                    val detail = backStack.lastOrNull()
                    HomeScreen(
                        selected = (detail as? EditKey)?.appId?.takeIf { twoPane },
                        // Beside the detail pane, the list's button shows only while the detail holds
                        // settings; the empty detail pane and the configuration page have their own.
                        showCreateButton = !twoPane || detail is EditKey || detail is SettingsKey,
                        onCreate = { show(CreateKey) },
                        onSettings = { show(SettingsKey()) },
                        onPlugin = { show(SettingsKey.of(it)) },
                        onEdit = { appId -> show(EditKey(appId)) },
                    )
                }
            }
            // One entry for each app, so asking for it in the app keeps the page and its unsaved changes.
            entry<EditKey>(clazzContentKey = { key -> "edit-${key.appId}" }, metadata = { detailPane }) { key ->
                detailCard {
                    EditScreen(
                        appId = key.appId,
                        request = key.request,
                        onBack = before(key),
                        onClose = close,
                        onBackup = onBackup,
                    )
                }
            }
            entry<CreateKey>(metadata = detailPane) {
                detailCard {
                    CreateScreen(
                        onBack = before(CreateKey),
                        onClose = close,
                        onBackUpKey = {
                            backStack.remove(CreateKey)
                            show(SettingsKey.toBackUp(container.backends))
                        },
                    )
                }
            }
            entry<SettingsKey>(clazzContentKey = { "settings" }, metadata = { detailPane }) { key ->
                detailCard {
                    SettingsScreen(onBack = before(key), onClose = close, onBackup = { onBackup(null) }, key.plugin, key.request)
                }
            }
        },
    )
}

/**
 * Shows [key] in the detail pane. With two panes ([replace]) it takes the place of whatever the
 * detail pane showed, so the list is always one Back away; with one pane it is pushed, unless it is
 * already on top. An app's page open under another one, which Settings opened over with one pane, comes to the
 * top as it is: opened twice, it would take two Backs to leave. Settings that are open stay on the page they show, unless [key] asks for one.
 */
private fun NavBackStack<NavKey>.showDetail(key: NavKey, replace: Boolean) {
    val top = lastOrNull()
    if (key is EditKey) removeAll { it != top && it is EditKey && it.appId == key.appId }
    if (key is SettingsKey) removeAll { it != top && it is SettingsKey }
    when {
        top == key -> Unit
        top is SettingsKey && key is SettingsKey -> if (key.request != null) set(lastIndex, key)
        replace && top != null && top != HomeKey -> set(lastIndex, key)
        top is EditKey && key is EditKey -> set(lastIndex, key)
        else -> add(key)
    }
}

/**
 * The detail pane before anything is opened in it: a one-line pitch when there are no web apps
 * yet, else a prompt to pick one. Both offer New app, the list's button being hidden meanwhile.
 */
@Composable
private fun DetailPlaceholder(onCreate: () -> Unit) {
    val records by LocalContext.current.container.store.records.collectAsStateWithLifecycle()
    val empty = records.isEmpty()
    CenteredEmptyState(below = { NewWebAppButton(onCreate) }) {
        if (empty) PitchText() else EmptyStateText(stringResource(R.string.home_pick_app))
    }
}

/** The gap between the two panes (Material's default spacer). */
private val PANE_GAP = 24.dp

/** Material's list pane width; with the card's 16 dp margin it fits three tiles of about 119 dp. */
private val LIST_PANE_WIDTH = 412.dp

/**
 * The list pane in an Extra-large window: four tiles of the same 119 dp. The detail pane keeps at
 * least 1020 dp, well past the settings' 720 dp column (R3.5).
 */
private val WIDE_LIST_PANE_WIDTH = 540.dp

/** Material's Extra-large width class; every Googlebook's full screen (1707 dp or more) is in it. */
private val EXTRA_LARGE_WIDTH = 1600.dp
