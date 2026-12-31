package com.valghora.shrimpl.ui.form

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.valghora.shrimpl.R
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.AppOptionGroup
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.DialogField
import com.valghora.shrimpl.ui.common.rememberFinePointer
import com.valghora.shrimpl.ui.common.Browser
import com.valghora.shrimpl.ui.common.ColorSwatch
import com.valghora.shrimpl.ui.common.DropdownItem
import com.valghora.shrimpl.ui.common.FormColumnLayout
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.ui.common.NoticeCard
import com.valghora.shrimpl.ui.common.rememberNoticePresence
import com.valghora.shrimpl.ui.common.NoticeSetSaver
import com.valghora.shrimpl.ui.common.SectionTitle
import com.valghora.shrimpl.ui.common.SettingDialog
import com.valghora.shrimpl.ui.common.SettingsGroup
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.SwitchItem
import com.valghora.shrimpl.ui.common.TextValueItem
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.icons.CustomIconSheet
import com.valghora.shrimpl.ui.icons.IconTiles

/**
 * The settings of a web app that isn't built yet (docs/SHRIMPL_SPEC.md R3.3), every category's but Menu on the
 * configuration page: what to leave out of a menu shows once the app is used. [hints] are discovery sources shown under low- and medium-confidence values; [messages] are
 * the page's. [atHome]: the site is on the local network.
 * Wide enough (R3.5), they form the settings column ([FormColumnLayout]).
 */
@Composable
fun ProfileFormFields(
    draft: WebAppDraft,
    onChange: (WebAppDraft) -> Unit,
    hints: Map<String, String>,
    notes: List<Notice>,
    messages: MessageState,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    atHome: Boolean = false,
) {
    // Nothing is stored yet: every image is in the draft.
    val settings = rememberAppSettings(draft, onChange, storedImage = null, hints = hints, atHome = atHome)
    FormColumnLayout(modifier, scrollState) {
        settings.OpensAsCards()
        Notes(notes, messages)
        (AppOptionGroup.entries - AppOptionGroup.MENU).forEach { CategorySettings(it, settings, title = it.itemsTitle ?: it.title) }
    }
}

/** What a web app's settings show and how they change it; [rememberAppSettings] makes one. */
internal class AppSettings(
    val draft: WebAppDraft,
    val onChange: (WebAppDraft) -> Unit,
    val hints: Map<String, String>,
    val loadImage: (String) -> ByteArray,
    val storedVersion: Any?,
    val result: ProfileForm.Result,
    /** Applies a change to the form: the same on each recomposition, so an item whose value is unchanged skips. */
    val update: FormUpdate,
    /** Shows every hidden element again, with an Undo. */
    val onShowAll: () -> Unit,
    val opensAs: OpensAs,
) {
    /** Whether the app's context menus are arranged here (R3.3): one whose builder doesn't follow that has a greyed item. */
    val arrangesMenus get() = opensAs.supports(AppOption.CONTEXT_MENU)

    /** Changes the app's context menus, unless they would be none that an app can have. */
    val updateMenus: (MenuLayout) -> Unit = { now -> if (now.isValid) update { it.copy(menu = now) } }

    /** The cards that pick how the app opens (R3.3). */
    @Composable
    fun OpensAsCards() = opensAs.Cards { onChange(draft.copy(backend = it)) }
}

/**
 * The settings of [draft], whose changes go to [onChange]. [storedImage] reads the images of the saved record
 * named by [storedVersion], so icon previews of another app or an earlier save aren't reused; null while
 * nothing is saved. [onShowAll]
 * shows every hidden element again; an app that isn't built yet hides none. [atHome]: the site is on the local network.
 * [own] is as in [OpensAs].
 */
