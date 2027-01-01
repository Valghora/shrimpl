package com.valghora.shrimpl.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.common.BUTTON_FADE
import com.valghora.shrimpl.ui.common.BUTTON_MARGIN
import com.valghora.shrimpl.ui.common.BuildSheet
import com.valghora.shrimpl.ui.common.Chevron
import com.valghora.shrimpl.ui.common.FOCUS_ROOM
import com.valghora.shrimpl.ui.common.FadingColumn
import com.valghora.shrimpl.ui.common.FullSheet
import com.valghora.shrimpl.ui.common.ITEM_GAP
import com.valghora.shrimpl.ui.common.OPTION_GAP
import com.valghora.shrimpl.ui.common.PopupWindow
import com.valghora.shrimpl.ui.common.RecoveredAppsConfirmation
import com.valghora.shrimpl.ui.common.SMALL_POPUP_WIDTH
import com.valghora.shrimpl.ui.common.ScrollsClearOf
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.ToneCard
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.asHeading
import com.valghora.shrimpl.ui.common.buttonFade
import com.valghora.shrimpl.ui.common.groupShape
import com.valghora.shrimpl.ui.common.launch
import com.valghora.shrimpl.ui.common.CautionIcon
import com.valghora.shrimpl.ui.common.StringListSaver
import com.valghora.shrimpl.ui.common.rememberAskForNotifications
import com.valghora.shrimpl.ui.common.rememberFullSheetState
import com.valghora.shrimpl.ui.common.sheetColor
import com.valghora.shrimpl.ui.common.showsPopups
import com.valghora.shrimpl.ui.rememberPageMotion
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.launch

/**
 * The backup page (docs/SHRIMPL_SPEC.md R11.12), over whatever screen Shrimpl shows: whose settings to back up or
 * restore, the apps to choose from, what to do with the restored ones, and the rebuilds that follow.
 */
@Composable
fun BackupPage(model: BackupViewModel) {
    val steps by model.steps.collectAsStateWithLifecycle()
    val building by model.build.state.collectAsStateWithLifecycle()
    // Android names some JSON files as text, or not at all.
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), model::picked)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SettingsBackup.MIME_TYPE), model::save)
    LaunchedEffect(model) { model.pickFile.collect { open.launch(arrayOf(SettingsBackup.MIME_TYPE, "text/plain", "application/octet-stream"), onNoApp = model::noPicker) } }
    LaunchedEffect(model) { model.pickNewFile.collect { create.launch(model.fileName(), onNoApp = model::noPicker) } }
    val askForNotifications by rememberUpdatedState(rememberAskForNotifications())
    LaunchedEffect(model) { model.askForNotifications.collect { askForNotifications() } }

    if (steps.isNotEmpty()) BackupWindow(steps, model)

    RecoveredAppsConfirmation(model.build)
    building?.let { state ->
        BuildSheet(state, model.build)
    }
}

/**
 * The last of [steps] in a bottom sheet, or a popup where the window shows two panes (R1.1, R1.3). Every step
 * is as tall as the tallest and the buttons, but for the list of apps: it is that tall at least in a sheet, and with
 * enough apps as tall as a sheet gets, and [LIST_POPUP_HEIGHT] in a popup (docs/WINDOW_SIZES.md).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupWindow(steps: List<BackupStep>, model: BackupViewModel) {
    val listScroll = rememberScrollState()
    if (showsPopups()) {
        PopupWindow(title(steps.last()), onDismiss = model::cancel, width = SMALL_POPUP_WIDTH) {
            StepPages(steps, model, model::cancel, listScroll, popup = true)
        }
    } else {
        val sheetState = rememberFullSheetState()
        val scope = rememberCoroutineScope()
        // Slides the sheet away before [then] takes it out of the composition, as a swipe or Back does.
        val leave: (then: () -> Unit) -> Unit = { then -> scope.launch { sheetState.hide() }.invokeOnCompletion { then() } }
        FullSheet(onDismiss = model::cancel, sheetState) {
            StepPages(steps, model, { leave(model::cancel) }, listScroll, popup = false, leave)
        }
    }
}

/** The page of a kind of step, by which a turn tells one step from another while what a step says changes. */
private enum class StepPage { START, WHICH, APPS, RESTORE, REBUILD, NOTHING }

