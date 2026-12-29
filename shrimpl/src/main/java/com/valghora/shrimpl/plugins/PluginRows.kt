package com.valghora.shrimpl.plugins

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.PluginSetting
import com.valghora.shrimpl.plugin.PluginSettings
import com.valghora.shrimpl.plugin.SettingResult
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A plugin that is part of Shrimpl (docs/SHRIMPL_SPEC.md R17.9), such as the APK builder: its [id], its [name] and its [settings]. */
class IncludedPlugin(val id: String, val name: Wording, val settings: PluginSettings)

/**
 * The rows of a plugin's page (docs/SHRIMPL_SPEC.md R17.6), whether the plugin is part of Shrimpl or an app. Each call can throw a
 * [PluginException], and [save] and [open] an IOException when Shrimpl can't open the file.
 */
interface PluginRows {
    suspend fun list(): List<PluginSetting>
    suspend fun set(key: String, value: String): SettingResult
    suspend fun press(key: String): SettingResult
    suspend fun save(key: String, file: Uri, password: CharArray?): SettingResult
    suspend fun open(key: String, file: Uri, password: CharArray?): SettingResult

    /** Keeps what the plugin asked about ([SettingResult.Ask]) while the user [answers]. */
    suspend fun during(answers: suspend () -> Unit) = answers()
}

/** Those of a plugin that is part of Shrimpl. */
class IncludedRows(context: Context, private val settings: PluginSettings) : PluginRows {
    private val files = context.applicationContext.contentResolver

    override suspend fun list() = withContext(Dispatchers.IO) { settings.list() }

    override suspend fun set(key: String, value: String) = withContext(Dispatchers.IO) { settings.set(key, value) }

    override suspend fun press(key: String) = withContext(Dispatchers.IO) { settings.press(key) }

    override suspend fun save(key: String, file: Uri, password: CharArray?) = withContext(Dispatchers.IO) {
        opened(file) { files.openOutputStream(file, WRITE) }.use { settings.save(key, it, password) }
    }

    override suspend fun open(key: String, file: Uri, password: CharArray?) = withContext(Dispatchers.IO) {
        opened(file) { files.openInputStream(file) }.use { settings.open(key, it, password) }
    }
}

/** Those of a plugin that is an app, over its [link]. The file is opened here, so the plugin gets that one file and no address of it. */
internal class PluginAppRows(
    context: Context,
    private val link: PluginLink,
    /** A change was made, which can change what the plugin says about itself, such as the key it signs with. */
    private val changed: suspend () -> Unit,
) : PluginRows {
    private val files = context.applicationContext.contentResolver

    override suspend fun list() = link.call { it.settings() }

    override suspend fun during(answers: suspend () -> Unit) = link.hold(answers)

    override suspend fun set(key: String, value: String) = change { it.set(key, value) }

    override suspend fun press(key: String) = change { it.press(key) }

    override suspend fun save(key: String, file: Uri, password: CharArray?) = with(file, WRITE) { change { plugin -> plugin.save(key, it, password) } }

    override suspend fun open(key: String, file: Uri, password: CharArray?) = with(file, READ) { change { plugin -> plugin.read(key, it, password) } }

    /** A change is asked for once: it can have been made although the plugin went before it said so. Reading the rows first finds one that was gone already. */
    private suspend fun change(work: suspend (PluginClient) -> SettingResult): SettingResult = link.use {
        call { it.settings() }
        once(work).also { changed() }
    }

    private suspend fun with(file: Uri, mode: String, work: suspend (ParcelFileDescriptor) -> SettingResult) = withContext(Dispatchers.IO) {
        opened(file) { files.openFileDescriptor(file, mode) }.use { work(it) }
    }
}

/** What to tell the user when the plugin [name] fails with this; the log has the rest. */
internal fun PluginException.sentence(name: String): Wording = {
    it.getString(
        when (error) {
            PluginError.NO_ANSWER -> R.string.plugin_no_answer
            PluginError.STOPPED -> R.string.plugin_ended
            PluginError.GONE -> R.string.plugin_gone
            PluginError.NOT_ALLOWED -> R.string.plugin_not_allowed
            PluginError.TOO_NEW -> R.string.plugin_needs_newer
            else -> R.string.plugin_failed
        },
        name,
    )
}

private const val READ = "r"

/** Over what the file has, which "w" alone would leave the end of. */
private const val WRITE = "wt"

/** A provider can answer with nothing, or fail with exceptions of its own, where there is no such file any more. */
private fun <T : Any> opened(file: Uri, open: () -> T?): T = try {
    open() ?: throw FileNotFoundException("$file")
} catch (e: SecurityException) {
    throw IOException(e)
} catch (e: IllegalArgumentException) {
    throw IOException(e)
}
