package com.valghora.shrimpl.ui.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.profile.resolvedIconForeground
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.windows.ClosedWindows
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.data.InstalledApp
import com.valghora.shrimpl.sites.ClosedApps
import com.valghora.shrimpl.sites.ClosedWindowsNotification
import com.valghora.shrimpl.ui.common.BUTTON_MARGIN
import com.valghora.shrimpl.ui.common.DialogBody
import com.valghora.shrimpl.ui.common.LocalPageRoom
import com.valghora.shrimpl.ui.common.PageScaffold
import com.valghora.shrimpl.ui.common.RemoveDialog
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.UpdateIcon
import com.valghora.shrimpl.ui.common.buttonFade
import com.valghora.shrimpl.ui.common.homeFade
import com.valghora.shrimpl.ui.common.LONG_FADE
import com.valghora.shrimpl.ui.common.ScrollsClearOf
import com.valghora.shrimpl.ui.common.UninstallDialog
import com.valghora.shrimpl.ui.common.AppMenu
import com.valghora.shrimpl.ui.common.AppMenuItem
import com.valghora.shrimpl.ui.common.AppActions
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.appMenu
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import com.valghora.shrimpl.build.BuildState
import com.valghora.shrimpl.ui.common.COLLAPSE_DISTANCE
import com.valghora.shrimpl.ui.common.LocalBadgeTheme
import com.valghora.shrimpl.ui.common.CenteredEmptyState
import com.valghora.shrimpl.ui.common.EmptyStateText
import com.valghora.shrimpl.ui.common.LargeTitleBar
import com.valghora.shrimpl.ui.common.LocalInPane
import com.valghora.shrimpl.ui.common.MainActionButton
import com.valghora.shrimpl.ui.common.NEW_APP_BUTTON_HEIGHT
import com.valghora.shrimpl.ui.common.NewWebAppButton
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.BringNewMessage
import com.valghora.shrimpl.ui.common.LocalPageMessages
import com.valghora.shrimpl.ui.common.NOTICE_MARGIN
import com.valghora.shrimpl.ui.common.NoticeCard
import com.valghora.shrimpl.ui.common.NoticePresence
import com.valghora.shrimpl.ui.common.StayingMessageCard
import com.valghora.shrimpl.ui.common.rememberStayingMessage
import com.valghora.shrimpl.ui.common.focusStaysClearOf
import com.valghora.shrimpl.ui.common.rememberNoticePresence
import com.valghora.shrimpl.ui.common.PitchText
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.WithTooltip
import com.valghora.shrimpl.ui.common.asHeading
import com.valghora.shrimpl.ui.common.badgeColors
import com.valghora.shrimpl.ui.common.isMediumWidth
import com.valghora.shrimpl.ui.common.windowMenu
import com.valghora.shrimpl.ui.common.showAppInfo
import com.valghora.shrimpl.ui.common.withoutBottom
import com.valghora.shrimpl.ui.icons.AdaptiveIcon
import com.valghora.shrimpl.ui.icons.rememberIconLayers
import com.valghora.shrimpl.ui.theme.AppShapes

