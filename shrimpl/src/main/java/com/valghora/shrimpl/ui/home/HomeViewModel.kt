package com.valghora.shrimpl.ui.home

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.testing.TestTag
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.data.InstalledApp
import com.valghora.shrimpl.sites.ClosedApps
import com.valghora.shrimpl.testing.TestMode
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.build.BuildController
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.dataLater
import com.valghora.shrimpl.ui.common.openApp
import com.valghora.shrimpl.ui.common.removeApp
import com.valghora.shrimpl.ui.common.siteOf
import com.valghora.shrimpl.update.UpdateStatus
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "My Apps" (docs/SHRIMPL_SPEC.md R2): the records, and what Android says about each. */
class HomeViewModel(private val container: AppContainer) : ViewModel() {
    val records: StateFlow<List<WebAppRecord>> = container.store.records

    /** Shrimpl's update status; its notice shows a found release until dismissed (R14.4). */
    val updates: StateFlow<UpdateStatus> = container.updates?.status ?: UpdateStatus.NONE

    /** The Home notice's text, which takes the release's version (R14.4); null in a build that finds none (R12.8). */
    val updateText: Int? = container.updates?.notice

    /** Update on the Home notice (R14.6). */
    fun installUpdate(release: Release) = container.updates?.install(release)

    /** Dismiss on the Home notice: hidden until a newer release (R14.4). */
    fun dismissUpdate(release: Release) = container.updates?.dismiss(release)

    /** What Android said about the apps, read again whenever the screen resumes (R2.2). */
    private val look = MutableStateFlow(Look())

    private val _takeShortcuts = MutableStateFlow<Set<BackendRef>>(emptySet())

    /** The backends whose apps can have a shortcut, as of the last [refresh] (R16.8). */
    val takeShortcuts: StateFlow<Set<BackendRef>> = _takeShortcuts.asStateFlow()

    /** What tapping an app does (R2.5). */
    val clickAction: StateFlow<ClickAction> = container.settings.clickAction
    val layout: StateFlow<HomeLayout> = container.settings.homeLayout

    /** Tapping an installed app with a pending action does that action (R2.5). */
    val resolveOnTap: StateFlow<Boolean> = container.settings.resolveOnTap
    val hapticFeedback: StateFlow<Boolean> = container.settings.hapticFeedback
    val badgeTheme: StateFlow<BadgeTheme> = container.settings.badgeTheme

    /** Switches between rows and tiles, and keeps the choice (R2.6). */
    fun setLayout(layout: HomeLayout) = container.settings.setHomeLayout(layout)

    val build = BuildController(container, viewModelScope)

    private val _keys = MutableStateFlow<Map<BackendRef, SigningKeyCheck>>(emptyMap())

    /** The current signing key of each backend that has one, once read; apps signed with another one can't be updated (R11.6). */
    val keys: StateFlow<Map<BackendRef, SigningKeyCheck>> = _keys.asStateFlow()

    init {
        viewModelScope.launch {
            container.plugins.ready()
            container.backends.changes.collectIndexed { i, _ ->
                // R11.6: after a reinstall, list the web apps the previous install built; a build that makes none has none to list.
                if (container.backends.builder != null) container.recovery.runOnce()
                // One that is back is no longer dismissed, in case it goes again (R17.10).
                container.settings.setPluginNoticeDismissed(container.settings.pluginNoticeDismissed.value - container.backends.plugins.mapNotNull { it.ref.packageName }.toSet())
                if (i > 0) refresh()
            }
        }
        // Beside the list, Settings can import a key while the list stays on screen: Fix must not uninstall an app that has it (R11.7).
        viewModelScope.launch { container.keyReplaced.drop(1).collect { refresh() } }
    }

    /** The refresh running now; a new one replaces it, so an older one can't publish after it. */
    private var refreshJob: Job? = null

