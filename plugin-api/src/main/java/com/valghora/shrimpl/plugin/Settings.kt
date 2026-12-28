package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import java.io.InputStream
import java.io.OutputStream

/**
 * One row of a plugin's page in Shrimpl, which draws it as its own (docs/SHRIMPL_SPEC.md R17.6). A kind that a Shrimpl doesn't know isn't shown.
 * [group] is the title of the section it is in; rows with the same one belong together.
 */
sealed interface PluginSetting {
    val key: String
    val title: String
    val detail: String?
    val group: String?

    data class Switch(override val key: String, override val title: String, val on: Boolean, override val detail: String? = null, override val group: String? = null) : PluginSetting

    /** [options] are the value and the name of each. */
    data class Choice(
        override val key: String, override val title: String, val value: String, val options: List<Pair<String, String>>,
        override val detail: String? = null, override val group: String? = null,
    ) : PluginSetting

    /** Text to read, and to copy when [copy] is what to copy. */
    data class Note(override val key: String, override val title: String, val copy: String? = null, override val detail: String? = null, override val group: String? = null) : PluginSetting

    /** Does something in the plugin; with [question], Shrimpl asks it first. */
    data class Button(override val key: String, override val title: String, val question: String? = null, override val detail: String? = null, override val group: String? = null) : PluginSetting

    /** Writes a file where the user wants it, called [fileName] to begin with. With [password], Shrimpl asks for a new one of at least that many characters. */
    data class SaveFile(
        override val key: String, override val title: String, val fileName: String, val password: Int? = null,
        override val detail: String? = null, override val group: String? = null,
    ) : PluginSetting

    /** Reads a file the user picks. With [password], Shrimpl asks for the one it was protected with; with [question], it asks that too. */
    data class OpenFile(
        override val key: String, override val title: String, val password: Boolean = false, val question: String? = null,
        override val detail: String? = null, override val group: String? = null,
    ) : PluginSetting

    /** Opens a page of the plugin's own; Shrimpl says first whose it is. */
    data class Page(override val key: String, override val title: String, val opens: PendingIntent, override val detail: String? = null, override val group: String? = null) : PluginSetting
}

/**
 * The settings of a plugin. Every change returns the sentence to show when it didn't work, or null. Shrimpl reads [list] again
 * after each. Passwords and files go straight through Shrimpl, which keeps neither.
 */
interface PluginSettings {
    suspend fun list(): List<PluginSetting>

    /** A [PluginSetting.Switch] ("true" or "false") or a [PluginSetting.Choice] has the value [value] now. */
    suspend fun set(key: String, value: String): String? = null

    suspend fun press(key: String): String? = null

    /** Writes the file of a [PluginSetting.SaveFile]; [password] is cleared after it returns. */
    suspend fun save(key: String, file: OutputStream, password: CharArray?): String? = null

    /** Reads the file of a [PluginSetting.OpenFile]; [password] is cleared after it returns. */
    suspend fun open(key: String, file: InputStream, password: CharArray?): String? = null
}
