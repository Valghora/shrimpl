package com.valghora.shrimpl.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.KeyBackup
import com.valghora.shrimpl.backend.KeyUnreadableException
import com.valghora.shrimpl.backend.OwnKey
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.backend.MIN_KEY_PASSWORD
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.AppSecureTextField
import com.valghora.shrimpl.ui.common.DialogBody
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.NavigationItem
import com.valghora.shrimpl.ui.common.SettingsItem
import com.valghora.shrimpl.ui.common.SettingsSection
import com.valghora.shrimpl.ui.common.Symbols
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.TooltipIconButton
import com.valghora.shrimpl.ui.common.launch
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Signing section of Settings (docs/SHRIMPL_SPEC.md R5.2, R5.4): the signing key, and its export and import, which
 * [messages], the page's, say the end of.
 */
@Composable
fun SigningSection(messages: MessageState) {
    val context = LocalContext.current
    val model = viewModel { SigningKeyViewModel(context.container, messages) }
    val fingerprint by model.fingerprint.collectAsStateWithLifecycle()
    val pendingRestore by model.pendingRestore.collectAsStateWithLifecycle()

    // Export: password first, then where to save. Restore: the file first, then its password.
    var askExportPassword by rememberSaveable { mutableStateOf(false) }
    var restoreUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PKCS12_TYPE)) { uri ->
        val password = model.takeExportPassword()
        if (uri != null && password != null) model.export(context.contentResolver, uri, password) else password?.fill('\u0000')
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }

    SettingsSection(stringResource(R.string.settings_signing), R.drawable.ic_section_signing) {
        // R5.4: the SHA-256 fingerprint of the key's certificate, with a copy button.
        SettingsItem(
            stringResource(R.string.signing_key),
            summary = if (fingerprint == null) stringResource(R.string.signing_none) else null,
            trailing = fingerprint?.let { value ->
                {
                    TooltipIconButton(stringResource(R.string.action_copy_fingerprint), { copyFingerprint(context, value) }) {
                        Icon(Symbols.ContentCopy, contentDescription = stringResource(R.string.action_copy_fingerprint))
                    }
                }
            },
        )
        NavigationItem(stringResource(R.string.action_export_key), { askExportPassword = true }, enabled = fingerprint != null)
        NavigationItem(stringResource(R.string.action_restore_key), { openFile.launch(arrayOf(PKCS12_TYPE, "application/octet-stream"), onNoApp = model::noPicker) })
    }

    if (askExportPassword) {
        PasswordDialog(
            model = model,
            title = R.string.export_title,
            text = R.string.export_text,
            confirm = true,
            onDone = { password ->
                askExportPassword = false
                model.holdExportPassword(password)
                createFile.launch("shrimpl-signing-key.p12", onNoApp = model::noPicker)
            },
            onDismiss = { askExportPassword = false },
        )
    }
    restoreUri?.let { uri ->
        PasswordDialog(
            model = model,
            title = R.string.restore_title,
            text = R.string.restore_text,
            confirm = false,
            onDone = { password ->
                restoreUri = null
                model.restore(context.contentResolver, uri, password)
            },
            onDismiss = { restoreUri = null },
        )
    }
    if (pendingRestore != null) {
        AlertDialog(
            onDismissRequest = model::cancelRestore,
            title = { Text(stringResource(R.string.restore_replace_title)) },
            text = { DialogBody { Text(stringResource(R.string.restore_replace_text)) } },
            confirmButton = { TextButton(onClick = model::confirmRestore) { Text(stringResource(R.string.action_replace_key)) } },
            dismissButton = { TextButton(onClick = model::cancelRestore) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Copies the SHA-256 fingerprint of the key's certificate; Android confirms the copy itself. */
private fun copyFingerprint(context: Context, fingerprint: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.signing_key), fingerprint))
}

/**
 * Asks for the password of a signing key backup; with [confirm], twice. The typed text lives in [model], so it
 * survives rotation and resizing without being written to saved state. The array is the caller's
 * to clear.
 */