    /**
     * Reads which apps are installed and the current signing key again, off the main thread (R2.2).
     * An app whose package is unchanged keeps its [InstalledApp], icon included.
     */
    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val previous = look.value.installed
            look.value = withContext(Dispatchers.IO) {
                val packages = records.value.filter { container.backends.of(it).installsApps }.mapTo(mutableSetOf()) { it.packageName }
                val installed = packages.mapNotNull { container.installedApp(it, previous[it]) }.associateBy { it.packageName }
                val shrimpls = installed.values.mapNotNullTo(mutableSetOf()) { it.otherShrimpl?.packageName }.filterTo(mutableSetOf(), container::isInstalled)
                Look(packages, installed, shrimpls, done = true)
            }
            _takeShortcuts.value = container.backends.all.filter { it is DirectBackend && it.takesShortcuts() }.mapTo(mutableSetOf()) { it.ref }
            // A damaged key leaves the check Unknown rather than crashing Home on every launch, so
            // Settings stays reachable to restore a backup (R5.2).
            _keys.value = withContext(Dispatchers.IO) { container.backends.keys() }
        }
    }

    /**
     * What Home shows of its apps, worked out once each time the records, what's installed or the
     * signing key change, not on each recomposition.
     */
    val apps: StateFlow<HomeApps> = combine(records, look, _keys, container.backends.changes) { records, look, keys, _ -> homeApps(records, look, keys) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, homeApps(records.value, look.value, _keys.value))

    // R13: test tags are applied here, once; everything Home shows sees the states they name.
    private fun homeApps(records: List<WebAppRecord>, look: Look, keys: Map<BackendRef, SigningKeyCheck>): HomeApps {
        val installed = shownInstalled(records, look.installed)
        val windows = records.filterNot { container.backends.of(it).installsApps }.mapTo(mutableSetOf()) { it.appId }
        val others = otherShrimpls(records - windows, installed, look.shrimpls, keys)
        val elsewhere = others.mapTo(mutableSetOf()) { it.record.appId }
        val otherKey = otherKey(records - windows - elsewhere, installed, keys)
        val away = records.mapNotNull { record -> container.backends.of(record).away?.let { record to it } }.toMap()
        val states = records.associate {
            it.appId to AppState.of(
                it.appId in otherKey, it.appId in windows || it.packageName in installed, updateAvailable(it), waiting = it.waits, elsewhere = it.appId in elsewhere, away = it in away,
            )
        }
        return HomeApps(
            records = records,
            installed = installed,
            otherKey = otherKey,
            otherShrimpls = others,
            states = states,
            away = away.mapKeys { it.key.appId },
            awayNotices = away.filterKeys { it.packageName in installed }.values.filter { it.why != Away.Why.STOPPED }.groupingBy { it }.eachCount().map { (away, apps) -> AwayApps(away, apps, container.backends.builder != null) },
            outdated = records.filter { states[it.appId] == AppState.UPDATE },
            looked = look.packages,
            windows = windows,
            ready = look.done,
        )
    }

    /**
     * The [installed] apps last signed with a key other than Shrimpl's current one (none until the key
     * is read, R11.7): they can't be updated, only uninstalled and rebuilt. An app that isn't installed
     * is left out, since any build installs fresh with the current key.
     */
    private fun otherKey(records: List<WebAppRecord>, installed: Map<String, InstalledApp>, keys: Map<BackendRef, SigningKeyCheck>): Set<String> =
        records.filter { it.packageName in installed && signedWithOtherKey(it, keys[it.backend], installed.getValue(it.packageName).signer) }.mapTo(mutableSetOf()) { it.appId }

    /**
     * The [installed] apps that another Shrimpl built (R11.14), those of [shrimpls] still on the device. What Android says of their signer
     * and what they say of themselves counts, since that Shrimpl can have built them again.
     */
    private fun otherShrimpls(
        records: List<WebAppRecord>,
        installed: Map<String, InstalledApp>,
        shrimpls: Set<String>,
        keys: Map<BackendRef, SigningKeyCheck>,
    ): List<OtherShrimplsApp> = records.mapNotNull { record ->
        val app = installed[record.packageName]?.takeIf { container.isOtherShrimpls(record, it) } ?: return@mapNotNull null
        val its = app.otherShrimpl?.record
        OtherShrimplsApp(
            record,
            otherKey = signedWithOtherKey(record.copy(signerFingerprint = app.signer), keys[record.backend], app.signer),
            changed = record.updatedAt > app.lastUpdated,
            site = siteOf((its?.let(record::caughtUp) ?: record).wanted.startUrl),
            readable = its != null,
            newer = its != null && its.templateVersion > container.backends.builder(record.backend).templateVersion,
            withShrimpl = app.otherShrimpl?.packageName in shrimpls,
        )
    }

    private operator fun List<WebAppRecord>.minus(appIds: Set<String>) = filterNot { it.appId in appIds }

    /** The installed apps as the list shows them (R13); apps tagged missing count as not installed. */
    private fun shownInstalled(records: List<WebAppRecord>, installed: Map<String, InstalledApp>): Map<String, InstalledApp> {
        val missing = records.filter { TestTag.MISSING in TestMode.tags(it.profile.name) }.mapTo(mutableSetOf()) { it.packageName }
        return if (missing.isEmpty()) installed else installed - missing
    }

    /** Built with an older template than the bundled one (R11.4), or tagged update (R13). */
    private fun updateAvailable(record: WebAppRecord): Boolean =
        container.backends.of(record).hasUpdate(record) || TestTag.UPDATE in TestMode.tags(record.profile.name)

    /** Fix and Fix all (R11.7): uninstalls [records], then rebuilds them signed with the current key. */
    fun fix(records: List<WebAppRecord>) {
        build.startFix(records.map { BuildOrder.again(it) })
    }

    /**
     * The ones of [apps] that Migrate can ask about, by ID; null when there is none. A message names those of a newer Shrimpl that this one
     * can't read: building one from older settings would lose what it has.
     */
    fun toMigrate(apps: List<OtherShrimplsApp>): List<String>? {
        val (readable, unreadable) = apps.partition { it.readable }
        if (unreadable.isNotEmpty()) sayUnreadable(unreadable.map { it.record.profile.name })
        return readable.map { it.record.appId }.ifEmpty { null }
    }

    private fun sayUnreadable(names: List<String>) =
        messages.show(AppMessage(Tone.INFO, stays = true) { it.getQuantityString(R.plurals.migrate_unreadable, names.size, names.joinToString()) })

    /**
     * Migrate (R11.14): takes over [apps], which another Shrimpl built, and builds them here with the settings they have. One whose settings
     * can't be read or saved stays as it is. [backend] replaces their own, for tests.
     */
    fun migrate(apps: List<OtherShrimplsApp>, backend: BuildingBackend? = null) {
        viewModelScope.launch {
            val records = apps.mapNotNull { app ->
                val name = app.record.profile.name
                try {
                    container.recovery.catchUp(app.record) ?: null.also { sayUnreadable(listOf(name)) }
                } catch (e: IOException) {
                    Log.w(TAG, "Can't save ${app.record.appId}: ${e.message}")
                    messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.migrate_not_saved, name) })
                    null
                }
            }
            build.startMigrate(records.map { BuildOrder.again(it) }, otherKey = apps.filter { it.otherKey }.mapTo(mutableSetOf()) { it.record.appId }, backend)
        }
    }

    /** The plugins whose notice was dismissed (R17.10). */
    val pluginNoticeDismissed: StateFlow<Set<String>> = container.settings.pluginNoticeDismissed

    /** Hides the notice of the plugin of [away] until it was back (R17.10). */
    fun dismissPluginNotice(away: Away) = container.settings.setPluginNoticeDismissed(pluginNoticeDismissed.value + away.packageName)

    /** What the button of [record], an app of the plugin of [away], says when that isn't on the device. */
    fun sayAway(record: WebAppRecord, away: Away) =
        messages.show(
            AppMessage(Tone.INFO) {
                val text = when {
                    record.packageName in apps.value.installed -> R.string.plugin_gone_app
                    container.backends.builder != null -> R.string.plugin_gone_install_instead
                    else -> R.string.plugin_gone_install
                }
                it.getString(text, away.name, record.profile.name)
            },
        )

    /** The apps the notice of another Shrimpl's apps was dismissed for (R11.14). */
    val migrateNoticeDismissed: StateFlow<Set<String>> = container.settings.migrateNoticeDismissed

    /** Hides that notice for [appIds] (R11.14). */
    fun dismissMigrateNotice(appIds: Set<String>) = container.settings.dismissMigrateNotice(appIds)

    /** The apps the different-key notice was dismissed for (R11.7). */
    val keyNoticeDismissed: StateFlow<Set<String>> = container.settings.keyNoticeDismissed

    /** Hides the different-key notice for [appIds] (R11.7). */
    fun dismissKeyNotice(appIds: Set<String>) = container.settings.dismissKeyNotice(appIds)

    /** Rebuilds [record] from its saved settings with the next build number: Reinstall, Update or Rebuild (R11.3, R11.4). */
    fun rebuild(record: WebAppRecord) {
        build.start(BuildOrder.again(record))
    }

    /** Whether Android asks the user about each of [records] as they are built, which Shrimpl says first (R2.4, R11.14). */
    fun asksForEach(records: List<WebAppRecord>) = records.any { container.backends.builder(it.backend).asksEachTime }

    /** Update all (R2.4): rebuilds [records] with the bundled template, one after another. */
    fun updateAll(records: List<WebAppRecord>) {
        build.startAll(records.map { BuildOrder.again(it) })
    }

    /** Removes [record] from Shrimpl; the installed app, if any, stays. A web app in a window of Shrimpl's goes with its data (R16.6). */
    fun remove(record: WebAppRecord) {
        viewModelScope.launch {
            container.removeApp(record, messages) { messages.show(dataLater(it)) }
        }
    }

    /** Web apps that closed without the user closing them, until that was answered (R16.9). */
    val closed: StateFlow<ClosedApps?> = container.windowsWatch.offer

    fun reopen(from: Context) = container.windowsWatch.reopen(from)

    fun dismissClosed() = container.windowsWatch.dismiss()

    /** Opens [record]'s app from the screen [from]. */
    fun open(from: Context, record: WebAppRecord) {
        viewModelScope.launch { container.openApp(from, record, messages) }
    }

    /** Add shortcut in a web app's menu (R16.8). */
    fun addShortcut(record: WebAppRecord) {
        (container.backends.of(record) as? DirectBackend)?.askForShortcut(record)
    }

    /** What went wrong, such as an uninstall that failed. */
    val messages = MessageState()

    /**
     * Uninstalls the web app (R2.2) with [backend], the one that made it, and, unless the
     * user chose to [keep] it, removes it from the list. A cancelled or failed uninstall keeps it.
     */
    fun uninstall(record: WebAppRecord, keep: Boolean, backend: BuildingBackend = container.backends.builder(record.backend)) {
        messages.clearError()
        viewModelScope.launch {
            container.directApps.forget(record.appId)
            when (val result = backend.remove(record.packageName)) {
                RemoveResult.Removed -> {
                    if (!keep) container.store.delete(record.appId)
                    refresh()
                }
                RemoveResult.Kept -> Unit
                is RemoveResult.Failed -> messages.show(AppMessage.error(result.message))
            }
        }
    }
}