/**
 * "My Apps" (docs/SHRIMPL_SPEC.md R2), the list pane of the list-detail layout. The list flows
 * into columns on wide windows (adaptive skill step 5), and each web app has a context menu on
 * right-click or long press (Tier 2 Context_Menus). [onPlugin] opens the page of a
 * plugin, such as the one where the signing key is imported (R5.2).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    selected: String?,
    showCreateButton: Boolean,
    onCreate: () -> Unit,
    onSettings: () -> Unit,
    onPlugin: (String) -> Unit,
    onEdit: (String) -> Unit,
) {
    val context = LocalContext.current
    // Read once here, not in each list item (jetpack-compose-performance skill: lazy layouts).
    val density = LocalDensity.current
    val store = context.container.store
    val model = viewModel { HomeViewModel(context.container) }
    val apps by model.apps.collectAsStateWithLifecycle()
    val records = apps.records
    val buildState by model.build.state.collectAsStateWithLifecycle()
    val clickAction by model.clickAction.collectAsStateWithLifecycle()
    val resolveOnTap by model.resolveOnTap.collectAsStateWithLifecycle()
    val updates by model.updates.collectAsStateWithLifecycle()
    val hapticFeedback by model.hapticFeedback.collectAsStateWithLifecycle()
    val badgeTheme by model.badgeTheme.collectAsStateWithLifecycle()
    val layout by model.layout.collectAsStateWithLifecycle()
    val tiles = layout == HomeLayout.TILES
    val installed = apps.installed
    val otherKey = apps.otherKey
    val outdated = apps.outdated
    // R11.14: as the one below, of apps another Shrimpl built.
    val migrateNoticeDismissed by model.migrateNoticeDismissed.collectAsStateWithLifecycle()
    val migrateNotice = rememberNoticePresence(
        apps.otherShrimpls.takeIf { others -> others.any { it.record.appId !in migrateNoticeDismissed } },
    )
    // R11.7: the notice shows until dismissed, and again when another such app turns up.
    val keyNoticeDismissed by model.keyNoticeDismissed.collectAsStateWithLifecycle()
    val keyNotice = rememberNoticePresence(otherKey.takeIf { !keyNoticeDismissed.containsAll(it) })
    // R17.10: one plugin at a time, as there is hardly ever more than one.
    val pluginNoticeDismissed by model.pluginNoticeDismissed.collectAsStateWithLifecycle()
    val pluginNotice = rememberNoticePresence(apps.awayNotices.firstOrNull { it.away.packageName !in pluginNoticeDismissed })
    // R14.4: a newer Shrimpl release, until dismissed.
    val updateNotice = rememberNoticePresence(updates.notice)
    val closed by model.closed.collectAsStateWithLifecycle()
    val closedNotice = rememberNoticePresence(closed)
    val toFix = apps.toFix
    var confirmUpdateAll by rememberSaveable { mutableStateOf(false) }
    val takeShortcuts by model.takeShortcuts.collectAsStateWithLifecycle()
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }
    // The apps to migrate, by ID.
    var confirmMigrate by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var confirmUninstall by rememberSaveable { mutableStateOf<String?>(null) }
    val inPane = LocalInPane.current
    // R2.1: with one pane the large title shrinks to the usual bar size as the list scrolls, as on the
    // settings pages; beside the detail pane it stays put while the list scrolls under it.
    val grid = rememberLazyGridState()
    val distance = with(density) { COLLAPSE_DISTANCE.toPx() }
    val collapsed by remember(grid, distance, inPane) {
        derivedStateOf {
            when {
                inPane -> 0f
                grid.firstVisibleItemIndex > 0 -> 1f
                else -> (grid.firstVisibleItemScrollOffset / distance).coerceIn(0f, 1f)
            }
        }
    }

    // R2.2: what's installed changes only outside Shrimpl (seen on resume), with the records, or when
    // a build or uninstall ends, so a running build's stages don't each read every app again.
    LifecycleResumeEffect(Unit) {
        model.refresh()
        onPauseOrDispose {}
    }
    val buildRunning = buildState is BuildState.Running
    // Also for how a run ended: one that fails at once can skip Running.
    LaunchedEffect(records, buildRunning, buildState.takeUnless { buildRunning }) { if (!buildRunning) model.refresh() }
    // R2.5: the Badge theme colors every status badge and row button below (badgeColors).
    CompositionLocalProvider(LocalBadgeTheme provides badgeTheme) {
        PageScaffold(
            model.messages,
            topBar = {
                LargeTitleBar(
                    title = stringResource(R.string.home_title),
                    collapsed = collapsed,
                    // No navigation: with the bar's own padding the title starts 16 dp in, over the rows' icons.
                    navigation = { Spacer(Modifier.width(4.dp)) },
                    actions = {
                        // R2.1: switches between rows and tiles; the choice is kept.
                        val switchLabel = stringResource(if (tiles) R.string.action_show_list else R.string.action_show_tiles)
                        TooltipIconButton(switchLabel, { model.setLayout(if (tiles) HomeLayout.LIST else HomeLayout.TILES) }) {
                            Icon(painterResource(if (tiles) R.drawable.ic_view_list else R.drawable.ic_view_tiles), contentDescription = switchLabel)
                        }
                        TooltipIconButton(stringResource(R.string.settings_title), onSettings, tooltip = stringResource(R.string.tooltip_settings)) {
                            Icon(Symbols.Settings, contentDescription = stringResource(R.string.settings_title))
                        }
                    },
                )
            },
            showsShared = true,
            alwaysFloats = true,
            buttons = {
                HomeFabColumn(
                    Modifier,
                    fixAll = toFix.size >= 2,
                    updateAll = outdated.size >= 2,
                    showCreateButton = showCreateButton,
                    onFixAll = { model.fix(toFix) },
                    onUpdateAll = { if (model.asksForEach(outdated)) confirmUpdateAll = true else model.updateAll(outdated) },
                    onCreate = onCreate,
                )
            },
        ) { padding ->
            // R1.7: a message that stays, over the notices, as it is about what the user has just done.
            val messages = requireNotNull(LocalPageMessages.current)
            val staying = rememberStayingMessage(messages) { it == null }
            if (records.isNotEmpty()) BringNewMessage(messages, staying) { grid.animateScrollToItem(0) }
            // Above the apps, or the empty state.
            val updateCard: @Composable (Modifier) -> Unit = { modifier ->
                val text = model.updateText
                val release = updateNotice.shown
                if (text != null && release != null) {
                    NoticeCard(
                        Notice(Notice.Kind.UPDATE, stringResource(text, release.version)),
                        updateNotice,
                        onDismiss = { model.dismissUpdate(release) },
                        modifier = modifier,
                        action = stringResource(R.string.action_update) to { model.installUpdate(release) },
                    )
                }
            }
            // R16.9: web apps that closed come before all else.
            val closedCard: @Composable (Modifier) -> Unit = { modifier ->
                closedNotice.shown?.let { shown ->
                    NoticeCard(
                        Notice(if (shown.again.isNotEmpty()) Notice.Kind.CAUTION else Notice.Kind.INFO, closedText(shown)),
                        closedNotice,
                        onDismiss = model::dismissClosed,
                        modifier = modifier,
                        action = if (shown.apps.isEmpty()) null else stringResource(R.string.action_reopen) to { model.reopen(context) },
                    )
                }
            }
            if (records.isEmpty()) {
                HomeEmptyState(inPane, padding) { updateCard(Modifier.padding(horizontal = 16.dp, vertical = NOTICE_MARGIN)) }
            } else if (apps.ready) {
                // R2.2: uninstalled apps sit at the bottom (in rows, under a "Not installed" label), each
                // group in name order.
                val (present, absent) = apps.byInstalled
                // R1.3: the apps fade out under the buttons and end above the fade.
                HomeGrid(
                    fade = homeFade(),
                    state = grid,
                    padding = padding,
                    tiles = tiles,
                    present = present,
                    absent = absent,
                    notice = listOf(MESSAGE to staying, CLOSED_NOTICE to closedNotice, UPDATE_NOTICE to updateNotice, MIGRATE_NOTICE to migrateNotice, PLUGIN_NOTICE to pluginNotice, OTHER_KEY_NOTICE to keyNotice)
                        .firstOrNull { (_, its) -> its.shown != null }?.first,
                    notices = { spacing ->
                        if (staying.shown != null) {
                            item(key = MESSAGE, span = { GridItemSpan(maxLineSpan) }, contentType = MESSAGE) {
                                StayingMessageCard(messages, staying, Modifier.padding(spacing).padding(top = NOTICE_MARGIN - LIST_TOP, bottom = NOTICE_MARGIN))
                            }
                        }
                        if (closedNotice.shown != null) {
                            item(key = CLOSED_NOTICE, span = { GridItemSpan(maxLineSpan) }, contentType = CLOSED_NOTICE) {
                                closedCard(Modifier.padding(spacing).padding(top = roomOver(staying), bottom = NOTICE_MARGIN))
                            }
                        }
                        if (updateNotice.shown != null) {
                            item(key = UPDATE_NOTICE, span = { GridItemSpan(maxLineSpan) }, contentType = UPDATE_NOTICE) {
                                updateCard(Modifier.padding(spacing).padding(top = roomOver(staying, closedNotice), bottom = NOTICE_MARGIN))
                            }
                        }
                        // R11.14: apps that another Shrimpl on this device built.
                        migrateNotice.shown?.let { others ->
                            item(key = MIGRATE_NOTICE, span = { GridItemSpan(maxLineSpan) }, contentType = MIGRATE_NOTICE) {
                                val over = roomOver(staying, closedNotice, updateNotice)
                                NoticeCard(
                                    Notice(Notice.Kind.INFO, migrateNotice(others)),
                                    migrateNotice,
                                    onDismiss = { model.dismissMigrateNotice(others.mapTo(mutableSetOf()) { it.record.appId }) },
                                    modifier = Modifier.padding(spacing).padding(top = over, bottom = NOTICE_MARGIN),
                                    action = stringResource(R.string.action_migrate) to { confirmMigrate = model.toMigrate(others) },
                                )
                            }
                        }
                        // R17.10: apps of a plugin that can't be used.
                        pluginNotice.shown?.let { its ->
                            item(key = PLUGIN_NOTICE, span = { GridItemSpan(maxLineSpan) }, contentType = PLUGIN_NOTICE) {
                                val over = roomOver(staying, closedNotice, updateNotice, migrateNotice)
                                NoticeCard(
                                    Notice(Notice.Kind.CAUTION, awayText(its)),
                                    pluginNotice,
                                    onDismiss = { model.dismissPluginNotice(its.away) },
                                    modifier = Modifier.padding(spacing).padding(top = over, bottom = NOTICE_MARGIN),
                                    action = if (its.away.why == Away.Why.NOT_ALLOWED) stringResource(R.string.action_open_settings) to { onPlugin(its.away.packageName) } else null,
                                )
                            }
                        }
                        // R11.6, R11.7: apps from a previous install, signed with a key Shrimpl no longer has.
                        if (keyNotice.shown != null) {
                            item(key = OTHER_KEY_NOTICE, span = { GridItemSpan(maxLineSpan) }, contentType = OTHER_KEY_NOTICE) {
                                val over = roomOver(staying, closedNotice, updateNotice, migrateNotice, pluginNotice)
                                NoticeCard(
                                    Notice(Notice.Kind.CAUTION, stringResource(R.string.other_key_notice)),
                                    keyNotice,
                                    onDismiss = { model.dismissKeyNotice(otherKey) },
                                    modifier = Modifier.padding(spacing).padding(top = over, bottom = NOTICE_MARGIN),
                                    action = stringResource(R.string.action_open_settings) to { toFix.firstOrNull()?.let { onPlugin(it.backend.id) } },
                                )
                            }
                        }
                    },
                ) { record ->
                    val app = installed[record.packageName]
                    val window = record.appId in apps.windows
                    val away = apps.away[record.appId]
                    AppItem(
                        tile = tiles,
                        record = record,
                        installed = app.takeUnless { window },
                        there = apps.isThere(record),
                        shortcut = { model.addShortcut(record) }.takeIf { window && record.backend in takeShortcuts },
                        window = window,
                        state = apps.states[record.appId] ?: AppState.NONE,
                        density = density,
                        loadImage = { file -> store.image(record.appId, file) },
                        selected = record.appId == selected,
                        clickAction = clickAction,
                        resolveOnTap = resolveOnTap,
                        hapticFeedback = hapticFeedback,
                        actions = AppActions(
                            open = { if (apps.isThere(record)) model.open(context, record) else onEdit(record.appId) },
                            edit = { onEdit(record.appId) },
                            rebuild = { model.rebuild(record) },
                            // R17.10: only Android can uninstall it now.
                            uninstall = { if (away != null) context.showAppInfo(record.packageName) else confirmUninstall = record.appId },
                            fix = { model.fix(listOf(record)) },
                            migrate = { confirmMigrate = model.toMigrate(apps.otherShrimpls.filter { it.record.appId == record.appId }) },
                            plugin = { if (away?.why == Away.Why.GONE) model.sayAway(record, away) else away?.let { onPlugin(it.packageName) } },
                            remove = { if (window) confirmRemove = record.appId else model.remove(record) },
                        ),
                    )
                }
            }
        }
    }

    confirmMigrate?.let { ids -> apps.otherShrimpls.filter { it.record.appId in ids } }?.takeIf { it.isNotEmpty() }?.let { others ->
        MigrateDialog(others, asks = model.asksForEach(others.map { it.record }), onConfirm = {
            confirmMigrate = null
            model.migrate(others)
        }, onDismiss = { confirmMigrate = null })
    }
    confirmUninstall?.let { appId -> records.firstOrNull { it.appId == appId } }?.let { record ->
        UninstallDialog(record.profile.name, onConfirm = { keep ->
            confirmUninstall = null
            model.uninstall(record, keep)
        }, onDismiss = { confirmUninstall = null })
    }
    confirmRemove?.let { appId -> records.firstOrNull { it.appId == appId } }?.let { record ->
        RemoveDialog(record.profile.name, onConfirm = {
            confirmRemove = null
            model.remove(record)
        }, onDismiss = { confirmRemove = null })
    }
    if (confirmUpdateAll) {
        UpdateAllDialog(outdated.size, onConfirm = {
            confirmUpdateAll = false
            model.updateAll(outdated)
        }, onDismiss = { confirmUpdateAll = false })
    }
    RecoveredAppsConfirmation(model.build)
    buildState?.let { state ->
        BuildSheet(state, model.build)
    }
}

/**
 * The apps as rows or [tiles] (R2.1, R2.6): [notices] first, across the grid, then the [present]
 * (installed) apps and the [absent] ones; in rows the absent ones sit under a "Not installed" label.
 * [notices] gets the space beside a notice, which keeps 16 dp from the window's edges, and [notice] is the key of the
 * first of them, if any. The apps fade out across the last [fade] of the window, if any.
 */
