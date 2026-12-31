package com.valghora.shrimpl.ui.plugins

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.R
import com.valghora.shrimpl.plugin.PluginSetting
import com.valghora.shrimpl.plugin.Section
import com.valghora.shrimpl.plugin.SectionIcon
import com.valghora.shrimpl.plugin.SettingKind
import com.valghora.shrimpl.plugins.IncludedPlugin
import com.valghora.shrimpl.plugins.IncludedRows
import com.valghora.shrimpl.plugins.InstalledPlugin
import com.valghora.shrimpl.plugins.PluginState
import com.valghora.shrimpl.plugins.isActivityOf
import com.valghora.shrimpl.plugins.openFrom
import com.valghora.shrimpl.ui.common.CautionIcon
import com.valghora.shrimpl.ui.common.ConfirmDialog
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.FormPage
import com.valghora.shrimpl.ui.common.NOTICE_MARGIN
import com.valghora.shrimpl.ui.common.NOTICE_UNDER
import com.valghora.shrimpl.ui.common.StayingMessage
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.SettingsGroup
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.showAppInfo
import com.valghora.shrimpl.ui.common.StatusButton
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.ToneCard
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.launch
import com.valghora.shrimpl.ui.common.SPINNER_LINE
import kotlinx.coroutines.delay

/** The page of a [plugin] that is part of Shrimpl (docs/SHRIMPL_SPEC.md R17.9): its settings, and where it comes from. */
@Composable
internal fun IncludedPluginPage(plugin: IncludedPlugin, messages: MessageState, onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val name = plugin.name(LocalResources.current)
    val model = viewModel(key = "plugin-${plugin.id}") { PluginPageViewModel(plugin.id, IncludedRows(context, plugin.settings), { name }, messages) }
    FormPage(name, onBack, onClose, acts = false) {
        val waited = rememberWaited(model)
        PluginSettings(model, packageName = null, name, waited)
        if (!waited && !hasAnswered(model)) return@FormPage
        SettingsSection(stringResource(R.string.settings_about), R.drawable.ic_section_about) {
            SettingsItem(name, summary = stringResource(R.string.plugin_included_about))
        }
    }
}

/**
 * The page of a [plugin] that is an app (docs/SHRIMPL_SPEC.md R17.9): its settings while Shrimpl uses it, whether it does, and the way to uninstall
 * it. [list] allows and stops it.
 */
@Composable
internal fun PluginAppPage(plugin: InstalledPlugin, list: PluginsViewModel, onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val name = plugin.manifest.name
    val busy by list.busy.collectAsStateWithLifecycle()
    var allowing by rememberSaveable { mutableStateOf(false) }
    var stopping by rememberSaveable { mutableStateOf(false) }
    FormPage(name, onBack, onClose, acts = false) {
        // Once there, the rest stays, also as the user allows the plugin here.
        var shown by remember { mutableStateOf(!plugin.state.isUsed) }
        if (plugin.state.isUsed) {
            val model = viewModel(key = "plugin-${plugin.packageName}") { PluginPageViewModel(plugin.packageName, list.settings(plugin), { name }, list.messages) }
            val waited = rememberWaited(model)
            PluginSettings(model, plugin.packageName, name, waited)
            if (waited || hasAnswered(model)) shown = true
        }
        if (!shown) return@FormPage
        SettingsSection(
            stringResource(R.string.plugin_access), R.drawable.ic_section_permissions,
            notices = { StayingMessage(Modifier.padding(bottom = NOTICE_MARGIN)) { it == plugin.packageName } },
        ) {
            SwitchItem(
                stringResource(R.string.plugin_allowed),
                checked = plugin.state.isUsed,
                onCheckedChange = { if (it) allowing = true else stopping = true },
                // What the switch is for, or what stands in its way.
                summary = (if (plugin.state == PluginState.ALLOWED || plugin.state == PluginState.NEW) purpose(plugin) else stateText(plugin))?.let { stringResource(it) },
                enabled = (plugin.state.isUsed || plugin.state.asks) && plugin.packageName !in busy,
            )
        }
        SettingsSection(stringResource(R.string.settings_about), R.drawable.ic_section_about) {
            SettingsItem(stringResource(R.string.plugin_version, name, plugin.manifest.versionName), summary = plugin.packageName)
            SettingsItem(
                stringResource(R.string.plugin_app_info),
                summary = stringResource(R.string.plugin_app_info_detail),
                onClick = { context.showAppInfo(plugin.packageName) },
                trailing = { Icon(Symbols.OpenInNew, contentDescription = null) },
            )
        }
    }
    if (allowing) {
        AllowDialog(
            plugin,
            onAllow = {
                allowing = false
                list.allow(plugin)
            },
            onDismiss = { allowing = false },
        )
    }
    if (stopping) {
        StopDialog(
            plugin,
            onStop = {
                stopping = false
                list.stop(plugin)
            },
            onDismiss = { stopping = false },
        )
    }
}