/**
 * Home's apps and what each needs (R2.2, R11.7). [installed] holds the installed apps by package name,
 * as the list shows them; [otherKey] the ids of installed apps signed with another key; [otherShrimpls] the installed apps another Shrimpl built (R11.14); [states] each
 * app's [AppState] by id; [away] why the plugin of an app can't be used, by the app's id, and [awayNotices] the ones to tell of (R17.10); [outdated] the installed apps a newer bundled template can update (R11.4). Whether
 * an app is installed is known only for the package names in [looked]. [windows] are the ids of the apps with nothing to
 * install (R16). Nothing shows before Android was asked for the first time ([ready]).
 */
data class HomeApps(
    val records: List<WebAppRecord> = emptyList(),
    val installed: Map<String, InstalledApp> = emptyMap(),
    val otherKey: Set<String> = emptySet(),
    val otherShrimpls: List<OtherShrimplsApp> = emptyList(),
    val states: Map<String, AppState> = emptyMap(),
    val away: Map<String, Away> = emptyMap(),
    val awayNotices: List<AwayApps> = emptyList(),
    val outdated: List<WebAppRecord> = emptyList(),
    val looked: Set<String> = emptySet(),
    val windows: Set<String> = emptySet(),
    val ready: Boolean = false,
) {
    /** Whether [record]'s app can be opened now, as far as is known. */
    fun isThere(record: WebAppRecord) = record.appId in windows || record.packageName in installed

    /** The apps Fix all fixes (R11.7). */
    val toFix: List<WebAppRecord> = records.filter { it.appId in otherKey }

    /**
     * Installed apps first (R2.2), then the rest, each group in the records' name order. An app nobody looked for yet,
     * such as one just created or recovered after a reinstall (R11.6), is in neither, rather than among the ones that
     * aren't installed.
     */
    val byInstalled: Pair<List<WebAppRecord>, List<WebAppRecord>> =
        records.filter { it.appId in windows || it.packageName in looked }.partition(::isThere)
}

/** A plugin that can't be used, how many of its [apps] are installed, and whether something else [canBuild] them. */
data class AwayApps(val away: Away, val apps: Int, val canBuild: Boolean)

/** The [packages] Android was asked about, the [installed] ones among them by package name, and the other [shrimpls] on the device that built any. */
private data class Look(
    val packages: Set<String> = emptySet(),
    val installed: Map<String, InstalledApp> = emptyMap(),
    val shrimpls: Set<String> = emptySet(),
    val done: Boolean = false,
)

private const val TAG = "Shrimpl"

/**
 * [record] was last signed with a key other than [current], its backend's (R11.7), which isn't known while that key isn't
 * read. Where the record doesn't say, the certificate of the [installed] copy counts, as Fix removes that one with all of
 * its data. R13: an app tagged cert behaves as if it were. Whether it is installed is the caller's to check.
 */
fun signedWithOtherKey(record: WebAppRecord, current: SigningKeyCheck?, installed: String): Boolean =
    current is SigningKeyCheck.Read && record.signerFingerprint.ifEmpty { installed } != current.fingerprint || TestTag.CERT in TestMode.tags(record.profile.name)
