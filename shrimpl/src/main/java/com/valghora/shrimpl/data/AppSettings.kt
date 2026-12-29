package com.valghora.shrimpl.data

import android.content.Context
import androidx.core.content.edit
import com.valghora.shrimpl.core.update.UpdateFrequency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How Shrimpl installs and uninstalls web apps (docs/SHRIMPL_SPEC.md R6). */
enum class InstallMethod { SESSION, SHEVERY, ROOT }

/**
 * A saved install method's name as the method (R6.2). Shevery replaced the earlier privileged installer,
 * saved as "SHIZUKU", so a choice saved before keeps going through Shevery rather than the system installer.
 */
internal fun installMethodOf(saved: String): InstallMethod? =
    if (saved == LEGACY_SHEVERY) InstallMethod.SHEVERY else runCatching { InstallMethod.valueOf(saved) }.getOrNull()

private const val LEGACY_SHEVERY = "SHIZUKU"

/** Shrimpl's theme (R2.5): the system's light or dark setting, or always light or dark. */
enum class ThemeSetting { SYSTEM, LIGHT, DARK }

/**
 * The colors of home status badges and row buttons (R2.5): Shrimpl's fixed ones, those
 * harmonized with the wallpaper, or the wallpaper's primary container colors.
 */
enum class BadgeTheme { SHRIMPL, HARMONY, MONO }

/** What tapping an app in the home list does (R2.5). */
enum class ClickAction { OPEN, EDIT }

/** How the home screen shows the apps (R2.2): rows, or tiles. */
enum class HomeLayout { LIST, TILES }