@Composable
private fun HomeGrid(
    fade: Dp,
    state: LazyGridState,
    padding: PaddingValues,
    tiles: Boolean,
    present: List<WebAppRecord>,
    absent: List<WebAppRecord>,
    notice: String?,
    notices: LazyGridScope.(spacing: PaddingValues) -> Unit,
    item: @Composable (WebAppRecord) -> Unit,
) {
    // Tiles sit 12 dp in from the sides; rows run edge to edge with their own inset.
    val gridInset = if (tiles) TILE_INSET else 0.dp
    // The space under a tile is the tile's own, and that around a notice the notice's: the grid's own would stay until a
    // notice that shrank away is gone, and then go at once.
    val gap = if (tiles) TILE_GAP else 0.dp
    val mediumWidth = isMediumWidth()
    // A grid holds on to the item at its top when another comes in above it, which would hide a notice that
    // turns up later. A list that wasn't scrolled stays at its top instead.
    val first = notice ?: (present.firstOrNull() ?: absent.firstOrNull())?.appId
    val lastFirst = remember { arrayOf(first) }
    SideEffect {
        if (first != lastFirst[0] && !state.canScrollBackward) state.requestScrollToItem(0)
        lastFirst[0] = first
    }
    // The sides keep clear of a side navigation bar or camera cutout (landscape phones), and
    // the bottom leaves room so the last card can scroll clear of the floating buttons and a message over them.
    val room = LocalPageRoom.current
    val density = LocalDensity.current
    val least = if (fade > 0.dp) fade else NO_BUTTONS_END
    val around = remember(padding, gridInset, gap, room, least, density) {
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = padding.calculateLeftPadding(layoutDirection) + gridInset
            override fun calculateRightPadding(layoutDirection: LayoutDirection) = padding.calculateRightPadding(layoutDirection) + gridInset
            override fun calculateTopPadding() = padding.calculateTopPadding() + LIST_TOP
            override fun calculateBottomPadding() = maxOf(least, with(density) { room.underMessage(density).toDp() }) - gap
        }
    }
    Box(Modifier.fillMaxSize()) {
        ScrollsClearOf(fade, room) {
            LazyVerticalGrid(
                modifier = Modifier.focusStaysClearOf(room, state),
                state = state,
                columns = GridCells.Adaptive(if (!tiles) MIN_CELL_WIDTH else if (mediumWidth) WIDE_MIN_TILE_WIDTH else MIN_TILE_WIDTH),
                contentPadding = around,
                horizontalArrangement = Arrangement.spacedBy(GRID_GAP),
            ) {
                notices(PaddingValues(horizontal = 16.dp - gridInset))
                val contentType = if (tiles) APP_TILE else APP_ROW
                items(present, key = { it.appId }, contentType = { contentType }) { item(it) }
                if (tiles) {
                    items(absent, key = { it.appId }, contentType = { contentType }) { item(it) }
                } else if (absent.isNotEmpty()) {
                    item(key = NOT_INSTALLED_LABEL, span = { GridItemSpan(maxLineSpan) }, contentType = NOT_INSTALLED_LABEL) {
                        Text(
                            stringResource(R.string.home_not_installed),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp).asHeading(),
                        )
                    }
                    items(absent, key = { it.appId }, contentType = { APP_ROW }) { item(it) }
                }
            }
        }
        if (fade > 0.dp) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(fade).buttonFade(MaterialTheme.colorScheme.surface, LONG_FADE))
        }
    }
}