@Composable
internal fun rememberAppSettings(
    draft: WebAppDraft,
    onChange: (WebAppDraft) -> Unit,
    storedImage: ((String) -> ByteArray)?,
    storedVersion: Any? = null,
    hints: Map<String, String> = emptyMap(),
    onShowAll: () -> Unit = {},
    atHome: Boolean = false,
    own: BackendRef = draft.backend,
): AppSettings {
    val backends = LocalContext.current.container.backends
    // Again whenever a plugin comes or goes. Invariant: no key() around it, which would take the page's saved state with it (EditChangesTest).
    val change by backends.changes.collectAsStateWithLifecycle(null)
    val opensAs = remember(change, draft.backend, atHome, own) { OpensAs(backends, draft.backend, atHome, own) }
    val form = draft.form
    // Validating parses every field: once per change to the form, not on every recomposition.
    val result = remember(form) { form.result() }
    // Applies its change to the latest draft.
    val latestDraft by rememberUpdatedState(draft)
    val latestOnChange by rememberUpdatedState(onChange)
    val update: FormUpdate = remember { { change -> latestOnChange(latestDraft.withForm(change(latestDraft.form))) } }
    // Images not yet saved are in the draft; the rest are read from the stored record.
    val loadImage: (String) -> ByteArray = { file -> draft.newImages[file] ?: requireNotNull(storedImage) { "no image $file" }(file) }
    return AppSettings(draft, onChange, hints, loadImage, storedVersion, result, update, onShowAll, opensAs)
}

/**
 * [group]'s [options], in order (R3.3): one group of items, under [title] if they have one, then the
 * menu's arrangement and the icon's options as sections of their own. Nothing for a category without settings. Those the app can't have the way it opens
 * are greyed out, or left out where no other way has them either. The menu is arranged only with its [menuPages].
 */
@Composable
internal fun CategorySettings(group: AppOptionGroup, settings: AppSettings, title: Int?, options: List<AppOption> = group.settings, menuPages: MenuPages? = null) {
    val arranges = AppOption.CONTEXT_MENU in options && settings.arrangesMenus
    val items = options.filter { it != AppOption.ICON && !(it == AppOption.CONTEXT_MENU && arranges) && settings.opensAs.shows(it) }
    val rows: @Composable () -> Unit = { items.forEach { option -> key(option) { Setting(option, settings) } } }
    when {
        items.isEmpty() -> Unit
        title != null -> SettingsSection(stringResource(title), group.icon, content = rows)
        else -> SettingsGroup(Modifier.padding(top = 8.dp), content = rows)
    }
    if (arranges && menuPages != null) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SectionTitle(stringResource(title), group.icon) }
                MenuSettingsButton(menuPages.onSettings)
            }
        }
        // Under a title it is among what a search found, where the page has no buttons for it.
        MenuArrangement(settings.draft.form.menu, settings.updateMenus, menuPages, withButtons = title != null)
    }
    if (AppOption.ICON in options) {
        IconSection(settings.draft, settings.onChange, settings.loadImage, settings.storedVersion, settings.result::errorFor, settings.hints)
    }
}

