package com.valghora.shrimpl.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.testing.TestTag
import com.valghora.shrimpl.core.update.Release
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.HomeLayout
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.data.InstalledApp
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.testing.TestMode
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.update.UpdateStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "My Apps" (docs/SHRIMPL_SPEC.md R2): the records, and what Android says about each. */
class HomeViewModel(private val container: AppContainer) : ViewModel() {
    val records: StateFlow<List<WebAppRecord>> = container.store.records

    /** Shrimpl's update status; its notice shows a found release until dismissed (R14.4). */
    val updates: StateFlow<UpdateStatus> = container.updates?.status ?: UpdateStatus.NONE

    /** Update on the Home notice (R14.6). */
    fun installUpdate(release: Release) = container.updates?.install(release)

    /** Dismiss on the Home notice: hidden until a newer release (R14.4). */
    fun dismissUpdate(release: Release) = container.updates?.dismiss(release)

    /** What Android said about the apps, read again whenever the screen resumes (R2.2). */
    private val look = MutableStateFlow(Look())

    val templateVersion: Int get() = container.template.version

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

    private val _signingKey = MutableStateFlow<SigningKeyCheck>(SigningKeyCheck.Unknown)

    /** Shrimpl's current signing key, once read; apps signed with another one can't be updated (R11.6). */
    val signingKey: StateFlow<SigningKeyCheck> = _signingKey.asStateFlow()

    init {
        // R11.6: after a reinstall, list the web apps the previous install built.
        viewModelScope.launch { container.recovery.runOnce() }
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
                val packages = records.value.mapTo(mutableSetOf()) { it.packageName }
                Look(packages, packages.mapNotNull { container.installedApp(it, previous[it]) }.associateBy { it.packageName })
            }
            // A damaged key leaves the check Unknown rather than crashing Home on every launch, so
            // Settings stays reachable to restore a backup (R5.2).
            val key = withContext(Dispatchers.IO) {
                try {
                    SigningKeyCheck.Read(container.keys.current()?.fingerprint)
                } catch (_: SigningKeyException) {
                    SigningKeyCheck.Unknown
                }
            }
            _signingKey.value = key
        }
    }

    /**
     * What Home shows of its apps, worked out once each time the records, what's installed or the
     * signing key change, not on each recomposition.
     */
    val apps: StateFlow<HomeApps> = combine(records, look, _signingKey, ::homeApps)
        .stateIn(viewModelScope, SharingStarted.Eagerly, homeApps(records.value, look.value, _signingKey.value))

    // R13: test tags are applied here, once; everything Home shows sees the states they name.
    private fun homeApps(records: List<WebAppRecord>, look: Look, key: SigningKeyCheck): HomeApps {
        val installed = shownInstalled(records, look.installed)
        val otherKey = otherKey(records, installed, key)
        val states = records.associate { it.appId to AppState.of(it.appId in otherKey, it.packageName in installed, updateAvailable(it)) }
        return HomeApps(
            records = records,
            installed = installed,
            otherKey = otherKey,
            states = states,
            outdated = records.filter { states[it.appId] == AppState.UPDATE },
            looked = look.packages,
        )
    }

    /**
     * The [installed] apps last signed with a key other than Shrimpl's current one (none until the key
     * is read, R11.7): they can't be updated, only uninstalled and rebuilt. An app that isn't installed
     * is left out, since any build installs fresh with the current key.
     */
    private fun otherKey(records: List<WebAppRecord>, installed: Map<String, InstalledApp>, key: SigningKeyCheck): Set<String> {
        if (key !is SigningKeyCheck.Read) {
            return records.filter { TestTag.CERT in TestMode.tags(it.profile.name) && it.packageName in installed }.mapTo(mutableSetOf()) { it.appId }
        }
        return records.filter { it.packageName in installed && signedWithOtherKey(it, key.fingerprint) }.mapTo(mutableSetOf()) { it.appId }
    }

    /** The installed apps as the list shows them (R13); apps tagged missing count as not installed. */
    private fun shownInstalled(records: List<WebAppRecord>, installed: Map<String, InstalledApp>): Map<String, InstalledApp> {
        val missing = records.filter { TestTag.MISSING in TestMode.tags(it.profile.name) }.mapTo(mutableSetOf()) { it.packageName }
        return if (missing.isEmpty()) installed else installed - missing
    }

    /** Built with an older template than the bundled one (R11.4), or tagged update (R13). */
    private fun updateAvailable(record: WebAppRecord): Boolean =
        record.updateAvailable(templateVersion) || TestTag.UPDATE in TestMode.tags(record.profile.name)

    /** Fix and Fix all (R11.7): uninstalls [records], then rebuilds them signed with the current key. */
    fun fix(records: List<WebAppRecord>) {
        build.startFix(records.map(::requestFor))
    }

    /** The apps the different-key notice was dismissed for (R11.7). */
    val keyNoticeDismissed: StateFlow<Set<String>> = container.settings.keyNoticeDismissed

    /** Hides the different-key notice for [appIds] (R11.7). */
    fun dismissKeyNotice(appIds: Set<String>) = container.settings.dismissKeyNotice(appIds)

    /** Rebuilds [record] from its saved settings with the next build number: Reinstall, Update or Rebuild (R11.3, R11.4). */
    fun rebuild(record: WebAppRecord) {
        build.start(requestFor(record))
    }

    /** The install method; Update all asks first when it is the system installer, which prompts for each app. */
    val installMethod: StateFlow<InstallMethod> = container.settings.installMethod

    /** Update all (R2.4): rebuilds [records] with the bundled template, one after another. */
    fun updateAll(records: List<WebAppRecord>) {
        build.startAll(records.map(::requestFor))
    }

    private fun requestFor(record: WebAppRecord) = BuildRequest(record.profile, record.iconOptions, newImages = emptyMap(), existing = record)

    /** Removes [record] from Shrimpl; the installed app, if any, stays. */
    fun remove(record: WebAppRecord) {
        viewModelScope.launch { container.store.delete(record.appId) }
    }

    /** What went wrong, such as an uninstall that failed. */
    val messages = MessageState()

    /**
     * Uninstalls the web app (R2.2) with [installer], the method chosen in Settings, and, unless the
     * user chose to [keep] it, removes it from the list. A cancelled or failed uninstall keeps it.
     */
    fun uninstall(record: WebAppRecord, keep: Boolean, installer: Installer = container.installers.preferred()) {
        messages.clearError()
        viewModelScope.launch {
            val result = try {
                installer.uninstall(record.packageName)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                // viewModelScope has no handler: an installer's exception becomes the message, not a crash.
                InstallResult.Failure(e.message ?: e.javaClass.simpleName)
            }
            when (result) {
                InstallResult.Success -> {
                    if (!keep) container.store.delete(record.appId)
                    refresh()
                }
                InstallResult.NeedsUnknownSources, InstallResult.Cancelled -> Unit
                is InstallResult.Failure -> messages.show(AppMessage.error(result.message))
            }
        }
    }
}

