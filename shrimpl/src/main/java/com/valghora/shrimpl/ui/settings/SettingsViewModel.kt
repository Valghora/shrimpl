package com.valghora.shrimpl.ui.settings

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.core.build.SigningKey
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.data.AppIcon
import com.valghora.shrimpl.data.BadgeTheme
import com.valghora.shrimpl.data.ClickAction
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.data.SigningKeyStore
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.update.UpdateResult
import com.valghora.shrimpl.update.UpdateStatus
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shrimpl's settings (docs/SHRIMPL_SPEC.md R2.5, R2.7, R5.2, R6.2). */
class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val installMethod: StateFlow<InstallMethod> = container.settings.installMethod
    val theme: StateFlow<ThemeSetting> = container.settings.theme
    val clickAction: StateFlow<ClickAction> = container.settings.clickAction
    val resolveOnTap: StateFlow<Boolean> = container.settings.resolveOnTap
    val hapticFeedback: StateFlow<Boolean> = container.settings.hapticFeedback
    val badgeTheme: StateFlow<BadgeTheme> = container.settings.badgeTheme
    val updateFrequency: StateFlow<UpdateFrequency> = container.settings.updateFrequency
    val preReleases: StateFlow<Boolean> = container.settings.preReleases
    val appIcon: StateFlow<AppIcon> = container.launcherIcons.current
    val updateStatus: StateFlow<UpdateStatus> = container.updates?.status ?: UpdateStatus.NONE

    /** Whether this build updates itself, so About offers Check and the check frequency (R14.3, R12.8, R14.10). */
    val selfUpdates: Boolean = container.updates != null

    /** Saves Check for updates and reschedules the background check, or stops it for Disabled (R14.2). */
    fun setUpdateFrequency(frequency: UpdateFrequency) {
        container.updates?.checkEvery(frequency)
    }

    /** Saves Pre-release builds (R14.8). */
    fun setPreReleases(enabled: Boolean) = container.setPreReleases(enabled)

    /** Shows [icon] in the launcher (R2.7). */
    fun setAppIcon(icon: AppIcon) = container.launcherIcons.set(icon)

    /** Check (R14.3). This, [setUpdateFrequency] and [installUpdate] ask first, once (R14.9). */
    fun checkNow() {
        container.updates?.checkNow()
    }

    /** Restore under Update channel (R14.9): updates are back, with the settings they had. */
    fun restoreUpdates() {
        container.updates?.allow()
        container.scheduleUpdateChecks()
        messages.show(AppMessage(Tone.SUCCESS) { it.getString(R.string.update_allowed) })
    }

    /** Update (R14.6): installs the release the latest check found. */
    fun installUpdate() {
        (updateStatus.value.result as? UpdateResult.Available)?.let { container.updates?.install(it.release) }
    }

    /** The install methods this build offers (R6.2, R12.8); Settings shows the choice only when there are two or more. */
    val installMethods: List<InstallMethod> = container.installers.methods

    /** Where a root or Shevery access request stands (the Request Access button's states). */
    enum class Access { NOT_REQUESTED, REQUESTING, GRANTED, FAILED }

    // Shevery can be checked without a prompt, so a permission granted earlier shows as Success.
    private val access = installMethods.associateWith { method ->
        MutableStateFlow(if (container.installers.of(method).grantedWithoutAsking()) Access.GRANTED else Access.NOT_REQUESTED)
    }

    /** Where [method]'s access request stands; only for a method in [installMethods]. */
    fun access(method: InstallMethod): StateFlow<Access> = access.getValue(method)

    private val _fingerprint = MutableStateFlow<String?>(null)

    /** The signing certificate's SHA-256, or null before the first web app. */
    val fingerprint: StateFlow<String?> = _fingerprint.asStateFlow()

    /** What came of exporting or importing the key, or of bringing updates back. */
    val messages = MessageState()

    /** What went wrong, in a fixed sentence; Android's reason goes to the log. */
    private fun failed(@StringRes text: Int, reason: Exception? = null): AppMessage {
        if (reason != null) Log.w(TAG, "The signing key: ${reason.message}")
        return AppMessage(Tone.ERROR) { it.getString(text) }
    }

    /** Signs with [key], which came from a backup, and says [done]. */
    private fun take(key: SigningKey, done: AppMessage): AppMessage = try {
        container.keys.replace(key)
        container.settings.setKeyBackedUp(true)
        done
    } catch (e: IOException) {
        failed(R.string.signing_not_saved, e)
    }

    /** This device has no app that picks files, so there is nowhere to export to or import from. */
    fun noPicker() {
        takeExportPassword()?.fill('\u0000')
        messages.show(failed(R.string.no_file_picker))
    }

    /** A backup that holds a different key while web apps exist: the user must confirm (R5.2). */
    private val _pendingRestore = MutableStateFlow<SigningKey?>(null)
    val pendingRestore: StateFlow<SigningKey?> = _pendingRestore.asStateFlow()

    // The password dialog's text and the password waiting for the export file picker. Held here, not
    // in saved state, so they survive configuration changes but never reach disk.
    val password = TextFieldState()
    val passwordRepeat = TextFieldState()
    private var exportPassword: CharArray? = null

    /** Forgets the typed passwords once a dialog closes. */
    fun clearPasswordDrafts() {
        password.clearText()
        passwordRepeat.clearText()
    }

    /** Holds the export password while the user picks where to save, wiping any held before. */
    fun holdExportPassword(value: CharArray) {
        exportPassword?.fill('\u0000')
        exportPassword = value
    }

    /** The held export password, handed over once. */
    fun takeExportPassword(): CharArray? = exportPassword.also { exportPassword = null }

    override fun onCleared() {
        exportPassword?.fill('\u0000')
    }

    init {
        loadFingerprint()
    }

    /** Picks how web apps are installed; root and Shevery access are requested with [requestAccess]. */
    fun selectMethod(method: InstallMethod) = container.settings.setInstallMethod(method)

    /** Asks for root (the root manager's prompt) or Shevery (its permission dialog). */
    fun requestAccess(method: InstallMethod) {
        val state = access[method] ?: return
        if (method == InstallMethod.SESSION) return
        viewModelScope.launch {
            state.value = Access.REQUESTING
            state.value = if (container.installers.of(method).requestAccess()) Access.GRANTED else Access.FAILED
        }
    }

    /** Saves the theme (R2.5). */
    fun setTheme(theme: ThemeSetting) = container.settings.setTheme(theme)

    /** Saves the default click action (R2.5). */
    fun setClickAction(action: ClickAction) = container.settings.setClickAction(action)

    /** Saves the Resolve on tap switch (R2.5). */
    fun setResolveOnTap(resolve: Boolean) = container.settings.setResolveOnTap(resolve)

    /** Saves the Badge theme setting (R2.5). */
    fun setBadgeTheme(theme: BadgeTheme) = container.settings.setBadgeTheme(theme)

    /** Saves the Haptic feedback switch (R2.5). */
    fun setHapticFeedback(enabled: Boolean) = container.settings.setHapticFeedback(enabled)

    /**
     * Writes the key as a PKCS12 file protected by [password] to [uri]
     * (R5.2); the password is wiped either way.
     */
    fun export(resolver: ContentResolver, uri: Uri, password: CharArray) {
        messages.clearError()
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val bytes = container.keys.export(password)
                    requireNotNull(resolver.openOutputStream(uri, "wt")) { "The file can't be opened" }.use { it.write(bytes) }
                    container.settings.setKeyBackedUp(true)
                    AppMessage(Tone.SUCCESS) { it.getString(R.string.signing_saved) }
                } catch (e: IOException) {
                    failed(R.string.signing_not_saved, e)
                } catch (e: IllegalArgumentException) {
                    failed(R.string.signing_not_saved, e)
                } catch (e: SigningKeyException) {
                    failed(R.string.signing_unreadable, e)
                } finally {
                    password.fill('\u0000')
                }
            }
            messages.show(outcome)
            loadFingerprint()
        }
    }

    /**
     * Reads a key backup from [uri] (R5.2). The same key only counts as backed up; a
     * different key while apps exist waits for the user to confirm ([pendingRestore]);
     * otherwise it replaces the key. The password is wiped either way.
     */
    fun restore(resolver: ContentResolver, uri: Uri, password: CharArray) {
        messages.clearError()
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val bytes = requireNotNull(resolver.openInputStream(uri)) { "The file can't be opened" }.use { it.readBytes() }
                    val key = try {
                        container.keys.read(bytes, password)
                    } catch (e: SigningKeyException) {
                        return@withContext failed(R.string.signing_not_opened, e)
                    }
                    val current = if (container.keys.exists()) container.keys.current() else null
                    when {
                        current?.fingerprint == key.fingerprint -> {
                            container.settings.setKeyBackedUp(true)
                            AppMessage(Tone.INFO) { it.getString(R.string.signing_same) }
                        }
                        current != null && container.store.records.value.isNotEmpty() -> {
                            _pendingRestore.value = key
                            null
                        }
                        else -> take(key, AppMessage(Tone.SUCCESS) { it.getString(R.string.signing_restored) })
                    }
                } catch (e: IOException) {
                    failed(R.string.backup_unreadable, e)
                } catch (e: IllegalArgumentException) {
                    failed(R.string.backup_unreadable, e)
                } catch (e: SigningKeyException) {
                    // The key in use, which the backup's is compared with.
                    failed(R.string.signing_unreadable, e)
                } finally {
                    password.fill('\u0000')
                }
            }
            if (outcome != null) messages.show(outcome)
            loadFingerprint()
        }
    }

    /** Replaces the key although existing web apps were signed with another one. */
    fun confirmRestore() {
        val key = _pendingRestore.value ?: return
        _pendingRestore.value = null
        viewModelScope.launch {
            // The apps are for the user to uninstall, so the message that says so stays.
            val replaced = AppMessage(Tone.SUCCESS, stays = true) { it.getString(R.string.signing_replaced) }
            messages.show(withContext(Dispatchers.IO) { take(key, replaced) })
            loadFingerprint()
        }
    }

    /** Keeps the current key; the backup that held another one is dropped. */
    fun cancelRestore() {
        _pendingRestore.value = null
    }

    private fun loadFingerprint() {
        viewModelScope.launch {
            _fingerprint.value = withContext(Dispatchers.IO) {
                try {
                    container.keys.current()?.fingerprint
                } catch (_: SigningKeyException) {
                    null
                }
            }
        }
    }

    companion object {
        const val MIN_PASSWORD = SigningKeyStore.MIN_PASSWORD

        /** Whether [password] can protect a backup, typed the same in [repeat], or, without one, may open a backup there is. */
        fun usable(password: CharSequence, repeat: CharSequence?): Boolean =
            if (repeat == null) password.isNotEmpty() else password.length >= MIN_PASSWORD && password.contentEquals(repeat)

        private const val TAG = "SettingsViewModel"
    }
}