private val BackupStep.page: StepPage
    get() = when (this) {
        is BackupStep.Start -> StepPage.START
        is BackupStep.Which -> StepPage.WHICH
        is BackupStep.Apps -> StepPage.APPS
        is BackupStep.Restore -> StepPage.RESTORE
        is BackupStep.Rebuild -> StepPage.REBUILD
        is BackupStep.Nothing -> StepPage.NOTHING
    }

/**
 * The steps, which slide as Shrimpl's pages do (R1.1) while the buttons under them stay, and whose height
 * eases to the list's and back on the same spring. The back gesture moves both with the finger.
 */
@Composable
private fun StepPages(
    steps: List<BackupStep>,
    model: BackupViewModel,
    onCancel: () -> Unit,
    listScroll: ScrollState,
    popup: Boolean,
    leave: (then: () -> Unit) -> Unit = { it() },
) {
    val latest by rememberUpdatedState(steps)
    val motion = rememberPageMotion()
    val heights = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    val sizes = remember(heights) { SizeTransform { _, _ -> heights } }
    val color = sheetColor()
    val window = LocalWindowInfo.current
    val style = if (popup) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
    UnderButtons(buttons = { StepButtons(steps.last(), model, onCancel, popup, leave) }) { buttons ->
        NavDisplay(
            backStack = steps.map { it.page },
            onBack = { model.back() },
            sizeTransform = sizes,
            transitionSpec = { motion.forward },
            popTransitionSpec = { motion.back },
            predictivePopTransitionSpec = { motion.back },
            entryProvider = { page ->
                NavEntry(page) {
                    // A step gone from [steps] says what it last did until it has slid out.
                    val shown = remember { arrayOfNulls<BackupStep>(1) }
                    latest.find { it.page == page }?.let { shown[0] = it }
                    val step = shown[0] ?: return@NavEntry
                    // The color hides the step underneath, also below this one while the height still eases to it.
                    val solid = Modifier.fillMaxWidth().drawBehind { drawRect(color, size = size.copy(height = size.height + window.containerSize.height)) }
                    val choices: @Composable (BackupStep, Modifier) -> Unit = { step, modifier ->
                        val side = if (popup) POPUP_SIDE else SHEET_SIDE
                        FadingColumn(
                            color,
                            modifier
                                .heightIn(min = if (popup) STEP_POPUP_HEIGHT else 0.dp)
                                .padding(top = if (popup) POPUP_TOP else 0.dp, bottom = buttons - BUTTON_FADE),
                            padding = PaddingValues(start = side, end = side, bottom = BUTTON_MARGIN),
                            // A step slides in a frame that cuts off what is over it, right at a sheet's.
                            top = if (popup) 0.dp else FOCUS_ROOM,
                        ) { Steps(step, model, style, popup, leave) }
                    }
                    when {
                        step !is BackupStep.Apps -> choices(step, solid)
                        popup -> AppList(step, model, listScroll, style, popup, clearance = buttons, solid)
                        else -> AtLeastAsTall(reference = { choices(BackupStep.Start, Modifier) }) {
                            AppList(step, model, listScroll, style, popup, clearance = buttons, solid)
                        }
                    }
                }
            },
        )
    }
}

/** [content] with the [buttons] over its bottom end; it gets their height, their fade included, to end clear of them. */
@Composable
private fun UnderButtons(buttons: @Composable () -> Unit, content: @Composable (buttons: Dp) -> Unit) {
    var height by remember { mutableStateOf(0.dp) }
    val latest by rememberUpdatedState(content)
    // One lambda throughout, so a height that eases doesn't recompose the pages at every frame.
    val pages = remember { @Composable { latest(height) } }
    SubcomposeLayout { constraints ->
        val loose = constraints.copy(minHeight = 0)
        val over = subcompose("buttons", buttons).map { it.measure(loose) }
        val tall = over.maxOf { it.height }
        height = tall.toDp()
        val under = subcompose("pages", pages).map { it.measure(loose) }
        layout(constraints.maxWidth, under.maxOf { it.height }) {
            // Placed first, so the keyboard reaches the page before the buttons.
            under.forEach { it.place(0, 0) }
            over.forEach { it.place(0, under.maxOf { page -> page.height } - tall) }
        }
    }
}