/** The space over a notice: none under one of [others] that shows, as the space under that is over this one too, until that one leaves. */
@Composable
private fun roomOver(vararg others: NoticePresence<*>): Dp = animateDpAsState(if (others.any { it.holds }) 0.dp else NOTICE_MARGIN - LIST_TOP).value

/** What the notice of a plugin that can't be used says (R17.10). */
@Composable
private fun awayText(its: AwayApps) = pluralStringResource(
    when (its.away.why) {
        Away.Why.GONE -> when {
            its.away.keyCopied -> R.plurals.plugin_gone_notice
            its.canBuild -> R.plurals.plugin_gone_notice_instead
            else -> R.plurals.plugin_gone_notice_no_copy
        }
        Away.Why.NOT_ALLOWED, Away.Why.STOPPED -> R.plurals.plugin_not_allowed_notice
        Away.Why.TOO_NEW -> R.plurals.plugin_needs_newer_notice
    },
    its.apps, its.apps, its.away.name,
)

/** The system installer asks for each app, so Update all says so first and can be cancelled (R2.4). */
@Composable
private fun UpdateAllDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.update_all_title, count, count)) },
        text = { DialogBody { Text(stringResource(R.string.update_all_text)) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_update_all)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/**
 * No apps yet (R2.1), under a [notice], if any. Beside the detail pane ([inPane]) the title is in the middle of the whole
 * card, so it lines up with the detail pane's text; with one pane the title and pitch are centered together, as one block,
 * between the top bar and the top of the New app button.
 */
@Composable
private fun HomeEmptyState(inPane: Boolean, padding: PaddingValues, notice: @Composable () -> Unit) {
    if (inPane) {
        CenteredEmptyState(top = padding.calculateTopPadding(), notice = notice) {
            EmptyStateText(stringResource(R.string.home_empty_title), title = true)
        }
        return
    }
    val button = maxOf(LocalPageRoom.current.buttonHeight, NEW_APP_BUTTON_HEIGHT)
    CenteredEmptyState(Modifier.padding(padding.withoutBottom()), buttons = button + BUTTON_MARGIN + padding.calculateBottomPadding(), notice = notice) {
        Column(verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyStateText(stringResource(R.string.home_empty_title), title = true)
            PitchText()
        }
    }
}

/**
 * Fix all (R11.7) and Update all (R2.4), each for two or more apps, above New app, all the same width.
 * Beside the detail pane, New app shows only while the detail holds something else ([showCreateButton]);
 * the empty detail pane has its own.
 */
@Composable
private fun HomeFabColumn(
    modifier: Modifier,
    fixAll: Boolean,
    updateAll: Boolean,
    showCreateButton: Boolean,
    onFixAll: () -> Unit,
    onUpdateAll: () -> Unit,
    onCreate: () -> Unit,
) {
    Column(modifier.width(IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (fixAll) {
            MainActionButton(stringResource(R.string.action_fix_all), Symbols.Build, onClick = onFixAll, modifier = Modifier.fillMaxWidth(), secondary = true)
        }
        if (updateAll) {
            MainActionButton(
                stringResource(R.string.action_update_all), UpdateIcon, onClick = onUpdateAll,
                modifier = Modifier.fillMaxWidth(), secondary = true,
            )
        }
        if (showCreateButton) NewWebAppButton(onCreate, Modifier.fillMaxWidth(), fillWidth = true)
    }
}

/**
 * One web app, as a row or a tile (R2.1, R2.6). [there]: it can be opened, as it is [installed] or in a [window] of
 * Shrimpl's, whose menu can add its [shortcut].
 */
@Composable
private fun AppItem(
    tile: Boolean,
    record: WebAppRecord,
    installed: InstalledApp?,
    there: Boolean,
    window: Boolean,
    shortcut: (() -> Unit)?,
    state: AppState,
    density: Density,
    loadImage: (String) -> ByteArray,
    selected: Boolean,
    clickAction: ClickAction,
    resolveOnTap: Boolean,
    hapticFeedback: Boolean,
    actions: AppActions,
) {
    // The menu opens where the item was pressed, or from the keyboard at a row's ⋮ button.
    // Invariant: the menu keeps its place after it closes, so it doesn't jump while it fades out
    // (found on a device, docs/BUILD_NOTES.md "Compose dropdown menus").
    var menuOpen by remember { mutableStateOf(false) }
    var menuAt by remember { mutableStateOf(DpOffset.Zero) }
    val openMenu = { at: DpOffset ->
        menuAt = at
        menuOpen = true
    }
    val showOptions = stringResource(R.string.action_show_options)
    val showMenu = { at: Offset -> openMenu(with(density) { DpOffset(at.x.toDp(), at.y.toDp()) }) }
    val haptic = LocalHapticFeedback.current
    val vibrate = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    // A tap opens or edits the app, as chosen in Settings (R2.5), or with Resolve on tap does its
    // pending action (Migrate, Fix, Update or Reinstall), which one whose plugin is away has none of. Otherwise an uninstalled app, or one signed with another
    // key, does nothing on a tap, so it offers no tap to accessibility services either, and another Shrimpl's
    // app only opens, as it can't be edited here.
    val resolve = state.takeIf { resolveOnTap && it.menuLabel != null && (there || it == AppState.REINSTALL) }
    val onTap = when {
        resolve != null -> actions.pending(resolve)
        state == AppState.FIX || !there -> null
        clickAction == ClickAction.EDIT && state != AppState.MIGRATE -> actions.edit
        else -> actions.open
    }
    val tapLabel = resolve?.buttonLabel?.let { stringResource(it, record.profile.name) }
    val menuItems = if (window) windowMenu(actions, shortcut) else appMenu(state, there, actions)
    // Invariant: the anchor is an empty box at the pressed point. A dropdown menu opens below its anchor
    // and adds its offset to the anchor's bottom, so offsetting the menu itself put it far below a tile
    // (found on a device, docs/BUILD_NOTES.md "Compose dropdown menus").
    val menu: @Composable () -> Unit = {
        Box(Modifier.offset { IntOffset(menuAt.x.roundToPx(), menuAt.y.roundToPx()) }) {
            AppMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                menuItems.forEach { (label, action) ->
                    AppMenuItem(text = { Text(stringResource(label)) }, onClick = {
                        menuOpen = false
                        action()
                    })
                }
            }
        }
    }
    val status = state.status?.let { stringResource(it) }
    if (tile) {
        Box(Modifier.padding(bottom = TILE_GAP).opensMenu { openMenu(DpOffset(16.dp, 64.dp)) }) {
            AppTile(record, installed, there, state, loadImage, selected, Modifier.stopForTab(onTap == null).appGestures(record.appId, onTap, tapLabel, showOptions, hapticFeedback, showMenu, vibrate) { openMenu(DpOffset(16.dp, 64.dp)) })
            menu()
        }
        return
    }
    var optionsOpen by rememberSaveable { mutableStateOf(false) }
    Box(
        Modifier
            .opensMenu { optionsOpen = true }
            // The highlight sits 4 dp in from each side, so its rounded corners don't meet the edge.
            .padding(horizontal = ROW_INSET)
            // Borderless rows: the row's pill shows only as the press, hover and (in two panes)
            // selection highlight.
            .clip(AppShapes.Row)
            // The selected row takes the hover tint, not secondaryContainer, so its tonal Update button stays
            // visible on it.
            .background(if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = HOVER_ALPHA) else Color.Transparent)
            // In two panes the highlighted row is announced as selected.
            .semantics { if (selected) this.selected = true }
            .statusForAccessibility(status)
            .appGestures(record.appId, onTap, tapLabel, showOptions, hapticFeedback, showMenu, vibrate) { openMenu(DpOffset(24.dp, 48.dp)) },
    ) {
        Row(
            // With the inset, the icon is 16 dp from the edge and the ⋮ button's center 28 dp from it,
            // under the top bar's settings button (a top bar keeps 4 dp beside its 48 dp actions).
            Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 16.dp - ROW_INSET, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // R2.2: an uninstalled app is greyed out; its menus and buttons stay as they are.
            val greyed = !there
            Box(if (greyed) Modifier.greyedOut() else Modifier) { ItemIcon(record, installed, loadImage) }
            Column(Modifier.weight(1f)) {
                Text(record.profile.name, style = MaterialTheme.typography.titleMedium, modifier = if (greyed) Modifier.alpha(GREYED_ALPHA) else Modifier)
            }
            // R2.2: Migrate (R11.14), Fix (R11.7), Reinstall or Update (a newer template is bundled, R11.4), as its state says.
            actions.pending(state)?.let { RowActionButton(state, it, record.profile.name) }
            val label = stringResource(R.string.action_app_options, record.profile.name)
            Box {
                TooltipIconButton(label, { optionsOpen = true }) { Icon(Symbols.MoreVert, contentDescription = label) }
                AppMenu(expanded = optionsOpen, onDismissRequest = { optionsOpen = false }) {
                    menuItems.forEach { (option, action) ->
                        AppMenuItem(text = { Text(stringResource(option)) }, onClick = {
                            optionsOpen = false
                            action()
                        })
                    }
                }
            }
        }
        menu()
    }
}