/**
 * Whether [model] has told its settings, or that the plugin doesn't. The page waits for that, so that its other sections don't show alone
 * and then move down.
 */
@Composable
private fun hasAnswered(model: PluginPageViewModel): Boolean {
    val list by model.list.collectAsStateWithLifecycle()
    val silent by model.silent.collectAsStateWithLifecycle()
    return list != null || silent
}

/** Whether the page has waited for [model] long enough to say so, and to show what doesn't depend on it, such as the switch that stops the plugin. */
@Composable
private fun rememberWaited(model: PluginPageViewModel): Boolean = produceState(false, model) {
    delay(SHOWS_WAITING_MS)
    value = true
}.value

/** The place of settings that take long to come. */
@Composable
private fun Waiting() {
    val label = stringResource(R.string.loading)
    Box(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp), Alignment.Center) {
        CircularProgressIndicator(Modifier.size(24.dp).semantics { contentDescription = label }, strokeWidth = SPINNER_LINE)
    }
}

/**
 * The settings of the plugin [name], in the order it gives them, and what they ask. [packageName] is null for one that is part of Shrimpl. Before
 * it has told them nothing shows, or that they load once the page has [waited].
 */
@Composable
private fun PluginSettings(model: PluginPageViewModel, packageName: String?, name: String, waited: Boolean) {
    val context = LocalContext.current
    val told by model.list.collectAsStateWithLifecycle()
    val silent by model.silent.collectAsStateWithLifecycle()
    val asking by model.asking.collectAsStateWithLifecycle()
    // Again when the user comes back, as from a page of the plugin's own.
    LifecycleResumeEffect(model) {
        model.refresh()
        onPauseOrDispose {}
    }
    // R17.6: a plugin gives the words of its questions, so they say whose they are.
    val from = packageName?.let { stringResource(R.string.plugin_from, name, it) }
    val files = rememberFileRows(model, from)
    if (told == null && !silent) {
        if (waited) Waiting()
        return
    }
    val list = told.orEmpty()
    val (cards, settings) = list.partition { it.kind is SettingKind.Card }
    // R1.7: what is about a row that shows stands over the rows of its section, and all else on top.
    val shown = if (silent) emptySet() else settings.mapTo(mutableSetOf()) { it.key }
    val top = Modifier.padding(top = NOTICE_MARGIN, bottom = NOTICE_UNDER)
    if (silent || list.isNotEmpty()) StayingMessage(top) { it is RowOf && it.plugin == model.plugin && it.key !in shown }
    if (silent) {
        PageCard(stringResource(R.string.plugin_no_answer, name), stringResource(R.string.action_try_again) to model::refresh, top)
        return
    }
    val pageCards = @Composable { of: (String?) -> Boolean, modifier: Modifier ->
        cards.forEach { row ->
            val card = row.kind as SettingKind.Card
            if (!of(card.selects)) return@forEach
            val selects = settings.firstOrNull { it.key == card.selects }
            PageCard(row.title, card.label?.let { label -> selects?.let { label to { select(it, model, files, context, packageName) } } }, modifier)
        }
    }
    pageCards({ it !in shown }, top)
    settings.inSections().forEach { (section, rows) ->
        val items = @Composable { rows.forEach { PluginRow(it, model, files, packageName, name) } }
        val keys = rows.map { it.key }
        val notices = @Composable {
            val under = Modifier.padding(bottom = NOTICE_MARGIN)
            StayingMessage(under) { it is RowOf && it.plugin == model.plugin && it.key in keys }
            pageCards({ it in keys }, under)
        }
        if (section != null) {
            SettingsSection(section.title, section.icon.drawable, notices = notices, content = items)
        } else {
            Column(Modifier.padding(top = 16.dp)) {
                notices()
                SettingsGroup(content = items)
            }
        }
    }
    files.Dialogs(list)
    asking?.let { (question) ->
        ConfirmDialog(question.title, question.text, question.action, onConfirm = { model.answer(yes = true) }, onDismiss = { model.answer(yes = false) }, from)
    }
}

