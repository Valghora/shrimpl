package com.valghora.shrimpl.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.ui.home.signedWithOtherKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    /** The outcome of the last uninstall, shown once. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _removed = MutableStateFlow(false)

    /**
     * The app left Shrimpl's list while this page showed it (R2.3): uninstalled or removed from home,
     * say. The page closes.
     */
    val removed: StateFlow<Boolean> = _removed.asStateFlow()

    /** Uninstall finished: offer to forget the web app too. */

    val build = BuildController(container, viewModelScope).apply {
        onInstalled = { saved ->
            _record.value = saved
            _draft.value = draftOf(saved)
            _installed.value = true
            _otherKey.value = false
        }
    }

    /** The draft differs from the saved record (R2.3: Save shows only then). */
    val dirty: StateFlow<Boolean> = combine(savedDraft, _draft) { saved, draft -> saved != null && draft != saved }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // R11.9: the app's App options panel can change its record while this page is open. Unedited,
        // the page shows the new settings; with edits of its own, the page takes just the panel's.
        viewModelScope.launch {
            container.store.records.collect { records ->
                val shown = _record.value ?: return@collect
                val saved = records.firstOrNull { it.appId == appId }
                if (saved == null) {
                    _removed.value = true
                    return@collect
                }
                if (saved == shown) return@collect
                val draft = _draft.value
                _record.value = saved
                _draft.value = if (draft == null || draft == draftOf(shown)) {
                    draftOf(saved)
                } else {
                    draft.copy(
                        form = draft.form.copy(
                            userAgentMode = saved.profile.userAgentMode,
                            nativeContextMenu = saved.profile.nativeContextMenu,
                            adBlocking = saved.profile.adBlocking,
                            darkMode = saved.profile.darkMode,
                            hideAppBanners = saved.profile.hideAppBanners,
                            pullToRefresh = saved.profile.pullToRefresh,
                            hiddenElements = saved.profile.hiddenElements,
                        ),
                    )
                }
            }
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
            val (found, otherKey) = withContext(Dispatchers.IO) {
                val found = container.isInstalled(record.packageName)
                val otherKey = found && try {
                    signedWithOtherKey(record, container.keys.current()?.fingerprint)
                } catch (_: SigningKeyException) {
                    false
                }
                found to otherKey
            }
            _installed.value = found
            _otherKey.value = otherKey
        }
    }

    /** Takes the form's changes, unsaved until Save (R2.3). */
    fun update(draft: WebAppDraft) {
        // The app id is fixed once the web app exists (R11.2).
        _draft.value = draft.copy(form = draft.form.copy(appId = appId))
    }

    /** Discards unsaved changes: the form goes back to the saved settings (R2.3). */
    fun reset() {
        _draft.value = _record.value?.let(::draftOf)
    }

    /** What Save does with the current changes (R2.3, R11.10). */
    enum class SaveKind {
        /** The form has errors: nothing is saved. */
        INVALID,

        /** Only live settings changed in an installed app: they are saved and reach it without a build. */
        LIVE,

        /** Anything else: a rebuild, which the page asks about first. */
        REBUILD,
    }

    /** What Save would do now (R11.10). */
    fun saveKind(): SaveKind {
        val record = _record.value ?: return SaveKind.INVALID
        val draft = _draft.value ?: return SaveKind.INVALID
        val profile = draft.form.result().profile ?: return SaveKind.INVALID
        val live = _installed.value == true && !_otherKey.value &&
            draft.icons == record.iconOptions && draft.newImages.isEmpty() &&
            !LiveSettings.needsRebuild(record.profile, profile)
        return if (live) SaveKind.LIVE else SaveKind.REBUILD
    }

    /**
     * Saves live settings to the record only (R11.10): the app asks for them when it next comes to the
     * front, so nothing is built. Call when [saveKind] is LIVE.
     */
    fun saveLive() {
        val record = _record.value ?: return
        val profile = _draft.value?.form?.result()?.profile ?: return
        val saved = record.copy(profile = profile, updatedAt = System.currentTimeMillis())
        viewModelScope.launch {
            container.store.save(saved, emptyMap())
            _record.value = saved
            _draft.value = draftOf(saved)
        }
    }

    /**
     * Saves by building the next version and installing it over the current one (R2.3), or for an app
     * signed with another key by fixing it with the changes (R11.7); false on form errors.
     */
    fun save(): Boolean {
        val record = _record.value ?: return false
        val draft = _draft.value ?: return false
        val profile = draft.form.result().profile ?: return false
        val request = BuildRequest(profile, draft.icons, draft.newImages, existing = record)
        if (_otherKey.value) build.startFix(listOf(request)) else build.start(request)
        return true
    }

    /** Fix (R11.7): uninstalls the app, then builds its saved settings with the current key. */
    fun fix() {
        val record = _record.value ?: return
        build.startFix(listOf(BuildRequest(record.profile, record.iconOptions, newImages = emptyMap(), existing = record)))
    }

    /** Builds the stored settings again, e.g. after an uninstall or with a newer template. */
    fun rebuild() {
        val record = _record.value ?: return
        build.start(BuildRequest(record.profile, record.iconOptions, newImages = emptyMap(), existing = record))
    }

    /**
     * Uninstalls the app with the chosen method (R2.3) and, unless the user chose to [keep] it,
     * removes it from the list and leaves the page ([onRemoved]). A cancelled or failed uninstall keeps it.
     * Once gone, the app is no longer signed with another key, so its state is Reinstall, not Fix (R11.7).
     */
    fun uninstall(keep: Boolean, onRemoved: () -> Unit, installer: Installer = container.installers.preferred()) {
        val record = _record.value ?: return
        viewModelScope.launch {
            val result = try {
                installer.uninstall(record.packageName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // viewModelScope has no handler: an installer's exception becomes the message, not a crash.
                InstallResult.Failure(e.message ?: e.javaClass.simpleName)
            }
            when (result) {
                InstallResult.Success -> if (keep) {
                    _installed.value = false
                    _otherKey.value = false
                } else {
                    remove(onRemoved)
                }
                InstallResult.NeedsUnknownSources, InstallResult.Cancelled -> Unit
                is InstallResult.Failure -> _message.value = result.message
            }
        }
    }

    /** Forgets the web app (R2.3); its installed copy, if any, stays. */
    fun remove(onRemoved: () -> Unit) {
        viewModelScope.launch {
            container.store.delete(appId)
            onRemoved()
        }
    }

    /** The message was shown; it isn't shown again. */
    fun messageShown() {
        _message.value = null
    }

    private fun draftOf(record: WebAppRecord) = WebAppDraft(ProfileForm.from(record.profile, container.largeOrPc), record.iconOptions, siteColors = record.siteColors ?: SiteColors())
}