/**
 * Accessibility services hear an app's [status] (null: none) as its row's or tile's state (R2.2,
 * R2.6): no text shows it, and the badge and row button don't say it.
 */
private fun Modifier.statusForAccessibility(status: String?): Modifier =
    if (status == null) this else semantics { stateDescription = status }

/** The Menu key or Shift+F10 on what has the focus in an app's row or tile opens its menu (R1.1), through [open]. */
private fun Modifier.opensMenu(open: () -> Unit): Modifier = onKeyEvent { event ->
    val asks = event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed
    if (asks && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) open()
    asks
}

/**
 * Makes a tile a stop for Tab [alone], without a tap that would make it one, so that the keyboard reaches its menu. A row
 * has its ⋮ button for that.
 */
@Composable
private fun Modifier.stopForTab(alone: Boolean): Modifier {
    if (!alone) return this
    val inputMode = LocalInputModeManager.current
    val interaction = remember { MutableInteractionSource() }
    return indication(interaction, ripple())
        // As a button is, by touch it is no target for focus.
        .focusProperties { canFocus = inputMode.inputMode == InputMode.Keyboard }
        .focusable(interactionSource = interaction)
}

/**
 * Right-click (secondary mouse button or two-finger trackpad tap) opens the menu at the pointer;
 * a long press opens it there too, and [onTap] (null: the item does nothing on a tap) runs on a tap,
 * named [tapLabel] for accessibility services when it isn't the usual open or edit. They get the
 * long press as "Show options", at [menuForAccessibility]. With [haptics] (the Haptic feedback setting,
 * R2.5) a long press vibrates as the menu opens, through [vibrate]; a right-click and an accessibility
 * action don't.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.appGestures(
    key: String,
    onTap: (() -> Unit)?,
    tapLabel: String?,
    showOptions: String,
    haptics: Boolean,
    showMenu: (Offset) -> Unit,
    vibrate: () -> Unit,
    menuForAccessibility: () -> Unit,
): Modifier = pointerInput(key) {
    awaitPointerEventScope {
        while (true) {
            // Before what follows sees the press, as that would take it for a tap.
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.firstOrNull()?.let { change ->
                    showMenu(change.position)
                    change.consume()
                }
            }
        }
    }
}.then(
    if (onTap == null) {
        Modifier
            .pointerInput(key, haptics) {
                detectTapGestures(onLongPress = {
                    if (haptics) vibrate()
                    showMenu(it)
                })
            }
            .semantics(mergeDescendants = true) { onLongClick(showOptions) { menuForAccessibility(); true } }
    } else {
        // combinedClickable vibrates for a long press itself, and only for the gesture.
        Modifier.combinedClickable(
            onClick = onTap,
            onClickLabel = tapLabel,
            onLongClickLabel = showOptions,
            onLongClick = menuForAccessibility,
            hapticFeedbackEnabled = haptics,
        )
    },
)

/**
 * A tile in the theme's container color (R2.6): the icon (56 dp) and the name. A badge on the icon
 * marks an app that needs something (R2.2's colors): two arrows in the theme's color (another Shrimpl's, R11.14), a red
 * wrench (signed with another key, R11.7), a green up arrow (a template update, R11.4), a yellow puzzle piece (its
 * plugin can't be used, R17.10) or a yellow replay (not installed); accessibility services
 * hear it as the tile's state.
 */