/** What needs the user's attention on a plugin's page. */
@Composable
private fun PageCard(text: String, button: Pair<String, () -> Unit>?, modifier: Modifier) =
    ToneCard(Tone.CAUTION, CautionIcon, stringResource(R.string.notice_caution), text, listOfNotNull(button), modifier)

/** One [row] of a plugin's, as Shrimpl draws its own. */
@Composable
private fun PluginRow(row: PluginSetting, model: PluginPageViewModel, files: FileRows, packageName: String?, name: String) {
    val context = LocalContext.current
    when (val kind = row.kind) {
        is SettingKind.Switch -> SwitchItem(row.title, kind.on, { model.set(row, it.toString()) }, summary = row.detail, enabled = row.enabled)
        is SettingKind.Choice -> DropdownItem(row.title, kind.value, kind.options, { model.set(row, it) }, summary = row.detail, enabled = row.enabled)
        is SettingKind.Note -> {
            val copy = kind.copy
            val label = kind.copyLabel ?: stringResource(R.string.action_copy)
            SettingsItem(
                row.title, summary = row.detail, enabled = row.enabled,
                trailing = copy?.let { { TooltipIconButton(label, { context.copy(row.title, it) }) { Icon(Symbols.ContentCopy, contentDescription = label) } } },
            )
        }
        is SettingKind.Button -> {
            val working by model.working.collectAsStateWithLifecycle()
            val badge = Tone.INFO.badge
            SettingsItem(
                row.title, summary = row.detail, enabled = row.enabled,
                button = {
                    StatusButton(kind.label, listOf(kind.label), working == row.key, row.title, badge.container, badge.content, { select(row, model, files, context, packageName) }, row.enabled)
                },
            )
        }
        is SettingKind.SaveFile, is SettingKind.OpenFile -> NavigationItem(row.title, { select(row, model, files, context, packageName) }, summary = row.detail, enabled = row.enabled)
        is SettingKind.Page -> {
            // One that this plugin named, or none. Android doesn't tell whether the page is its own.
            val opens = kind.of(packageName)
            SettingsItem(
                row.title, summary = row.detail ?: stringResource(R.string.plugin_opens_page, name), enabled = row.enabled && opens != null,
                onClick = { select(row, model, files, context, packageName) },
                trailing = { Icon(Symbols.OpenInNew, contentDescription = null) },
            )
        }
        is SettingKind.Card -> Unit
    }
}

/** Does what selecting [row] does, also from a card. */
private fun select(row: PluginSetting, model: PluginPageViewModel, files: FileRows, context: Context, packageName: String?) = when (val kind = row.kind) {
    is SettingKind.Button -> model.press(row)
    is SettingKind.SaveFile, is SettingKind.OpenFile -> files.select(row)
    is SettingKind.Page -> kind.of(packageName)?.openFrom(context)
    else -> Unit
}

/** What opens the page, if the plugin [packageName] made that. */
private fun SettingKind.Page.of(packageName: String?): PendingIntent? = opens.takeIf { packageName != null && it.isActivityOf(packageName) }

/** Rows beside each other that have the same section, in their order. */
private fun List<PluginSetting>.inSections(): List<Pair<Section?, List<PluginSetting>>> {
    val sections = mutableListOf<Pair<Section?, MutableList<PluginSetting>>>()
    forEach { row -> if (sections.lastOrNull()?.first == row.section && sections.isNotEmpty()) sections.last().second += row else sections += row.section to mutableListOf(row) }
    return sections
}