@Composable
private fun PasswordDialog(model: SigningKeyViewModel, title: Int, text: Int, confirm: Boolean, onDone: (CharArray) -> Unit, onDismiss: () -> Unit) {
    DisposableEffect(Unit) { onDispose(model::clearPasswordDrafts) }
    val repeat = model.passwordRepeat.takeIf { confirm }
    val usable = SigningKeyViewModel.usable(model.password.text, repeat?.text)
    val done = { onDone(model.password.text.toString().toCharArray()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            DialogBody(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(text))
                PasswordFields(model.password, repeat, onDone = { if (usable) done() })
            }
        },
        confirmButton = { TextButton(onClick = done, enabled = usable) { Text(stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** A password's field, and with [repeat] one to type it again. Enter goes on from the first to the second, and from the last is [onDone]. */
@Composable
internal fun PasswordFields(password: TextFieldState, repeat: TextFieldState?, onDone: () -> Unit) {
    val focus = LocalFocusManager.current
    AppSecureTextField(
        state = password,
        label = stringResource(R.string.field_password),
        supportingText = if (repeat != null) pluralStringResource(R.plurals.password_min, SigningKeyViewModel.MIN_PASSWORD, SigningKeyViewModel.MIN_PASSWORD) else null,
        inDialog = true,
        imeAction = if (repeat != null) ImeAction.Next else ImeAction.Done,
        onImeAction = { if (repeat != null) focus.moveFocus(FocusDirection.Next) else onDone() },
    )
    if (repeat != null) {
        val mismatch = repeat.text.isNotEmpty() && !repeat.text.contentEquals(password.text)
        AppSecureTextField(
            state = repeat,
            label = stringResource(R.string.field_password_repeat),
            isError = mismatch,
            supportingText = if (mismatch) stringResource(R.string.password_mismatch) else null,
            inDialog = true,
            imeAction = ImeAction.Done,
            onImeAction = onDone,
        )
    }
}

private const val PKCS12_TYPE = "application/x-pkcs12"

/** The signing key and its backup, as Settings shows them (docs/SHRIMPL_SPEC.md R5.2); [messages] says what came of exporting or importing it. */
class SigningKeyViewModel(private val container: AppContainer, val messages: MessageState = MessageState()) : ViewModel() {
    private val key = requireNotNull(container.backends.all.firstNotNullOfOrNull { it.key as? OwnKey })

    private val _fingerprint = MutableStateFlow<String?>(null)

    /** The signing certificate's SHA-256, or null before the first web app. */
    val fingerprint: StateFlow<String?> = _fingerprint.asStateFlow()

    /** What went wrong, in a fixed sentence; Android's reason goes to the log. */
    private fun failed(@StringRes text: Int, reason: Exception? = null): AppMessage {
        if (reason != null) Log.w(TAG, "The signing key: ${reason.message}")
        return AppMessage(Tone.ERROR) { it.getString(text) }
    }

    /** Signs with the key in [backup], and says [done]. */
    private fun take(backup: KeyBackup, done: AppMessage): AppMessage = try {
        key.replace(backup)
        container.settings.setKeyBackedUp(true)
        container.keyWasReplaced()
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
    private val _pendingRestore = MutableStateFlow<KeyBackup?>(null)
    val pendingRestore: StateFlow<KeyBackup?> = _pendingRestore.asStateFlow()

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

    /**
     * Writes the key as a PKCS12 file protected by [password] to [uri]
     * (R5.2); the password is wiped either way.
     */
    fun export(resolver: ContentResolver, uri: Uri, password: CharArray) {
        messages.clearError()
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val bytes = key.export(password)
                    requireNotNull(resolver.openOutputStream(uri, "wt")) { "The file can't be opened" }.use { it.write(bytes) }
                    container.settings.setKeyBackedUp(true)
                    AppMessage(Tone.SUCCESS) { it.getString(R.string.signing_saved) }
                } catch (e: IOException) {
                    failed(R.string.signing_not_saved, e)
                } catch (e: IllegalArgumentException) {
                    failed(R.string.signing_not_saved, e)
                } catch (e: KeyUnreadableException) {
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
                    val backup = try {
                        key.read(bytes, password)
                    } catch (e: KeyUnreadableException) {
                        return@withContext failed(R.string.signing_not_opened, e)
                    }
                    val current = key.fingerprint()
                    when {
                        current == backup.fingerprint -> {
                            container.settings.setKeyBackedUp(true)
                            AppMessage(Tone.INFO) { it.getString(R.string.signing_same) }
                        }
                        current != null && container.store.records.value.isNotEmpty() -> {
                            _pendingRestore.value = backup
                            null
                        }
                        else -> take(backup, AppMessage(Tone.SUCCESS) { it.getString(R.string.signing_restored) })
                    }
                } catch (e: IOException) {
                    failed(R.string.backup_unreadable, e)
                } catch (e: IllegalArgumentException) {
                    failed(R.string.backup_unreadable, e)
                } catch (e: KeyUnreadableException) {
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
        val backup = _pendingRestore.value ?: return
        _pendingRestore.value = null
        viewModelScope.launch {
            // The apps are for the user to uninstall, so the message that says so stays.
            val replaced = AppMessage(Tone.SUCCESS, stays = true) { it.getString(R.string.signing_replaced) }
            messages.show(withContext(Dispatchers.IO) { take(backup, replaced) })
            loadFingerprint()
        }
    }

    /** Keeps the current key; the backup that held another one is dropped. */
    fun cancelRestore() {
        _pendingRestore.value = null
    }

    private fun loadFingerprint() {
        viewModelScope.launch {
            _fingerprint.value = withContext(Dispatchers.IO) { (key.check() as? SigningKeyCheck.Read)?.fingerprint }
        }
    }

    companion object {
        const val MIN_PASSWORD = MIN_KEY_PASSWORD

        /** Whether [password] can protect a backup, typed the same in [repeat], or, without one, may open a backup there is. */
        fun usable(password: CharSequence, repeat: CharSequence?): Boolean =
            if (repeat == null) password.isNotEmpty() else password.length >= MIN_PASSWORD && password.contentEquals(repeat)

        private const val TAG = "SigningKeyViewModel"
    }
}