/** The item of one setting (R3.3). */
@Composable
private fun Setting(option: AppOption, settings: AppSettings) {
    val form = settings.draft.form
    val update = settings.update
    val error = settings.result::errorFor
    val hints = settings.hints
    val opensAs = settings.opensAs
    val needs = opensAs.needs(option)
    when (option) {
        AppOption.NAME -> TextValueItem(
            stringResource(R.string.field_name), form.name, { value -> update { it.copy(name = value) } }, error("name"), hints["name"],
        )
        AppOption.ADDRESS -> TextValueItem(
            stringResource(R.string.field_start_url), form.startUrl, { value -> update { it.copy(startUrl = value.trim()) } },
            error("startUrl") ?: opensAs.addressError(), hints["startUrl"], keyboardType = KeyboardType.Uri,
        )
        AppOption.DOMAINS -> DomainsItem(form.internalDomains, error("internalDomains"), update)
        AppOption.SITE_LAYOUT -> SiteLayoutItem(form.userAgentMode, update)
        AppOption.HEADER_COLOR -> HeaderColorItem(form.headerMode, update)
        AppOption.CUSTOM_HEADER_COLOR -> ColorItem(
            stringResource(R.string.field_custom_header), form.headerColor, { color -> update { it.copy(headerColor = color) } }, error("headerColor"),
            // The site's theme color (R3.3).
            reset = settings.draft.siteColors.headerOrDefault,
            enabled = form.headerMode == HeaderMode.CUSTOM,
            disabledSummary = stringResource(R.string.field_custom_header_needs),
        )
        // T6.21: one switch, for the site alone and apart from the device's theme.
        AppOption.DARK_MODE -> SwitchItem(
            stringResource(R.string.field_dark_mode), form.darkMode.isOn(), { on -> update { it.copy(darkMode = DarkMode.of(on)) } },
            summary = stringResource(R.string.field_dark_mode_detail),
        )
        AppOption.PULL_TO_REFRESH -> PullToRefreshItem(form.pullToRefresh, update)
        AppOption.AD_BLOCKING -> AdBlockingItem(form.adBlocking, update)
        // T6.22: AdGuard's list, apart from the ad blocking level, so it works with ads let through.
        AppOption.APP_BANNERS -> SwitchItem(
            stringResource(R.string.field_app_banners), form.hideAppBanners, { on -> update { it.copy(hideAppBanners = on) } },
            summary = stringResource(R.string.field_app_banners_detail),
        )
        // T5.10: hidden in the app; these pages only show elements again.
        AppOption.HIDDEN_ELEMENTS -> HiddenElementsItem(form.hiddenElements, inMenu = form.menu.has(MenuAction.HIDE_ELEMENT), settings.onShowAll) { list -> update { it.copy(hiddenElements = list) } }
        AppOption.MICROPHONE -> SwitchItem(
            stringResource(R.string.field_microphone), form.allowMicrophone, { on -> update { it.copy(allowMicrophone = on) } },
            summary = needs ?: stringResource(R.string.field_microphone_detail), hint = hints["allowMicrophone"], enabled = needs == null,
        )
        AppOption.CAMERA -> SwitchItem(
            stringResource(R.string.field_camera), form.allowCamera, { on -> update { it.copy(allowCamera = on) } },
            summary = needs ?: stringResource(R.string.field_camera_detail), hint = hints["allowCamera"], enabled = needs == null,
        )
        AppOption.NOTIFICATIONS -> SwitchItem(
            stringResource(R.string.field_notifications), form.allowNotifications, { on -> update { it.copy(allowNotifications = on) } },
            summary = stringResource(R.string.field_notifications_detail), hint = hints["allowNotifications"],
        )
        AppOption.LOCATION -> SwitchItem(
            stringResource(R.string.field_location), form.allowLocation, { on -> update { it.copy(allowLocation = on) } },
            summary = needs ?: stringResource(R.string.field_location_detail), hint = hints["allowLocation"], enabled = needs == null,
        )
        // T8.5: the only Power setting that needs a rebuild, since it adds the service's permissions.
        AppOption.STAY_CONNECTED -> SwitchItem(
            stringResource(R.string.field_stay_connected), form.stayConnected, { on -> update { it.copy(stayConnected = on) } },
            summary = needs ?: stringResource(R.string.field_stay_connected_detail), enabled = needs == null,
        )
        // R1.6: without Stay connected a hidden app is paused anyway, so this waits, greyed, for it.
        AppOption.PAUSE_SCREEN_OFF -> {
            val stays = form.stayConnected && opensAs.supports(AppOption.STAY_CONNECTED)
            SwitchItem(
                stringResource(R.string.field_pause_screen_off), form.pauseWhenScreenOff, { on -> update { it.copy(pauseWhenScreenOff = on) } },
                summary = stringResource(if (stays) R.string.field_pause_screen_off_detail else R.string.field_pause_screen_off_needs),
                enabled = stays,
            )
        }
        AppOption.PAUSE_POWER_SAVE -> SwitchItem(
            stringResource(R.string.field_pause_power_save), form.pauseOnPowerSave, { on -> update { it.copy(pauseOnPowerSave = on) } },
            summary = stringResource(R.string.field_pause_power_save_detail),
        )
        AppOption.MULTI_WINDOW -> SwitchItem(
            stringResource(R.string.field_multi_window), form.enableMultiWindow, { on -> update { it.copy(enableMultiWindow = on) } },
            summary = stringResource(R.string.field_multi_window_detail),
        )
        AppOption.DEFAULT_WINDOW -> SizeItem(
            stringResource(R.string.field_window_default), form.defaultWidth, form.defaultHeight,
            { w, h -> update { it.copy(defaultWidth = w, defaultHeight = h) } }, error("defaultWindowDp"),
        )
        AppOption.MIN_WINDOW -> SizeItem(
            stringResource(R.string.field_window_min), form.minWidth, form.minHeight,
            { w, h -> update { it.copy(minWidth = w, minHeight = h) } }, error("minWindowDp"), needs,
        )
        // Where the app can have it, a MenuArrangement stands in its place.
        AppOption.CONTEXT_MENU -> SettingsItem(stringResource(R.string.field_context_menu), summary = needs, enabled = false)
        // The icon is a section (IconSection), and the zoom the app's own (T5.7).
        AppOption.ICON -> Unit
    }
}