/**
 * Cancel, at the bottom end of every step (R1.3), and the button that carries on, which fades in beside it
 * where [step] has one. They fade out the list that scrolls under them; the other steps end over them.
 */
@Composable
private fun StepButtons(step: BackupStep, model: BackupViewModel, onCancel: () -> Unit, popup: Boolean, leave: (then: () -> Unit) -> Unit) {
    val main = when (step) {
        is BackupStep.Apps -> if (!step.canCarryOn) null else stringResource(
            when {
                !step.restore -> R.string.backup_save_count
                step.builds -> R.string.backup_next
                else -> R.string.backup_restore_selected
            },
            step.selected.size,
        )
        is BackupStep.Rebuild -> stringResource(if (step.count == 0) R.string.action_install else R.string.action_rebuild)
        else -> null
    }
    val lastMain = remember { arrayOf("") }
    if (main != null) lastMain[0] = main
    val fades = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val moves = MaterialTheme.motionScheme.defaultSpatialSpec<IntSize>()
    // On the pages' spring, so it is there for as long as the list is.
    val fade by animateFloatAsState(if (step is BackupStep.Apps) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec())
    val side = if (popup) POPUP_SIDE else SHEET_SIDE
    Row(
        Modifier.fillMaxWidth().buttonFade(sheetColor()) { fade.coerceIn(0f, 1f) }.padding(start = side, end = side, top = BUTTON_FADE, bottom = if (popup) 24.dp else BUTTON_MARGIN),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel) { Text(stringResource(if (step is BackupStep.Nothing || step is BackupStep.Apps && !step.canCarryOn) R.string.action_close else R.string.action_cancel)) }
        // It comes in from the end edge as the steps do, moving Cancel along rather than over it.
        AnimatedVisibility(
            main != null,
            enter = fadeIn(fades) + expandHorizontally(moves, expandFrom = Alignment.Start, clip = false),
            exit = fadeOut(fades) + shrinkHorizontally(moves, shrinkTowards = Alignment.Start, clip = false),
        ) {
            Box(Modifier.padding(start = 8.dp)) {
                MainButton(lastMain[0], popup, enabled = step !is BackupStep.Apps || step.selected.isNotEmpty()) {
                    when (step) {
                        is BackupStep.Apps -> when {
                            !step.restore -> model.backUp()
                            step.builds -> model.next()
                            else -> leave(model::next)
                        }
                        is BackupStep.Rebuild -> leave(model::confirmRebuild)
                        else -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun title(step: BackupStep): String = when (step) {
    is BackupStep.Start -> stringResource(R.string.backup_or_restore)
    is BackupStep.Which -> stringResource(if (step.restore) R.string.backup_restore_title else R.string.backup_title)
    is BackupStep.Apps -> stringResource(if (step.restore) R.string.backup_restore_title else R.string.backup_title)
    is BackupStep.Restore -> step.name?.let { stringResource(R.string.backup_restore_named, it) } ?: pluralStringResource(R.plurals.backup_restore_count, step.count, step.count)
    is BackupStep.Rebuild -> when {
        step.installs == 0 -> pluralStringResource(R.plurals.backup_rebuild_count, step.count, step.count)
        step.count == 0 -> pluralStringResource(R.plurals.backup_install_count, step.installs, step.installs)
        else -> pluralStringResource(R.plurals.backup_rebuild_install_count, step.count, step.count, step.installs)
    }
    is BackupStep.Nothing -> stringResource(if (step.restore) R.string.backup_restore_title else R.string.backup_title)
}

/** The title in a row as tall as the back arrow's button, so a step without the arrow has the same place for it. */
@Composable
private fun TitleRow(text: String, style: TextStyle, popup: Boolean, onBack: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = if (popup) 0.dp else SHEET_TITLE_INSET).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            // The arrow is 12 dp inside its button and starts where a title would.
            TooltipIconButton(stringResource(R.string.action_back), onBack, Modifier.offset(x = (-12).dp)) {
                Icon(Symbols.ArrowBack, contentDescription = stringResource(R.string.action_back))
            }
        }
        Text(text, style = style, modifier = Modifier.asHeading().then(if (onBack != null) Modifier.offset(x = (-8).dp) else Modifier))
    }
}

// ----- The list of apps -----

/** The apps to back up under Select all, or the [Categories] of a restore, which fade out under the buttons (R1.3), [clearance] tall with their fade. */
@Composable
private fun AppList(step: BackupStep.Apps, model: BackupViewModel, scroll: ScrollState, style: TextStyle, popup: Boolean, clearance: Dp, modifier: Modifier) {
    Column(
        modifier
            .then(if (popup) Modifier.height(LIST_POPUP_HEIGHT).padding(top = POPUP_TOP) else Modifier)
            .padding(horizontal = if (popup) POPUP_SIDE else SHEET_SIDE),
    ) {
        TitleRow(title(step), style, popup, onBack = { model.back() })
        ScrollsClearOf(clearance) {
            Column(Modifier.weight(1f, fill = false).padding(top = 8.dp).clip(LIST_SHAPE).verticalScroll(scroll).padding(bottom = clearance)) {
                if (step.restore) {
                    Categories(step, model)
                } else {
                    val state = checked(step.apps, step.selected)
                    CheckRow(
                        stringResource(R.string.backup_select_all),
                        Modifier.clip(groupShape(0, 1)).triStateToggleable(state, role = Role.Checkbox) { model.selectAll(step.apps, state != ToggleableState.On) },
                    ) { TriStateCheckbox(state, onClick = null) }
                    Spacer(Modifier.height(12.dp))
                    CheckGroup(step.apps, step.selected, model)
                }
            }
        }
    }
}

/** Whether all of [apps] are [selected], some or none. */
private fun checked(apps: List<BackupStep.App>, selected: Set<String>): ToggleableState = when (apps.count { it.appId in selected }) {
    0 -> ToggleableState.Off
    apps.size -> ToggleableState.On
    else -> ToggleableState.Indeterminate
}

/** Some apps of a restore by what becomes of them: [title], [detail], and whether they are to be [restored]. */
private class Category(val key: String, val title: Int, val detail: String, val apps: List<BackupStep.App>, val restored: Boolean = true)

@Composable
private fun categoriesOf(apps: List<BackupStep.App>): List<Category> {
    val (waiting, others) = apps.partition { it.needs != null }
    val (new, here) = others.partition { it.isNew }
    val own = listOf(
        Category("here", R.string.backup_here, stringResource(if (here.any { it.waits }) R.string.backup_here_detail_waits else R.string.backup_here_detail), here),
        // In the Google Play build they are all windows, and nothing is built for those.
        Category("new", R.string.backup_new, stringResource(if (new.any { it.isBuilt }) R.string.backup_new_detail else R.string.backup_new_added), new),
    )
    return own.filter { it.apps.isNotEmpty() } + waiting.groupBy { it.needs?.name to it.needs?.why }.map { (what, apps) ->
        val (plugin, why) = what
        val detail = if (plugin == null) stringResource(R.string.backup_needs_some) else stringResource(
            when (why) {
                Away.Why.NOT_ALLOWED, Away.Why.STOPPED -> R.string.backup_needs_allow
                Away.Why.TOO_NEW -> R.string.backup_needs_newer
                Away.Why.GONE, null -> R.string.backup_needs_install
            },
            plugin,
        )
        Category("needs $plugin $why", R.string.backup_needs, detail, apps, restored = false)
    }
}

/** The apps of a restore in [Category]s, each of which unfolds to its apps by itself. One that is alone is open from the start. */
@Composable
private fun Categories(step: BackupStep.Apps, model: BackupViewModel) {
    val categories = categoriesOf(step.apps)
    var open by rememberSaveable(stateSaver = StringListSaver) { mutableStateOf(categories.map { it.key }.takeIf { it.size == 1 }.orEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(OPTION_GAP)) {
        categories.forEach { category ->
            val isOpen = category.key in open
            Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
                CategoryRow(category, isOpen, step.selected, model) { open = if (isOpen) open - category.key else open + category.key }
                if (isOpen) CheckRows(category.apps, step.selected, model.takeIf { category.restored }, before = 1)
            }
        }
    }
}

/** The row that folds and unfolds [category], with a checkbox of its own for all its apps, or a Caution icon where nothing is done with them. */
@Composable
private fun CategoryRow(category: Category, isOpen: Boolean, selected: Set<String>, model: BackupViewModel, onToggle: () -> Unit) {
    val state = stringResource(if (isOpen) R.string.state_expanded else R.string.state_collapsed)
    val title = stringResource(category.title, category.apps.size)
    Row(
        Modifier
            .clip(groupShape(0, if (isOpen) category.apps.size + 1 else 1))
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = state }
            .heightIn(min = 72.dp)
            .padding(start = ROW_SIDE, end = ROW_SIDE - CHECK_INSET, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // As wide as an app's icon, so the title starts where their names do.
        Box(Modifier.width(APP_ICON), contentAlignment = Alignment.Center) {
            Icon(if (isOpen) Symbols.KeyboardArrowUp else Symbols.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f).padding(start = ROW_GAP, end = ROW_GAP - CHECK_INSET)) {
            Text(title, Modifier.asHeading(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(category.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (category.restored) {
            val all = stringResource(R.string.backup_select_category, title)
            val checked = checked(category.apps, selected)
            TriStateCheckbox(checked, onClick = { model.selectAll(category.apps, checked != ToggleableState.On) }, Modifier.semantics { contentDescription = all })
        } else {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(CautionIcon, contentDescription = stringResource(R.string.notice_caution), tint = Tone.CAUTION.text)
            }
        }
    }
}

/** A row for each of [apps], in one group. */
@Composable
private fun CheckGroup(apps: List<BackupStep.App>, selected: Set<String>, model: BackupViewModel) =
    Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) { CheckRows(apps, selected, model, before = 0) }

/** The rows of [apps], after [before] others of their group. Without a [model] there is nothing to check. */
@Composable
private fun CheckRows(apps: List<BackupStep.App>, selected: Set<String>, model: BackupViewModel?, before: Int) = apps.forEachIndexed { index, app ->
    val checked = app.appId in selected
    val shape = Modifier.clip(groupShape(index + before, apps.size + before))
    CheckRow(
        app.name,
        if (model == null) shape else shape.toggleable(checked, role = Role.Checkbox) { model.select(if (it) selected + app.appId else selected - app.appId) },
        leading = { Image(remember(app.icon) { app.icon.asImageBitmap() }, contentDescription = null, modifier = Modifier.size(APP_ICON)) },
    ) { if (model != null) Checkbox(checked, onCheckedChange = null) }
}

/** A row of one line, 56 dp tall (docs/DEVIATIONS.md), that [modifier] makes one checkbox, for people and screen readers alike. */
@Composable
private fun CheckRow(text: String, modifier: Modifier, leading: @Composable (() -> Unit)? = null, checkbox: @Composable () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .heightIn(min = 56.dp)
            .padding(horizontal = ROW_SIDE, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        leading?.invoke()
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        checkbox()
    }
}

// ----- The other steps -----

/** [step] at the height of the tallest: whose settings to back up, with the note where there is one, or two rows with descriptions in larger text. */
@Composable
private fun Steps(step: BackupStep, model: BackupViewModel, style: TextStyle, popup: Boolean, leave: (then: () -> Unit) -> Unit) {
    OneHeight(
        reference = {
            WhichStep(BackupStep.Which(restore = false, model.fromApp), model, style, popup, leave)
            RestoreStep(BackupStep.Restore(1), model, style, popup, leave)
        },
    ) {
        when (step) {
            is BackupStep.Start -> StartStep(model, style, popup)
            is BackupStep.Which -> WhichStep(step, model, style, popup, leave)
            is BackupStep.Restore -> RestoreStep(step, model, style, popup, leave)
            is BackupStep.Rebuild -> TitledStep(step, onBack = { model.back() }, style, popup) { StepText(rebuildText(step), popup) }
            is BackupStep.Nothing -> TitledStep(step, onBack = null, style, popup) {
                StepText(stringResource(if (step.restore) R.string.backup_none_in_file else R.string.backup_none_installed), popup)
            }
            is BackupStep.Apps -> Unit
        }
    }
}

/** What the rebuilds do and ask of the user, and the apps they leave out, a paragraph each. */
@Composable
private fun rebuildText(step: BackupStep.Rebuild): String = listOfNotNull(
    if (step.count > 0) pluralStringResource(R.plurals.backup_rebuild_text, step.count) else null,
    when {
        !step.asks -> null
        step.installs == 0 -> pluralStringResource(R.plurals.backup_rebuild_asks, step.count)
        step.count == 0 -> pluralStringResource(R.plurals.backup_install_asks, step.installs)
        else -> stringResource(R.string.backup_rebuild_install_asks)
    },
    if (step.needFix > 0) pluralStringResource(R.plurals.backup_needs_fix, step.needFix, step.needFix) else null,
    if (step.needMigrate > 0) pluralStringResource(R.plurals.backup_needs_migrate, step.needMigrate, step.needMigrate) else null,
).joinToString("\n\n")

/** Backup or Restore. */
@Composable
private fun StartStep(model: BackupViewModel, style: TextStyle, popup: Boolean) = ChoiceStep(BackupStep.Start, onBack = null, style, popup) {
    Choice(R.drawable.ic_backup_save, R.string.backup_title, opens = true) { model.choose(restore = false) }
    Choice(R.drawable.ic_backup_restore, R.string.backup_restore_title, opens = true) { model.choose(restore = true) }
}

/**
 * Whose settings: "This app" only where there is one, and then "Multiple apps" beside it. A backup says under them what to do before moving to
 * another Shrimpl, where that takes something.
 */
@Composable
private fun WhichStep(step: BackupStep.Which, model: BackupViewModel, style: TextStyle, popup: Boolean, leave: (then: () -> Unit) -> Unit) {
    val choices = BackupOf.entries.filter { step.fromApp || it != BackupOf.THIS_APP }
    TitledStep(step, onBack = { model.back() }, style, popup) {
        Choices {
            choices.forEach { of ->
                val (icon, title) = when (of) {
                    BackupOf.THIS_APP -> R.drawable.ic_section_window to R.string.backup_this_app
                    BackupOf.APPS -> R.drawable.ic_backup_apps to if (step.fromApp) R.string.backup_multiple_apps else R.string.backup_apps
                    BackupOf.SHRIMPL -> R.drawable.ic_stat_shrimpl to R.string.backup_shrimpl
                }
                Choice(icon, title, opens = true) {
                    // Where the file picker is next, a sheet slides away first; where the list is, it stays.
                    if (of == BackupOf.APPS && !step.restore) model.chooseWhich(of) else leave { model.chooseWhich(of) }
                }
            }
        }
        Store.beforeMoving?.takeIf { !step.restore }?.let {
            Spacer(Modifier.height(16.dp))
            ToneCard(Tone.INFO, Symbols.Info, stringResource(R.string.notice_info), stringResource(it), buttons = emptyList())
        }
    }
}

@Composable
private fun RestoreStep(step: BackupStep.Restore, model: BackupViewModel, style: TextStyle, popup: Boolean, leave: (then: () -> Unit) -> Unit) {
    val one = step.name != null
    ChoiceStep(step, onBack = { model.back() }, style, popup) {
        Choice(R.drawable.ic_backup_import, R.string.backup_import, if (one) R.string.backup_import_detail_one else R.string.backup_import_detail) {
            leave { model.restore(rebuild = false) }
        }
        // It may ask next, so the sheet stays.
        Choice(R.drawable.ic_backup_rebuild, R.string.action_rebuild, if (one) R.string.backup_rebuild_detail_one else R.string.backup_rebuild_detail) {
            model.restore(rebuild = true)
        }
    }
}

/** The [Choice]s of a step under each other. */
@Composable
private fun Choices(content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(OPTION_GAP)) { content() }

/** A step of a few [Choice]s, each a card of its own. */
@Composable
private fun ChoiceStep(step: BackupStep, onBack: (() -> Unit)?, style: TextStyle, popup: Boolean, choices: @Composable () -> Unit) =
    TitledStep(step, onBack, style, popup) { Choices(choices) }

/** One card of a [ChoiceStep], with a chevron when it [opens] another step. */
@Composable
private fun Choice(icon: Int, title: Int, detail: Int? = null, opens: Boolean = false, onClick: () -> Unit) {
    SettingsItem(
        stringResource(title),
        summary = detail?.let { stringResource(it) },
        role = Role.Button,
        onClick = onClick,
        container = MaterialTheme.colorScheme.surfaceContainerHigh,
        leading = { Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailing = if (opens) ({ Chevron() }) else null,
    )
}

/** The title of [step] over its [content]. */
@Composable
private fun TitledStep(step: BackupStep, onBack: (() -> Unit)?, style: TextStyle, popup: Boolean, content: @Composable () -> Unit) {
    Column {
        TitleRow(title(step), style, popup, onBack)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

/** A step's words, which start where its title does. */
@Composable
private fun StepText(text: String, popup: Boolean) = Text(
    text,
    Modifier.padding(horizontal = if (popup) 0.dp else SHEET_TITLE_INSET),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** [content], at least as tall as the tallest in [reference], which are measured but never shown, heard or focused. */
@Composable
private fun OneHeight(reference: @Composable () -> Unit, content: @Composable () -> Unit) {
    Layout(contents = listOf({ Box(Modifier.clearAndSetSemantics {}) { reference() } }, content)) { (referenceSlot, contentSlot), constraints ->
        // Measured, as what a card would need by its intrinsic height is more than it takes.
        val loose = constraints.copy(minHeight = 0)
        val least = referenceSlot.maxOf { it.measure(loose).height }
        val placeables = contentSlot.map { it.measure(loose) }
        layout(constraints.maxWidth, maxOf(least, placeables.maxOf { it.height })) { placeables.forEach { it.place(0, 0) } }
    }
}

/** [content], at least as tall as [reference], which is measured but never shown, heard or focused. */
@Composable
private fun AtLeastAsTall(reference: @Composable () -> Unit, content: @Composable () -> Unit) {
    Layout(contents = listOf({ Box(Modifier.clearAndSetSemantics {}) { reference() } }, content)) { (referenceSlot, contentSlot), constraints ->
        val least = referenceSlot.maxOf { it.measure(constraints.copy(minHeight = 0)).height }
        val placeables = contentSlot.map { it.measure(constraints.copy(minHeight = least)) }
        layout(constraints.maxWidth, placeables.maxOf { it.height }) { placeables.forEach { it.place(0, 0) } }
    }
}

/** The button that carries on: filled in a sheet, a text button in a popup, as in the build sheet (R3.4). */
@Composable
private fun MainButton(label: String, popup: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    if (popup) {
        TextButton(onClick = onClick, enabled = enabled) { Text(label) }
    } else {
        Button(onClick = onClick, enabled = enabled, shape = AppShapes.Control) { Text(label) }
    }
}

/** The space beside the rows: a popup's own, and that of the sheets whose rows are cards, such as the Changelog's (R1.3). */
private val POPUP_SIDE = 24.dp
private val SHEET_SIDE = 16.dp

/** The space over the title in a popup; a sheet has its handle there. */
private val POPUP_TOP = 16.dp

/** An item of the list: the space at its sides, between its parts, and its app's icon. */
private val ROW_SIDE = 20.dp
private val ROW_GAP = 16.dp
private val APP_ICON = 32.dp

/** How much further a checkbox that is a target of its own reaches on each side than one that is part of its row. */
private val CHECK_INSET = 12.dp

/** The title starts 24 dp in from the edge of both. */
private val SHEET_TITLE_INSET = 8.dp

/** The list's popup, which keeps one height whatever is in it. */
internal val LIST_POPUP_HEIGHT = 520.dp

/** The least height of every other step's popup. */
internal val STEP_POPUP_HEIGHT = 393.dp

/** The list's top corners, so rows scroll out under the title in the shape of their group. */
private val LIST_SHAPE = RoundedCornerShape(topStart = AppShapes.ItemRadius, topEnd = AppShapes.ItemRadius)