@Composable
private fun AppTile(
    record: WebAppRecord,
    installed: InstalledApp?,
    there: Boolean,
    state: AppState,
    loadImage: (String) -> ByteArray,
    selected: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val greyed = !there
    val status = state.status
    val tileColor = if (selected) colors.surfaceContainerHighest else colors.surfaceContainer
    val nameLines = if (LocalDensity.current.fontScale > 1f) 2 else 1
    Column(
        Modifier
            .clip(AppShapes.Item)
            .background(tileColor)
            .semantics { if (selected) this.selected = true }
            .statusForAccessibility(status?.let { stringResource(it) })
            .then(modifier)
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Box(if (greyed) Modifier.greyedOut() else Modifier) { ItemIcon(record, installed, loadImage, TILE_ICON_SIZE) }
            // The badge sits outside the dimmed icon, so a not-installed app's badge keeps its colors.
            if (state.icon != null && state.tone != null) {
                StatusBadge(state.icon, state.tone, tileColor, Modifier.align(Alignment.TopEnd))
            }
        }
        // With a larger font size a name may take a second line (R2.6); every tile then keeps two lines'
        // height so the tiles in a line match. Trimming the outer line spacing makes the space under the
        // name look like the 16 dp above the icon (TileNameTest).
        val nameStyle = MaterialTheme.typography.bodyMedium.copy(
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("", style = nameStyle, minLines = nameLines, modifier = Modifier.clearAndSetSemantics {})
            Text(
                record.profile.name,
                style = nameStyle,
                textAlign = TextAlign.Center,
                maxLines = nameLines,
                overflow = TextOverflow.Ellipsis,
                modifier = if (greyed) Modifier.alpha(GREYED_ALPHA) else Modifier,
            )
        }
    }
}