/**
 * Discovery's notes as dismissible notifications, with [under] below each; a dismissed note stays hidden while the page
 * is open.
 * A note with an address to open is the Google sign-in note (R3.3), worded here and given Open in
 * Chrome, or Open in browser when Chrome isn't installed; one of the page's [messages] says when there is no browser.
 */
@Composable
internal fun Notes(notes: List<Notice>, messages: MessageState, under: Dp = 0.dp, action: Pair<String, () -> Unit>? = null) {
    var dismissed by rememberSaveable(notes, stateSaver = NoticeSetSaver) { mutableStateOf(emptySet<Notice>()) }
    val context = LocalContext.current
    val chrome = remember(context) { Browser.hasChrome(context) }
    val signInText = stringResource(if (chrome) R.string.google_sign_in_notice else R.string.google_sign_in_notice_browser)
    val openLabel = stringResource(if (chrome) R.string.action_open_in_chrome else R.string.action_open_in_browser)
    // A place for the most notes there were at once, as one that no longer holds has yet to leave its own. The first is
    // there without any, so a note that turns up later grows into it.
    val most = remember { intArrayOf(1) }
    most[0] = maxOf(most[0], notes.size)
    repeat(most[0]) { place ->
        val presence = rememberNoticePresence(notes.getOrNull(place)?.takeIf { it !in dismissed })
        presence.shown?.let { note ->
            val address = note.openInBrowser
            NoticeCard(
                if (address == null) note else note.copy(text = signInText),
                presence,
                onDismiss = { dismissed = dismissed + note },
                modifier = Modifier.padding(top = 12.dp, bottom = under),
                action = address?.let {
                    openLabel to {
                        messages.clearError()
                        if (!Browser.open(context, it, chrome)) messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.no_browser) })
                    }
                } ?: action,
            )
        }
    }
}

/**
 * One tile per icon option (R10.1), then the selected option's settings: Glyph and Background color for
 * Brand and for a website letter, Fill icon canvas for a website image, Background color for Custom.
 */