private val SectionIcon.drawable: Int
    @DrawableRes get() = when (this) {
        SectionIcon.GENERAL -> R.drawable.ic_section_behavior
        SectionIcon.APPEARANCE -> R.drawable.ic_section_appearance
        SectionIcon.PAGE -> R.drawable.ic_section_page
        SectionIcon.WINDOW -> R.drawable.ic_section_window
        SectionIcon.BLOCKING -> R.drawable.ic_section_blocking
        SectionIcon.PERMISSIONS -> R.drawable.ic_section_permissions
        SectionIcon.POWER -> R.drawable.ic_section_power
        SectionIcon.KEY -> R.drawable.ic_section_signing
        SectionIcon.INSTALL -> R.drawable.ic_section_install
        SectionIcon.ABOUT -> R.drawable.ic_section_about
    }

// ----- Files (R5.2, R17.6) -----

/** What selecting a row for a file does: to save, its password first and then where; to open, the file first and then its password. */
private class FileRows(val select: (PluginSetting) -> Unit, val Dialogs: @Composable (List<PluginSetting>) -> Unit)

@Composable
private fun rememberFileRows(model: PluginPageViewModel, from: String?): FileRows {
    // The row whose password is asked for, or whose file is picked, and the file to open once its password is typed.
    var row by rememberSaveable { mutableStateOf<String?>(null) }
    var asksPassword by rememberSaveable { mutableStateOf(false) }
    var protects by rememberSaveable { mutableStateOf(false) }
    var file by rememberSaveable { mutableStateOf<Uri?>(null) }
    val toSave = rememberLauncherForActivityResult(CreateFile) { uri ->
        val password = model.takePassword()
        val key = row
        row = null
        // Without the password it was to have, Shrimpl's process ended while the file was picked: nothing is written unprotected.
        if (uri != null && key != null && (password != null || !protects)) model.save(key, uri, password) else password?.fill('\u0000')
    }
    val toOpen = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = row
        when {
            uri == null || key == null -> row = null
            protects -> {
                file = uri
                asksPassword = true
            }
            else -> {
                row = null
                model.open(key, uri, null)
            }
        }
    }
    val noPicker = { model.noPicker(row.orEmpty()) }
    val pick: (SettingKind.SaveFile) -> Unit = { toSave.launch(it.fileName to it.type, onNoApp = noPicker) }
    return FileRows(
        select = { selected ->
            row = selected.key
            when (val kind = selected.kind) {
                is SettingKind.SaveFile -> {
                    protects = kind.password != null
                    if (protects) asksPassword = true else pick(kind)
                }
                is SettingKind.OpenFile -> {
                    protects = kind.password != null
                    toOpen.launch(kind.types.toTypedArray(), onNoApp = noPicker)
                }
                else -> Unit
            }
        },
    ) { list ->
        val kind = list.firstOrNull { it.key == row }?.kind
        val close = {
            asksPassword = false
            row = null
            file = null
        }
        if (asksPassword && kind is SettingKind.SaveFile && kind.password != null) {
            PasswordDialog(
                requireNotNull(kind.password), isNew = true, from, model,
                onDone = { password ->
                    asksPassword = false
                    model.holdPassword(password)
                    pick(kind)
                },
                onDismiss = close,
            )
        }
        val picked = file
        if (asksPassword && picked != null && kind is SettingKind.OpenFile && kind.password != null) {
            PasswordDialog(
                requireNotNull(kind.password), isNew = false, from, model,
                onDone = { password ->
                    row?.let { model.open(it, picked, password) }
                    close()
                },
                onDismiss = close,
            )
        }
    }
}

/** Creates a file of a name and a MIME type, which `CreateDocument` has to know beforehand. */
private object CreateFile : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>) = ActivityResultContracts.CreateDocument(input.second).createIntent(context, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?) = ActivityResultContracts.CreateDocument(SettingKind.ANY_FILE).parseResult(resultCode, intent)
}

/** Copies [text]; Android confirms the copy itself. */
private fun Context.copy(label: String, text: String) = getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))

/** From when on a page says that it waits (the design standard, components.md, "Progress"). */
private const val SHOWS_WAITING_MS = 500L
