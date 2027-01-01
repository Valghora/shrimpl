package com.valghora.shrimpl.ui.edit

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.backend.toSave
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.build.BuildController
import com.valghora.shrimpl.build.BuildState
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.DiscardedChanges
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.common.canHaveApp
import com.valghora.shrimpl.ui.common.openApp
import com.valghora.shrimpl.ui.common.removeApp
import com.valghora.shrimpl.ui.form.atHome
import com.valghora.shrimpl.ui.home.signedWithOtherKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** A web app's settings page (docs/SHRIMPL_SPEC.md R2.3): edits rebuild and update in place. */
class EditViewModel(private val container: AppContainer, val appId: String) : ViewModel() {
    private val _record = MutableStateFlow(container.store.get(appId))
    val record: StateFlow<WebAppRecord?> = _record.asStateFlow()

    /** The record as a draft, made once per record for [dirty] to compare with. */
    private val savedDraft: StateFlow<WebAppDraft?> = _record.map { it?.let(::draftOf) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _record.value?.let(::draftOf))

    private val _draft = MutableStateFlow(savedDraft.value)
    val draft: StateFlow<WebAppDraft?> = _draft.asStateFlow()

    private val _installed = MutableStateFlow<Boolean?>(null)

    /** Null until checked. */
    val installed: StateFlow<Boolean?> = _installed.asStateFlow()

    private val _otherKey = MutableStateFlow(false)

    /**
     * Installed but signed with another key (R11.7): it can't be updated, so Save and Fix uninstall it
     * first, then build it with the current key. False until checked.
     */
    val otherKey: StateFlow<Boolean> = _otherKey.asStateFlow()