@Composable
private fun IconSection(
    draft: WebAppDraft,
    onChange: (WebAppDraft) -> Unit,
    loadImage: (String) -> ByteArray,
    storedVersion: Any?,
    error: (String) -> String?,
    hints: Map<String, String>,
) {
    val form = draft.form
    val icons = draft.icons
    fun changeForm(newForm: ProfileForm) = onChange(draft.withForm(newForm))
    var picking by rememberSaveable { mutableStateOf(false) }
    SettingsSection(stringResource(R.string.section_icon), R.drawable.ic_section_icon) {
        IconTiles(
            icons = icons,
            background = form.iconBackground,
            foreground = form.iconForeground,
            newImages = draft.newImages,
            storedVersion = storedVersion,
            loadImage = loadImage,
            onSelect = { onChange(draft.select(it)) },
            onCustom = { picking = true },
        )
        val brand = icons.selected == IconOptions.Option.BRAND && icons.brand != null
        val custom = icons.selected == IconOptions.Option.CUSTOM && icons.custom != null
        // A site without an icon image gets a letter, drawn like the brand glyph.
        val letter = icons.selected == IconOptions.Option.WEBSITE && icons.website.kind == IconRecord.Kind.LETTER
        if (brand || letter) {
            ColorItem(
                stringResource(R.string.field_icon_foreground), form.iconForeground, { changeForm(form.copy(iconForeground = it)) },
                error("iconForeground"), reset = "", emptyLabel = stringResource(R.string.field_auto_contrast),
            )
        }
        if (icons.selected == IconOptions.Option.WEBSITE && icons.website.kind == IconRecord.Kind.IMAGE) {
            SwitchItem(
                stringResource(R.string.field_fill_canvas),
                icons.website.maskable,
                { onChange(draft.withWebsiteFill(it)) },
                summary = stringResource(R.string.field_fill_canvas_detail),
            )
        }
        // The background shows behind the brand glyph or letter and around a custom image.
        if (brand || letter || custom) {
            ColorItem(
                stringResource(R.string.field_icon_background), form.iconBackground, { changeForm(form.copy(iconBackground = it)) },
                error("iconBackground"), reset = draft.siteColors.iconBackgroundOrDefault, hint = hints["iconBackground"],
            )
        }
    }
    if (picking) {
        CustomIconSheet(onPicked = { bytes, maskable, origin -> onChange(draft.withCustomIcon(bytes, maskable, origin)) }, onDismiss = { picking = false })
    }
}

/** Applies a change to the form: the items' one callback. */
private typealias FormUpdate = ((ProfileForm) -> ProfileForm) -> Unit

@Composable
private fun DomainsItem(domains: List<String>, error: String?, update: FormUpdate) {
    var editing by rememberSaveable { mutableStateOf(false) }
    NavigationItem(stringResource(R.string.field_domains), onClick = { editing = true }, summary = domains.joinToString(", "), error = error)
    if (editing) {
        DomainsDialog(domains, onDone = { changed ->
            editing = false
            update { it.copy(internalDomains = changed) }
        }, onDismiss = { editing = false })
    }
}

@Composable
private fun SiteLayoutItem(mode: UaMode, update: FormUpdate) = DropdownItem(
    stringResource(R.string.field_user_agent),
    mode,
    // R3.3: no Auto; the form arrives with this device's layout in its place (ProfileForm.siteLayoutFor).
    listOf(
        UaMode.DESKTOP to stringResource(R.string.ua_desktop),
        UaMode.MOBILE to stringResource(R.string.ua_mobile),
    ),
    { chosen -> update { it.copy(userAgentMode = chosen) } },
    summary = stringResource(if (mode == UaMode.MOBILE) R.string.ua_mobile_detail else R.string.ua_desktop_detail),
)

@Composable
private fun HeaderColorItem(mode: HeaderMode, update: FormUpdate) = DropdownItem(
    stringResource(R.string.field_header_color),
    mode,
    listOf(
        HeaderMode.SYSTEM to stringResource(R.string.header_system),
        HeaderMode.DYNAMIC to stringResource(R.string.header_dynamic),
        HeaderMode.CUSTOM to stringResource(R.string.header_custom),
    ),
    { chosen -> update { it.copy(headerMode = chosen) } },
    summary = stringResource(
        when (mode) {
            HeaderMode.SYSTEM -> R.string.header_system_detail
            HeaderMode.DYNAMIC -> R.string.header_dynamic_detail
            HeaderMode.CUSTOM -> R.string.header_custom_detail
        },
    ),
)

/**
 * T5.12: with no choice yet ([value] null) the switch shows what the app does with the input connected, off
 * with a mouse or trackpad and on with touch alone; the choice is stored only once the user flips it.
 */
@Composable
private fun PullToRefreshItem(value: Boolean?, update: FormUpdate) {
    val finePointer = rememberFinePointer()
    SwitchItem(
        stringResource(R.string.field_pull_to_refresh), value ?: Profile.pullToRefreshFor(finePointer),
        { on -> update { it.copy(pullToRefresh = on) } },
        summary = stringResource(R.string.field_pull_to_refresh_detail),
    )
}

