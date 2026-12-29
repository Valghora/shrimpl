package com.valghora.shrimpl.apkbuilder

import android.content.Context
import android.util.Log
import com.valghora.shrimpl.core.backend.MIN_KEY_PASSWORD
import com.valghora.shrimpl.core.backend.shortFingerprint
import com.valghora.shrimpl.core.build.SigningKey
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.plugin.Password
import com.valghora.shrimpl.plugin.PluginSetting
import com.valghora.shrimpl.plugin.PluginSettings
import com.valghora.shrimpl.plugin.Question
import com.valghora.shrimpl.plugin.Section
import com.valghora.shrimpl.plugin.SectionIcon
import com.valghora.shrimpl.plugin.SettingKind
import com.valghora.shrimpl.plugin.SettingResult
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The APK Builder's page under Plugins (docs/SHRIMPL_SPEC.md R5.2, R5.4): its signing key, and the export and import of it. The same rows
 * whether the builder is part of Shrimpl or an app of its own, so whoever holds it gives what differs. A failure is a fixed sentence, and its reason goes to the log.
 */
class KeySettings(
    context: Context,
    private val keys: SigningKeyStore,
    /** Whether apps are signed with the key, so that the user is asked before another replaces it. */
    private val hasApps: () -> Boolean,
    /** Whether the user is known to have a copy of the key. */
    private val hasCopy: () -> Boolean,
    /** The user has a copy of the key now. */
    private val onCopied: () -> Unit,
    /** Another key signs from now on. */
    private val onReplaced: () -> Unit,
    /** Whether the page asks for a copy while there is none, and not something else. */
    private val asksForCopy: Boolean = true,
) : PluginSettings {
    private val resources = context.applicationContext.resources

    /** The [key] of a backup that waits for the user's answer, and what to say once it is in place. */
    private class Pending(val key: SigningKey, val done: SettingResult)

    @Volatile
    private var pending: Pending? = null

    override suspend fun list(): List<PluginSetting> {
        var damaged = false
        val fingerprint = try {
            keys.current()?.fingerprint
        } catch (e: SigningKeyException) {
            Log.w(TAG, "The signing key: ${e.message}")
            damaged = true
            null
        }
        val section = Section(text(R.string.settings_signing), SectionIcon.KEY)
        val key = PluginSetting(
            KEY, text(R.string.signing_key), SettingKind.Note(copy = fingerprint, copyLabel = text(R.string.action_copy_fingerprint)),
            detail = fingerprint?.let(::shortFingerprint) ?: text(if (damaged) R.string.signing_unreadable else R.string.signing_none), section,
        )
        val export = SettingKind.SaveFile("shrimpl-signing-key.p12", PKCS12, Password(text(R.string.export_title), text(R.string.export_text), MIN_KEY_PASSWORD))
        val import = SettingKind.OpenFile(listOf(PKCS12, SettingKind.ANY_FILE), Password(text(R.string.restore_title), text(R.string.restore_text), action = text(R.string.action_import)))
        return listOfNotNull(
            PluginSetting(CARD, text(R.string.signing_no_copy), SettingKind.Card(text(R.string.action_export), selects = EXPORT))
                .takeIf { asksForCopy && fingerprint != null && !hasCopy() },
            key,
            PluginSetting(EXPORT, text(R.string.action_export_key), export, section = section, enabled = fingerprint != null),
            PluginSetting(IMPORT, text(R.string.action_restore_key), import, section = section),
        )
    }

    override suspend fun save(key: String, file: OutputStream, password: CharArray?): SettingResult = try {
        file.write(keys.export(requireNotNull(password)))
        onCopied()
        SettingResult.Done(text(R.string.signing_saved))
    } catch (e: IOException) {
        failed(R.string.signing_not_saved, e)
    } catch (e: IllegalArgumentException) {
        failed(R.string.signing_not_saved, e)
    } catch (e: SigningKeyException) {
        failed(R.string.signing_unreadable, e)
    }

    /**
     * Takes the key of a backup. The same key only counts as copied. Another one waits for the user's answer while [hasApps], and also when
     * the current one can't be read, which nobody can compare it with.
     */
    override suspend fun open(key: String, file: InputStream, password: CharArray?): SettingResult {
        pending = null
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            return failed(R.string.signing_file_unreadable, e)
        }
        val backup = try {
            keys.read(bytes, requireNotNull(password))
        } catch (e: SigningKeyException) {
            return failed(R.string.signing_not_opened, e)
        }
        val restored = SettingResult.Done(text(R.string.signing_restored))
        val current = try {
            keys.current()
        } catch (e: SigningKeyException) {
            Log.w(TAG, "The signing key: ${e.message}")
            return replacing(Pending(backup, restored), text(R.string.restore_replace_unreadable))
        }
        return when {
            current?.fingerprint == backup.fingerprint -> SettingResult.Nothing(text(R.string.signing_same)).also { onCopied() }
            // The apps are for the user to uninstall.
            current != null && hasApps() -> {
                val why = listOfNotNull(text(R.string.restore_replace_text), text(R.string.restore_replace_no_copy).takeUnless { hasCopy() })
                replacing(Pending(backup, SettingResult.Done(text(R.string.signing_replaced), toDo = true)), why.joinToString("\n\n"))
            }
            else -> take(Pending(backup, restored))
        }
    }

    private fun replacing(its: Pending, why: String): SettingResult {
        pending = its
        return SettingResult.Ask(Question(text(R.string.restore_replace_title), why, text(R.string.action_replace_key)), REPLACE)
    }

    /** The user agreed to replace the key that apps are signed with. */
    override suspend fun press(key: String): SettingResult {
        // This process began after the question.
        val its = pending ?: return SettingResult.Failed(text(R.string.signing_import_again))
        pending = null
        return take(its)
    }

    private fun take(its: Pending): SettingResult = try {
        keys.replace(its.key)
        onCopied()
        onReplaced()
        its.done
    } catch (e: IOException) {
        failed(R.string.signing_not_saved, e)
    }

    private fun failed(sentence: Int, reason: Exception): SettingResult {
        Log.w(TAG, "The signing key: ${reason.message}")
        return SettingResult.Failed(text(sentence))
    }

    private fun text(id: Int) = resources.getString(id)

    companion object {
        private const val TAG = "KeySettings"
        private const val PKCS12 = "application/x-pkcs12"

        const val KEY = "key"
        const val EXPORT = "export"
        const val IMPORT = "import"
        private const val CARD = "no-copy"
        private const val REPLACE = "replace"
    }
}