    /** Why the plugin that made the app can't be used, if it can't (R17.10). */
    val away: StateFlow<Away?> = combine(_record, container.backends.changes) { record, _ -> record?.let { container.backends.of(it).away } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * What can build the app from now on where the plugin that made it was uninstalled (R17.10); null for any other app, or where nothing can, such as
     * for a site on the local network that no builder here can open.
     */
    val instead: StateFlow<BuildingBackend?> = combine(away, container.discovery.atHome(savedDraft, viewModelScope), container.backends.changes) { away, atHome, _ ->
        if (away?.why != Away.Why.GONE) null else container.backends.all.filterIsInstance<BuildingBackend>().firstOrNull { !atHome || it.opensLocalNetwork }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _updatedBy = MutableStateFlow(emptySet<BackendRef>())

    /** The builders that sign with the key of the installed app, so that it is updated and stays signed in, whichever made it; empty until checked. */
    val updatedBy: StateFlow<Set<BackendRef>> = _updatedBy.asStateFlow()

    /** The site is on the local network, which rules out a window of Shrimpl's (R16.7). */
    val atHome: StateFlow<Boolean> = container.discovery.atHome(_draft, viewModelScope)

    private val _takesShortcuts = MutableStateFlow(false)

    /** Whether the launcher takes shortcuts, as of the last [refresh] (R16.8). */
    val takesShortcuts: StateFlow<Boolean> = _takesShortcuts.asStateFlow()

    /** What went wrong, such as an uninstall that failed, shown over the page (R1.7). */
    val messages = MessageState()

    private val _removed = MutableStateFlow(false)

    /**
     * The app left Shrimpl's list while this page showed it (R2.3): uninstalled or removed from home,
     * say. The page closes.
     */
    val removed: StateFlow<Boolean> = _removed.asStateFlow()

    /** What is on the page is being built (R2.3); Rebuild and Fix build the saved settings, and leave it unsaved. */
    private var saving = false

    val build = BuildController(container, viewModelScope).apply {
        onInstalled = { saved ->
            follow(saved)
            if (saving) _draft.value = draftOf(saved)
            _installed.value = true
            _otherKey.value = false
        }
    }

    /** The draft differs from the saved record (R2.3: Save shows only then). */
    val dirty: StateFlow<Boolean> = combine(savedDraft, _draft) { saved, draft -> saved != null && draft != saved }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // R11.9: the app's own settings can change its record while this page is open.
        viewModelScope.launch {
            container.store.records.collect { records ->
                if (_record.value == null) return@collect
                val saved = records.firstOrNull { it.appId == appId }
                if (saved == null) _removed.value = true else follow(saved)
            }
        }
        // R11.7: a Fix that ended without the app has uninstalled it, so there is nothing left to fix. Every state after a
        // run counts, not only the first after Running, which a run that fails at once can skip.
        viewModelScope.launch {
            build.state.drop(1).collect { if (it !is BuildState.Running) refresh() }
        }
    }

    /** Shows [saved], the app's record now: all of it when the page is unedited, else just the settings that changed. */
    private fun follow(saved: WebAppRecord) {
        val shown = _record.value
        if (shown == null || saved == shown) return
        val draft = _draft.value
        _record.value = saved
        val before = draftOf(shown)
        val now = draftOf(saved)
        _draft.value = when {
            draft == null || draft == before -> now
            else -> draft.copy(form = draft.form.withChanges(before.form, now.form), backend = if (draft.backend == before.backend) now.backend else draft.backend)
        }
    }

    /** A stored icon image, by file name. */
    fun storedImage(file: String): ByteArray = container.store.image(appId, file)

    /**
     * Checks whether the app is installed now, off the main thread. A damaged signing key doesn't
     * crash the page: the app isn't marked as signed with another key until the key can be read (R5.2).
     */
    fun refresh() {
        val record = _record.value ?: return
        viewModelScope.launch {
            val direct = container.backends.of(record) as? DirectBackend
            if (direct != null) {
                _takesShortcuts.value = direct.takesShortcuts()
                _installed.value = true
                _otherKey.value = false
                return@launch
            }
            val (found, otherKey, sameKey) = withContext(Dispatchers.IO) {
                val build = container.installedBuild(record.packageName)
                Triple(
                    build != null, build != null && signedWithOtherKey(record, container.backends.of(record).key?.check(), build.signer),
                    if (build == null) emptySet() else container.backends.keys().filterValues { it == SigningKeyCheck.Read(build.signer) }.keys,
                )
            }
            otherShrimpls = withContext(Dispatchers.IO) { container.isOtherShrimpls(record) }
            _updatedBy.value = sameKey
            _installed.value = found
            _otherKey.value = otherKey
        }
    }

    /** Whether nothing is built for [record]'s app (R4.6), such as one in a window of Shrimpl's, so that it is always there. */
    fun isDirect(record: WebAppRecord) = container.backends.of(record) is DirectBackend

    /** Open in the page's menu. */
    fun open(from: Context) {
        val record = _record.value ?: return
        viewModelScope.launch { container.openApp(from, record, messages) }
    }

    /** Add shortcut in the page's menu (R16.8). */
    fun addShortcut() {
        val record = _record.value ?: return
        (container.backends.of(record) as? DirectBackend)?.askForShortcut(record)
    }

    /** Takes the form's changes, unsaved until Save (R2.3). */
    fun update(draft: WebAppDraft) {
        // The app id is fixed once the web app exists (R11.2).
        _draft.value = draft.copy(form = draft.form.copy(appId = appId))
    }

    /** Discards the unsaved changes (R2.3), so the form shows the saved settings; null when there are none. */
    fun discard(): DiscardedChanges? {
        val saved = _record.value?.let(::draftOf) ?: return null
        val draft = _draft.value ?: return null
        _draft.value = saved
        return if (draft == saved) null else DiscardedChanges(draft, saved)
    }

    /** Shows every hidden element again (R3.3), unsaved; null when none is hidden. */
    fun showAllHidden(): DiscardedChanges? {
        val draft = _draft.value?.takeIf { it.form.hiddenElements.isNotEmpty() } ?: return null
        val shown = draft.copy(form = draft.form.copy(hiddenElements = emptyList()))
        _draft.value = shown
        return DiscardedChanges(draft, shown)
    }

    /** Undo (R2.3): shows [changes] again, unsaved, and keeps what is newer. */
    fun bringBack(changes: DiscardedChanges) {
        _draft.update { now -> now?.let(changes::over) }
    }

    /** What Save does with the current changes (R2.3, R11.10). */
    enum class SaveKind {
        /** The form has errors: nothing is saved. */
        INVALID,

        /** Nothing is built for it: the app is in a window of Shrimpl's, or takes the changes as it is ([WebAppRecord.needsBuild]). */
        LIVE,

        /** An installed app is to open in a window of Shrimpl's: it is uninstalled, which the page asks about first. */
        TO_WINDOW,

        /** An app in a window of Shrimpl's is to be installed, which the page asks about first. */
        TO_INSTALLED,

        /** An installed app is to be built by something else, which the page asks about first. */
        TO_BUILDER,

        /** Anything else: a rebuild, which the page asks about first. */
        REBUILD,
    }

    /** Another Shrimpl has built the app meanwhile (R11.14), and takes no settings from this one. */
    private var otherShrimpls = false

    /** What [draft] of [record] opens its app with. */
    private fun chosen(draft: WebAppDraft, record: WebAppRecord): Backend =
        if (draft.backend == record.backend) container.backends.of(record) else container.backends.of(draft.backend)

    /** What Save would do now (R11.10). */
    fun saveKind(): SaveKind {
        val record = _record.value ?: return SaveKind.INVALID
        val draft = _draft.value ?: return SaveKind.INVALID
        val profile = draft.form.result().profile ?: return SaveKind.INVALID
        val backend = chosen(draft, record)
        if (!backend.opensLocalNetwork && atHome.value) return SaveKind.INVALID
        val toWindow = backend is DirectBackend
        if (draft.backend != record.backend) return if (toWindow) SaveKind.TO_WINDOW else if (isDirect(record)) SaveKind.TO_INSTALLED else SaveKind.TO_BUILDER
        if (toWindow) return SaveKind.LIVE
        val sameIcon = draft.icons == record.iconOptions && draft.newImages.isEmpty()
        // R4.6: nothing can build it now, so what needs a build waits for one.
        if (!container.backends.has(record.backend)) return SaveKind.LIVE
        val live = sameIcon && _installed.value == true && !_otherKey.value && !otherShrimpls && !record.needsBuild(profile)
        return if (live) SaveKind.LIVE else SaveKind.REBUILD
    }

    /** The settings the user made use of that stop working with what the draft chose instead of what the app has (R2.3). */
    fun lost(): List<AppOption> {
        val record = _record.value ?: return emptyList()
        val draft = _draft.value ?: return emptyList()
        return lost(record, container.backends.of(draft.backend), draft.form.result().profile ?: record.profile)
    }

    /** Those that stop working when [builder] builds the app as it is saved ([buildWith]). */
    fun lostWith(builder: BuildingBackend): List<AppOption> = _record.value?.let { lost(it, builder, it.wanted) }.orEmpty()

    private fun lost(record: WebAppRecord, to: Backend, profile: Profile): List<AppOption> {
        val from = container.backends.of(record)
        return profile.used().filter { from.supports(it) && !to.supports(it) }
    }

    /**
     * Saves to the record only (R11.10): the app asks for its settings when it next comes to the front, so
     * nothing is built. Call when [saveKind] is LIVE.
     */
    fun saveLive() {
        val record = _record.value ?: return
        val draft = _draft.value ?: return
        val profile = draft.form.result().profile ?: return
        messages.clearError()
        viewModelScope.launch {
            if (profile.startUrl != record.profile.startUrl && !container.canHaveApp(container.backends.of(record), messages, profile.startUrl)) return@launch
            keep {
                container.directApps.forget(appId)
                if (isDirect(record)) saveDirect(draft, record)
                else container.store.update(appId, draft.newImages) { it.saved(profile, shown = record).withIcons(draft.icons).copy(updatedAt = System.currentTimeMillis()) }
            }
        }
    }

    /** Saves [draft], made of [record], as an app that nothing is built for. What changed in the app since stays. */
    private suspend fun saveDirect(draft: WebAppDraft, record: WebAppRecord): WebAppRecord? {
        val backend = chosen(draft, record) as? DirectBackend ?: return null
        return container.directApps.save(backend, appId, draft.newImages, change(draft, record))
    }

    private fun change(draft: WebAppDraft, record: WebAppRecord): (WebAppRecord) -> Pair<Profile, IconOptions>? {
        val changes = DiscardedChanges(draft, draftOf(record))
        return { now -> (if (now == record) draft else changes.over(draftOf(now))).toSave() }
    }

    /** Shows what [save] saved; when it can't, as with full storage, the edits stay on the page. */
    private suspend fun keep(save: suspend () -> WebAppRecord?) {
        val saved = try {
            save()
        } catch (_: IOException) {
            messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.edit_not_saved) })
            return
        } ?: return
        _record.value = saved
        _draft.value = draftOf(saved)
    }

    /**
     * Has the installed app open in a window of Shrimpl's from now on (R2.3): Android asks to uninstall it, and once it is
     * gone the window takes its place, with a shortcut. Kept, it stays installed, and the page goes back to that.
     * Call when [saveKind] is TO_WINDOW. A test passes the [backend] that uninstalls it.
     */
    fun changeToWindow(backend: BuildingBackend? = null) {
        val record = _record.value ?: return
        val draft = _draft.value ?: return
        messages.clearError()
        viewModelScope.launch {
            if (!container.canHaveApp(chosen(draft, record), messages, draft.form.startUrl)) return@launch
            val installed = container.backends.of(record).installsApps && withContext(Dispatchers.IO) { container.isInstalled(record.packageName) }
            val to = container.backends.of(draft.backend) as? DirectBackend
            if (!installed || to == null) {
                keep { saveDirect(draft, record) }
            } else {
                var end: RemoveResult = RemoveResult.Removed
                keep {
                    container.directApps.replace(to, appId, draft.newImages, change(draft, record)) {
                        (backend ?: container.backends.builder(record.backend)).remove(record.packageName).also { end = it }
                    }
                }
                if (end != RemoveResult.Removed) _draft.update { it?.copy(backend = record.backend) }
                (end as? RemoveResult.Failed)?.let { messages.show(AppMessage.error(it.message)) }
            }
            refresh()
        }
    }

    /**
     * Saves by building the next version and installing it over the current one (R2.3), or for an app
     * signed with another key than its builder has, by fixing it with the changes (R11.7); false on form errors. An app in a window of Shrimpl's is
     * installed by it, and its window goes once that has worked.
     */
    fun save(): Boolean {
        val record = _record.value ?: return false
        val draft = _draft.value ?: return false
        val profile = draft.form.result().profile ?: return false
        val changes = DiscardedChanges(draft, draftOf(record))
        // What changed in the app since, before a Try again say, stays.
        val order = BuildOrder.again(record, draft.backend) { now ->
            val latest = if (now == record) draft else changes.over(draftOf(now))
            BuildRequest(latest.form.result().profile ?: profile, latest.icons, latest.newImages, existing = now)
        }
        saving = true
        val goesFirst = if (saveKind() == SaveKind.TO_BUILDER) uninstalledFor(draft.backend) else _otherKey.value
        if (goesFirst) build.startFix(listOf(order)) else build.start(order)
        return true
    }

    /** Has [builder] build the app from now on, with its saved settings ([instead]). */
    fun buildWith(builder: BackendRef) {
        val record = _record.value ?: return
        saving = false
        val order = BuildOrder.again(record, builder)
        if (uninstalledFor(builder)) build.startFix(listOf(order)) else build.start(order)
    }

    /** Whether the installed copy has to go before [builder] can build the app: it can update only what has its key. */
    private fun uninstalledFor(builder: BackendRef) = _installed.value != false && builder !in _updatedBy.value

    /** Fix (R11.7): uninstalls the app, then builds its saved settings with the current key. */
    fun fix() {
        val record = _record.value ?: return
        saving = false
        build.startFix(listOf(BuildOrder.again(record)))
    }

    /** Builds the stored settings again, e.g. after an uninstall or with a newer template. */
    fun rebuild() {
        val record = _record.value ?: return
        saving = false
        build.start(BuildOrder.again(record))
    }

    /**
     * Uninstalls the app with [backend], the one that made it (R2.3), and, unless the user chose to [keep] it,
     * removes it from the list and leaves the page ([onRemoved]). A cancelled or failed uninstall keeps it.
     * Once gone, the app is no longer signed with another key, so its state is Reinstall, not Fix (R11.7).
     */
    fun uninstall(keep: Boolean, onRemoved: () -> Unit, backend: BuildingBackend? = null) {
        val record = _record.value ?: return
        messages.clearError()
        viewModelScope.launch {
            container.directApps.forget(appId)
            when (val result = (backend ?: container.backends.builder(record.backend)).remove(record.packageName)) {
                RemoveResult.Removed -> if (keep) {
                    _installed.value = false
                    _otherKey.value = false
                } else {
                    container.store.delete(appId)
                    onRemoved()
                }
                RemoveResult.Kept -> Unit
                is RemoveResult.Failed -> messages.show(AppMessage.error(result.message))
            }
        }
    }

    /**
     * Forgets the web app (R2.3); its installed copy, if any, stays. One in a window of Shrimpl's goes with its data, and
     * when some of that has to wait (R16.6), [onLater] gets its name. When it can't go, the page stays and says so.
     */
    fun remove(onRemoved: () -> Unit, onLater: (String) -> Unit) {
        val record = _record.value ?: return
        viewModelScope.launch {
            if (container.removeApp(record, messages, onLater)) onRemoved()
        }
    }

    /** With what waits for the next build (R11.12), so the page shows the settings the app is to have. */
    private fun draftOf(record: WebAppRecord) = WebAppDraft(ProfileForm.from(record.wanted, container.largeOrPc), record.iconOptions, siteColors = record.siteColors ?: SiteColors(), backend = record.backend)
}