/**
 * A round badge on a tile's icon, ringed in the tile's color so it stands clear of the icon. The tile
 * states the status for accessibility services, so they skip the badge.
 */
@Composable
private fun StatusBadge(icon: ImageVector, tone: Tone, ring: Color, modifier: Modifier) {
    Box(
        modifier
            .offset(x = BADGE_OVERHANG, y = -BADGE_OVERHANG)
            .size(BADGE_SIZE)
            .border(BADGE_RING, ring, CircleShape)
            .padding(BADGE_RING)
            .background(badgeColors(tone).container, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = badgeColors(tone).content, modifier = Modifier.size(BADGE_SYMBOL)) }
}

@Composable
private fun ItemIcon(record: WebAppRecord, installed: InstalledApp?, loadImage: (String) -> ByteArray, size: Dp = ROW_ICON_SIZE) {
    if (installed != null) {
        // Drawn once per install off the main thread (InstalledApps.find); wrapping it is cheap.
        val bitmap = remember(installed.icon) { installed.icon.asImageBitmap() }
        Image(bitmap, contentDescription = null, modifier = Modifier.size(size))
        return
    }
    val layers by rememberIconLayers(record.icon, record.profile.iconBackground, record.profile.resolvedIconForeground, size, record.appId to record.updatedAt, loadImage)
    // The icon's space is kept while its layers load, so a row or tile doesn't grow when they arrive.
    Box(Modifier.size(size)) { layers?.let { AdaptiveIcon(it, CircleShape, size) } }
}