/** T6.19: which lists the app blocks with. */
@Composable
private fun AdBlockingItem(level: AdBlocking, update: FormUpdate) = DropdownItem(
    stringResource(R.string.field_ad_blocking),
    level,
    listOf(
        AdBlocking.OFF to stringResource(R.string.ad_blocking_off),
        AdBlocking.ADS to stringResource(R.string.ad_blocking_standard),
        AdBlocking.ADS_AND_TRACKERS to stringResource(R.string.ad_blocking_strict),
    ),
    { chosen -> update { it.copy(adBlocking = chosen) } },
    summary = stringResource(
        when (level) {
            AdBlocking.OFF -> R.string.ad_blocking_off_detail
            AdBlocking.ADS -> R.string.ad_blocking_standard_detail
            AdBlocking.ADS_AND_TRACKERS -> R.string.ad_blocking_strict_detail
        },
    ),
)

/** A window size as "1280 x 800 dp", which opens the dialog that edits it, or is greyed out and says what it [needs]. */
@Composable
private fun SizeItem(title: String, width: String, height: String, onChange: (String, String) -> Unit, error: String?, needs: String? = null) {
    var editing by rememberSaveable { mutableStateOf(false) }
    NavigationItem(title, { editing = true }, summary = needs ?: stringResource(R.string.window_size, width, height), error = error, enabled = needs == null)
    if (editing) {
        SizeDialog(title, width, height, onDone = { w, h ->
            editing = false
            onChange(w, h)
        }, onDismiss = { editing = false })
    }
}

private fun swatch(hex: String): Color? = runCatching { Color(ProfileForm.color(hex).toColorInt()) }.getOrNull()

/**
 * A color shown as a swatch; tapping edits it in the color dialog, whose reset button sets [reset]
 * (R3.3). [emptyLabel] names what an empty value means.
 */
@Composable
private fun ColorItem(
    title: String,
    value: String,
    onChange: (String) -> Unit,
    error: String?,
    reset: String,
    hint: String? = null,
    emptyLabel: String? = null,
    enabled: Boolean = true,
    /** What a disabled item says in place of its value: what to change above to use it (R1.6). */
    disabledSummary: String? = null,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    SettingsItem(
        title = title,
        summary = when {
            !enabled && disabledSummary != null -> disabledSummary
            value.isEmpty() -> emptyLabel
            else -> ProfileForm.color(value)
        },
        error = error,
        hint = hint,
        enabled = enabled,
        onClick = { editing = true },
        trailing = { if (value.isNotEmpty()) ColorSwatch(swatch(value)) },
    )
    if (editing) {
        ColorDialog(title, value, reset, emptyLabel, onDone = {
            editing = false
            onChange(it)
        }, onDismiss = { editing = false })
    }
}

/** The dialog that edits a window size: its width and its height, side by side. */
@Composable
private fun SizeDialog(title: String, width: String, height: String, onDone: (String, String) -> Unit, onDismiss: () -> Unit) {
    var w by rememberSaveable { mutableStateOf(width) }
    var h by rememberSaveable { mutableStateOf(height) }
    val okay = { onDone(w.trim(), h.trim()) }
    SettingDialog(title, onOkay = okay, onDismiss = onDismiss) { SizeFields(w, { w = it }, h, { h = it }, okay) }
}

/** The fields of a window size's dialog, apart from it so they can be tested where a text field can take focus. */
@Composable
internal fun SizeFields(width: String, onWidth: (String) -> Unit, height: String, onHeight: (String) -> Unit, onOkay: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DialogField(stringResource(R.string.field_width_dp), width, onWidth, KeyboardType.Number, Modifier.weight(1f), onOkay = null)
        DialogField(stringResource(R.string.field_height_dp), height, onHeight, KeyboardType.Number, Modifier.weight(1f), onOkay = onOkay)
    }
}