/** The settings that differ from what an app does without them, so that the user would miss them. */
private fun Profile.used(): List<AppOption> = listOf(
    AppOption.CAMERA to allowCamera,
    AppOption.MICROPHONE to allowMicrophone,
    AppOption.LOCATION to allowLocation,
    AppOption.NOTIFICATIONS to allowNotifications,
    AppOption.STAY_CONNECTED to stayConnected,
    AppOption.PAUSE_POWER_SAVE to pauseOnPowerSave,
    AppOption.DOMAINS to (internalDomains.size > 1),
    AppOption.SITE_LAYOUT to (userAgentMode != UaMode.AUTO),
    AppOption.HEADER_COLOR to (headerMode != HeaderMode.DYNAMIC),
    AppOption.DARK_MODE to (darkMode != DarkMode.LIGHT),
    AppOption.PULL_TO_REFRESH to (pullToRefresh != null),
    AppOption.AD_BLOCKING to (adBlocking != AdBlocking.OFF),
    AppOption.APP_BANNERS to hideAppBanners,
    AppOption.HIDDEN_ELEMENTS to hiddenElements.isNotEmpty(),
    AppOption.CONTEXT_MENU to (menu != MenuLayout()),
    AppOption.MULTI_WINDOW to enableMultiWindow,
    AppOption.MIN_WINDOW to (minWindowDp != Profile.DEFAULT_MIN_WINDOW),
).filter { it.second }.map { it.first }
