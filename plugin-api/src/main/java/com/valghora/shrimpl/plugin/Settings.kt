package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import java.io.InputStream
import java.io.OutputStream

/**
 * One row of a plugin's page in Shrimpl, which draws it as its own (docs/SHRIMPL_SPEC.md R17.6). [kind] says what it is; a row of a kind that
 * a Shrimpl doesn't know isn't shown. Rows beside each other with the same [section] stand under its title. One that isn't [enabled] is
 * greyed out, and its [detail] says what it needs.
 */
data class PluginSetting(
    val key: String,
    val title: String,
    val kind: SettingKind,
    val detail: String? = null,
    val section: Section? = null,
    val enabled: Boolean = true,
)

/** The title over some rows, and the icon before it. */
data class Section(val title: String, val icon: SectionIcon = SectionIcon.GENERAL)

/** The icons Shrimpl has for sections. One that an older Shrimpl doesn't know becomes [GENERAL]. */
enum class SectionIcon(internal val key: String) {
    GENERAL("general"),
    APPEARANCE("appearance"),
    PAGE("page"),
    WINDOW("window"),
    BLOCKING("blocking"),
    PERMISSIONS("permissions"),
    POWER("power"),
    KEY("key"),
    INSTALL("install"),
    ABOUT("about"),
}

/** What a [PluginSetting] is and does. */
sealed interface SettingKind {
    data class Switch(val on: Boolean) : SettingKind

    /** One of [options], the value and the name of each. */
    data class Choice(val value: String, val options: List<Pair<String, String>>) : SettingKind

    /** Text to read, and to copy when [copy] is what to copy; [copyLabel] names that button. */
    data class Note(val copy: String? = null, val copyLabel: String? = null) : SettingKind

    /** A button with the verb [label] at the row's end; with [question], Shrimpl asks it first. */
    data class Button(val label: String, val question: Question? = null) : SettingKind

    /** Writes a file of the MIME type [type] where the user wants it, called [fileName] to begin with. With [password], Shrimpl asks for a new one first. */
    data class SaveFile(val fileName: String, val type: String = ANY_FILE, val password: Password? = null) : SettingKind

    /** Reads a file of one of the MIME types [types] that the user picks. With [password], Shrimpl then asks for the one it was protected with. */
    data class OpenFile(val types: List<String> = listOf("*/*"), val password: Password? = null) : SettingKind

    /** Opens a page of the plugin's own; Shrimpl says whose it is. */
    data class Page(val opens: PendingIntent) : SettingKind

    /**
     * A card with the title as its text, for what needs the user's attention. Its button [label] selects the row [selects], a button, a file or a
     * page, and the card stands over the rows of that one's section, or at the top of the page without one.
     */
    data class Card(val label: String? = null, val selects: String? = null) : SettingKind

    companion object {
        const val ANY_FILE = "application/octet-stream"
    }
}

/** What Shrimpl asks before something is done: [title] asks it, [text] says what it means, and the button [action] does it. A blank line in [text] starts a paragraph. */
data class Question(val title: String, val text: String, val action: String)

/**
 * The dialog in which Shrimpl asks for a password, of at least [atLeast] characters where it is a new one. [action]: the verb on its button, for
 * a password that is all that is left to ask; without one it says Continue. A blank line in [text] starts a paragraph.
 */
data class Password(val title: String, val text: String, val atLeast: Int = 1, val action: String? = null)

/** What came of a change to a setting. */
sealed interface SettingResult {
    /** It worked. [message] says so where the page doesn't show it, and stays until the user dismisses it if it leaves them something [toDo]. */
    data class Done(val message: String? = null, val toDo: Boolean = false) : SettingResult

    /** There was nothing to do; [message] says why. */
    data class Nothing(val message: String) : SettingResult

    /** It didn't work; [message] is the sentence to show. */
    data class Failed(val message: String) : SettingResult

    /** It depends on the user: Shrimpl asks [question], and on its action calls [PluginSettings.press] with [key]. */
    data class Ask(val question: Question, val key: String) : SettingResult
}

/**
 * The settings of a plugin. Shrimpl reads [list] again after each change. Passwords and files go straight through Shrimpl, which keeps
 * neither. None of these is called on the main thread.
 * Each row needs a key of its own and a title, and a choice one of its values; otherwise the call fails and says which row it is.
 */
interface PluginSettings {
    suspend fun list(): List<PluginSetting>

    /** A [SettingKind.Switch] ("true" or "false") or a [SettingKind.Choice] has the value [value] now. */
    suspend fun set(key: String, value: String): SettingResult = unknown(key)

    /** A [SettingKind.Button] was selected, or a [SettingResult.Ask] answered with its action. */
    suspend fun press(key: String): SettingResult = unknown(key)

    /** Writes the file of a [SettingKind.SaveFile]; [password] is cleared after it returns. */
    suspend fun save(key: String, file: OutputStream, password: CharArray?): SettingResult = unknown(key)

    /** Reads the file of a [SettingKind.OpenFile]; [password] is cleared after it returns. */
    suspend fun open(key: String, file: InputStream, password: CharArray?): SettingResult = unknown(key)

    private fun unknown(key: String): SettingResult = throw PluginException(PluginError.UNKNOWN_CALL, "Setting $key")
}