/**
 * Home's apps and what each needs (R2.2, R11.7). [installed] holds the installed apps by package name,
 * as the list shows them; [otherKey] the ids of installed apps signed with another key; [states] each
 * app's [AppState] by id; [outdated] the installed apps a newer bundled template can update (R11.4). Whether
 * an app is installed is known only for the package names in [looked].
 */
data class HomeApps(
    val records: List<WebAppRecord> = emptyList(),
    val installed: Map<String, InstalledApp> = emptyMap(),
    val otherKey: Set<String> = emptySet(),
    val states: Map<String, AppState> = emptyMap(),
    val outdated: List<WebAppRecord> = emptyList(),
    val looked: Set<String> = emptySet(),
) {
    /** The apps Fix all fixes (R11.7). */
    val toFix: List<WebAppRecord> = records.filter { it.appId in otherKey }

    /**
     * Installed apps first (R2.2), then the rest, each group in the records' name order. An app nobody looked for yet,
     * such as one just created or recovered after a reinstall (R11.6), is in neither, rather than among the ones that
     * aren't installed.
     */
    val byInstalled: Pair<List<WebAppRecord>, List<WebAppRecord>> = records.filter { it.packageName in looked }.partition { it.packageName in installed }
}

/** The [packages] Android was asked about, and the [installed] ones among them by package name. */
private data class Look(val packages: Set<String> = emptySet(), val installed: Map<String, InstalledApp> = emptyMap())

/** Shrimpl's signing key as Home knows it: not read yet, or read ([fingerprint] null when there is none yet). */
sealed interface SigningKeyCheck {
    data object Unknown : SigningKeyCheck

    data class Read(val fingerprint: String?) : SigningKeyCheck
}

/**
 * [record] was last signed with a key other than [current], Shrimpl's key's fingerprint (R11.7); R13:
 * an app tagged cert behaves as if it were. Whether it is installed is the caller's to check.
 */
fun signedWithOtherKey(record: WebAppRecord, current: String?): Boolean =
    record.signerFingerprint != current || TestTag.CERT in TestMode.tags(record.profile.name)