private val ROW_ICON_SIZE = 48.dp
private val TILE_ICON_SIZE = 56.dp

/** The narrowest a tile gets before the grid drops a column: three across on phones, even 360 dp ones. */
private val MIN_TILE_WIDTH = 100.dp

/**
 * The narrowest a tile gets in a Medium window or wider, so tiles stay near their phone width: three
 * across beside the detail pane (about 119 dp each, with 2 dp to spare), six across a window snapped
 * to half a laptop screen (about 850 dp), where 100 dp tiles would cut names short.
 */
private val WIDE_MIN_TILE_WIDTH = 118.dp

/** How far the tiles sit in from the sides of the list. */
private val TILE_INSET = 12.dp

/** The space between columns of rows or tiles. */
private val GRID_GAP = 8.dp

/** The space under a tile. */
private val TILE_GAP = 8.dp

/**
 * A tile's status badge (R2.6): 28 dp across with a 2 dp ring, large enough that its symbol reads at a
 * glance, overhanging the icon's corner by a quarter of its size so it covers little of the icon.
 */
private val BADGE_SIZE = 28.dp
private val BADGE_RING = 2.dp
private val BADGE_OVERHANG = 7.dp
private val BADGE_SYMBOL = 16.dp

/** How far each row's highlight sits in from the sides. */
private val ROW_INSET = 4.dp

/** The narrowest a web app item gets before the grid drops a column. */
private val MIN_CELL_WIDTH = 360.dp

/** The space under the last app beside a page whose button is New app's: the list has none, and doesn't fade. */
private val NO_BUTTONS_END = 168.dp

/** The space between the top bar and the first app. */
private val LIST_TOP = 8.dp

/** What the notice of [closed] web apps says (R16.9). */
@Composable
private fun closedText(closed: ClosedApps): String {
    val context = LocalContext.current
    val once = if (closed.why == ClosedWindows.Why.UPDATE) R.string.closed_for_update else R.string.closed_unexpectedly
    val again = if (closed.again.size > 1) R.string.closed_again else R.string.closed_again_one
    return listOf(once to closed.apps, again to closed.again).filter { (_, apps) -> apps.isNotEmpty() }
        .map { (text, apps) -> stringResource(text, ClosedWindowsNotification.namesOf(context, apps)) }.joinToString(". ")
}

private const val CLOSED_NOTICE = "closed-notice"
private const val MESSAGE = "message"
private const val MIGRATE_NOTICE = "migrate-notice"
private const val OTHER_KEY_NOTICE = "other-key-notice"
private const val PLUGIN_NOTICE = "plugin-notice"
private const val UPDATE_NOTICE = "update-notice"
private const val NOT_INSTALLED_LABEL = "not-installed-label"

/** The content types of web app rows and tiles, so the grid reuses rows for rows and tiles for tiles. */
private const val APP_ROW = "app-row"
private const val APP_TILE = "app-tile"

/** The dimming of an uninstalled app's name and icon: its name keeps 4.5:1 contrast in both themes. */
private const val GREYED_ALPHA = 0.65f

/** Drawn on the main thread only, so one paint serves every greyed-out icon. */
private val GREYED_PAINT = Paint().apply {
    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    alpha = GREYED_ALPHA
}

/** Draws its content without color and dimmed, as Material does for disabled content. */
private fun Modifier.greyedOut(): Modifier = drawWithContent {
    drawIntoCanvas { canvas ->
        canvas.saveLayer(size.toRect(), GREYED_PAINT)
        drawContent()
        canvas.restore()
    }
}

/**
 * A small icon-only row button (R2.2): 48 x 32 dp in a full 48 dp touch target, with a tooltip naming the
 * action, in its status's colors: Fix in red, Reinstall and a missing plugin in yellow, Update and Rebuild in green, Migrate in the theme's.
 * The symbol and colors are [state]'s, as on a tile's badge ([StatusBadge]), so a state looks the same
 * in both layouts. [state] is never [AppState.NONE].
 */
@Composable
private fun RowActionButton(state: AppState, onClick: () -> Unit, appName: String) {
    val label = stringResource(checkNotNull(state.buttonLabel), appName)
    val badge = badgeColors(checkNotNull(state.tone))
    val colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = badge.container, contentColor = badge.content)
    WithTooltip(label) {
        FilledTonalIconButton(
            onClick = onClick,
            shape = AppShapes.Control,
            colors = colors,
            modifier = Modifier.size(width = 48.dp, height = 32.dp),
        ) { Icon(checkNotNull(state.icon), contentDescription = label, modifier = Modifier.size(18.dp)) }
    }
}

/** Material's hover state layer: the content color at 8 %. */
private const val HOVER_ALPHA = 0.08f