/** Shrimpl's own settings (R2.5), in private SharedPreferences. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("shrimpl_settings", Context.MODE_PRIVATE)

    private val _installMethod = MutableStateFlow(
        prefs.getString(KEY_INSTALL_METHOD, null)?.let(::installMethodOf) ?: InstallMethod.SESSION,
    )

    /** How web apps are installed (R6.2); the system installer unless the user picked Shevery or root. */
    val installMethod: StateFlow<InstallMethod> = _installMethod.asStateFlow()

    private val _theme = MutableStateFlow(prefs.getString(KEY_THEME, null)?.let { runCatching { ThemeSetting.valueOf(it) }.getOrNull() } ?: ThemeSetting.SYSTEM)
    val theme: StateFlow<ThemeSetting> = _theme.asStateFlow()

    private val _clickAction = MutableStateFlow(
        prefs.getString(KEY_CLICK_ACTION, null)?.let { runCatching { ClickAction.valueOf(it) }.getOrNull() } ?: ClickAction.EDIT,
    )

    /** What tapping an app in the home list does; Edit unless the user picked Open. */
    val clickAction: StateFlow<ClickAction> = _clickAction.asStateFlow()

    private val _resolveOnTap = MutableStateFlow(prefs.getBoolean(KEY_RESOLVE_ON_CLICK, false))

    /** Tapping an installed app with a pending action (Update or Fix) does that action instead (R2.5); off by default. */
    val resolveOnTap: StateFlow<Boolean> = _resolveOnTap.asStateFlow()

    /** Saves the Resolve on tap switch (R2.5). */
    fun setResolveOnTap(resolve: Boolean) {
        prefs.edit { putBoolean(KEY_RESOLVE_ON_CLICK, resolve) }
        _resolveOnTap.value = resolve
    }

    private val _badgeTheme = MutableStateFlow(
        prefs.getString(KEY_BADGE_THEME, null)?.let { runCatching { BadgeTheme.valueOf(it) }.getOrNull() } ?: BadgeTheme.SHRIMPL,
    )

    /** How home status badges and row buttons are colored (R2.5); Shrimpl's own unless the user picked another. */
    val badgeTheme: StateFlow<BadgeTheme> = _badgeTheme.asStateFlow()

    /** Saves the Badge theme setting; the home screen follows at once (R2.5). */
    fun setBadgeTheme(theme: BadgeTheme) {
        prefs.edit { putString(KEY_BADGE_THEME, theme.name) }
        _badgeTheme.value = theme
    }

    private val _hapticFeedback = MutableStateFlow(prefs.getBoolean(KEY_HAPTIC_FEEDBACK, true))

    /** A long press that opens an app's menu vibrates (R2.5); on by default, like the system's touch feedback. */
    val hapticFeedback: StateFlow<Boolean> = _hapticFeedback.asStateFlow()

    /** Saves the Haptic feedback switch (R2.5). */
    fun setHapticFeedback(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_HAPTIC_FEEDBACK, enabled) }
        _hapticFeedback.value = enabled
    }

    private val _homeLayout = MutableStateFlow(
        prefs.getString(KEY_HOME_LAYOUT, null)?.let { runCatching { HomeLayout.valueOf(it) }.getOrNull() } ?: HomeLayout.LIST,
    )
    val homeLayout: StateFlow<HomeLayout> = _homeLayout.asStateFlow()

    /** Saves the home layout; the home screen switches at once (R2.6). */
    fun setHomeLayout(layout: HomeLayout) {
        prefs.edit { putString(KEY_HOME_LAYOUT, layout.name) }
        _homeLayout.value = layout
    }

    private val _keyBackedUp = MutableStateFlow(prefs.getBoolean(KEY_BACKED_UP, false))
    val keyBackedUp: StateFlow<Boolean> = _keyBackedUp.asStateFlow()

    /** Whether the one-time search has run for web apps that an earlier install of Shrimpl built (R11.6). */
    var recoveryDone: Boolean
        get() = prefs.getBoolean(KEY_RECOVERY_DONE, false)
        set(value) = prefs.edit { putBoolean(KEY_RECOVERY_DONE, value) }

    private val _migrateNoticeDismissed = MutableStateFlow(prefs.getStringSet(KEY_MIGRATE_NOTICE_DISMISSED, null).orEmpty().toSet())

    /** The apps the notice of another Shrimpl's apps (R11.14) was dismissed for; another such app shows it again. */
    val migrateNoticeDismissed: StateFlow<Set<String>> = _migrateNoticeDismissed.asStateFlow()

    /** Hides the notice of another Shrimpl's apps for [appIds] (R11.14). */
    fun dismissMigrateNotice(appIds: Set<String>) {
        prefs.edit { putStringSet(KEY_MIGRATE_NOTICE_DISMISSED, appIds) }
        _migrateNoticeDismissed.value = appIds
    }

    private val _keyNoticeDismissed = MutableStateFlow(prefs.getStringSet(KEY_KEY_NOTICE_DISMISSED, null).orEmpty().toSet())

    /** The apps the different-key notice (R11.7) was dismissed for; another such app shows it again. */
    val keyNoticeDismissed: StateFlow<Set<String>> = _keyNoticeDismissed.asStateFlow()

    /**
     * Hides the different-key notice for [appIds]; another app signed
     * with another key brings it back (R11.7).
     */
    fun dismissKeyNotice(appIds: Set<String>) {
        prefs.edit { putStringSet(KEY_KEY_NOTICE_DISMISSED, appIds) }
        _keyNoticeDismissed.value = appIds
    }

    private val _pluginNoticeDismissed = MutableStateFlow(prefs.getStringSet(KEY_PLUGIN_NOTICE_DISMISSED, null).orEmpty().toSet())

    /** The plugins, by package name, whose notice in My Apps (R17.10) was dismissed. */
    val pluginNoticeDismissed: StateFlow<Set<String>> = _pluginNoticeDismissed.asStateFlow()

    /** Hides the notice of [plugins], and of no others: one that was back since is worth another. */
    fun setPluginNoticeDismissed(plugins: Set<String>) {
        if (plugins == _pluginNoticeDismissed.value) return
        prefs.edit { putStringSet(KEY_PLUGIN_NOTICE_DISMISSED, plugins) }
        _pluginNoticeDismissed.value = plugins
    }

    private val _backupDue = MutableStateFlow(prefs.getBoolean(KEY_PROMPT_DUE, false))

    /** Shrimpl has made its first web app, and the user hasn't answered yet whether to back up the signing key (R5.3). */
    val backupDue: StateFlow<Boolean> = _backupDue.asStateFlow()

    /** A new web app is in the list, signed with a key that has no copy: asks for one, unless the user has answered before. */
    fun askForBackup() {
        if (prefs.getBoolean(KEY_PROMPT_SHOWN, false)) return
        setBackupDue(true)
    }

    /** The user has answered, so nothing asks again. */
    fun setBackupAnswered() {
        prefs.edit { putBoolean(KEY_PROMPT_SHOWN, true) }
        setBackupDue(false)
    }

    private fun setBackupDue(due: Boolean) {
        prefs.edit { putBoolean(KEY_PROMPT_DUE, due) }
        _backupDue.value = due
    }

    /** Saves the install method (R6.2). */
    fun setInstallMethod(method: InstallMethod) {
        prefs.edit { putString(KEY_INSTALL_METHOD, method.name) }
        _installMethod.value = method
    }

    /** Saves the theme; Shrimpl's screens follow at once. */
    fun setTheme(theme: ThemeSetting) {
        prefs.edit { putString(KEY_THEME, theme.name) }
        _theme.value = theme
    }

    /** Saves the default click action (R2.5). */
    fun setClickAction(action: ClickAction) {
        prefs.edit { putString(KEY_CLICK_ACTION, action.name) }
        _clickAction.value = action
    }

    /**
     * Records whether the signing key has been exported or imported;
     * once it has, the backup prompt isn't shown (R5.3).
     */
    fun setKeyBackedUp(backedUp: Boolean) {
        prefs.edit { putBoolean(KEY_BACKED_UP, backedUp) }
        _keyBackedUp.value = backedUp
        if (backedUp) setBackupDue(false)
    }

    /** The version code whose Changelog last showed by itself after an update (R14.7), or null before the first. */
    val notesSeen: Int?
        get() = if (prefs.contains(KEY_NOTES_SEEN)) prefs.getInt(KEY_NOTES_SEEN, 0) else null

    /** Records that the Changelog for [versionCode] was shown after its update (R14.7). */
    fun setNotesSeen(versionCode: Int) {
        prefs.edit { putInt(KEY_NOTES_SEEN, versionCode) }
    }

    private val _updateFrequency = MutableStateFlow(
        prefs.getString(KEY_UPDATE_FREQUENCY, null)?.let { runCatching { UpdateFrequency.valueOf(it) }.getOrNull() } ?: UpdateFrequency.DEFAULT,
    )

    /** How often the background check runs, or Disabled (R14.2); Disabled unless the user picked an interval. */
    val updateFrequency: StateFlow<UpdateFrequency> = _updateFrequency.asStateFlow()

    /** Saves Check for updates (R14.2); the caller reschedules the background check. */
    fun setUpdateFrequency(frequency: UpdateFrequency) {
        prefs.edit { putString(KEY_UPDATE_FREQUENCY, frequency.name) }
        _updateFrequency.value = frequency
    }

    private val _preReleases = MutableStateFlow(prefs.getBoolean(KEY_PRE_RELEASES, false))

    /** Whether update checks count pre-releases (R14.8); off by default. */
    val preReleases: StateFlow<Boolean> = _preReleases.asStateFlow()

    /** Saves Pre-release builds (R14.8); the caller has the last check's result forgotten. */
    fun setPreReleases(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_PRE_RELEASES, enabled) }
        _preReleases.value = enabled
    }

    private companion object {
        const val KEY_UPDATE_FREQUENCY = "update_frequency"
        const val KEY_PRE_RELEASES = "pre_releases"
        const val KEY_INSTALL_METHOD = "install_method"
        const val KEY_THEME = "theme"
        const val KEY_CLICK_ACTION = "click_action"
        const val KEY_HOME_LAYOUT = "home_layout"
        // Invariant: the key keeps its first name, so a saved "Selecting fixes first" choice (string
        // resolve_on_tap) survives the rename (R2.5).
        const val KEY_RESOLVE_ON_CLICK = "resolve_on_click"
        const val KEY_BADGE_THEME = "badge_theme"
        const val KEY_HAPTIC_FEEDBACK = "haptic_feedback"
        const val KEY_BACKED_UP = "key_backed_up"
        const val KEY_NOTES_SEEN = "notes_seen"
        const val KEY_PROMPT_SHOWN = "backup_prompt_shown"
        const val KEY_PROMPT_DUE = "backup_prompt_due"
        const val KEY_RECOVERY_DONE = "recovery_done"
        const val KEY_KEY_NOTICE_DISMISSED = "key_notice_dismissed"
        const val KEY_PLUGIN_NOTICE_DISMISSED = "plugin_notice_dismissed"
        const val KEY_MIGRATE_NOTICE_DISMISSED = "migrate_notice_dismissed"
    }
}
