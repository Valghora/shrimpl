package com.valghora.shrimpl.ui.plugins

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.R
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugins.IncludedPlugin
import com.valghora.shrimpl.plugins.InstalledPlugin
import com.valghora.shrimpl.plugins.PluginChanged
import com.valghora.shrimpl.plugins.PluginRows
import com.valghora.shrimpl.plugins.Plugins
import com.valghora.shrimpl.plugins.sentence
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The plugins as Settings lists them, and which of them the user allows (docs/SHRIMPL_SPEC.md R17.7, R17.9). */
class PluginsViewModel(val included: List<IncludedPlugin>, private val plugins: Plugins) : ViewModel() {
    /** The messages of Settings and of every page in it. Kept here, so one about work that goes on while the window is recreated still shows. */
    val messages = MessageState()

    val installed: StateFlow<List<InstalledPlugin>> = plugins.installed

    private val _busy = MutableStateFlow(emptySet<String>())

    /** The package names of the plugins that are being allowed, stopped or asked. */
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    /** Returns once [installed] is what is on the device. */
    suspend fun ready() = plugins.ready()

    /** The settings of [plugin]. */
    fun settings(plugin: InstalledPlugin): PluginRows = plugins.settings(plugin.packageName)

    /** Asks the allowed plugins how they are. */
    fun check() {
        viewModelScope.launch { plugins.check() }
    }

    /** The user allows [plugin] what it asks for. */
    fun allow(plugin: InstalledPlugin) = working(plugin) {
        messages.clearError()
        try {
            plugins.allow(plugin.manifest)
        } catch (e: PluginException) {
            Log.w(TAG, "${plugin.packageName}: ${e.message}")
            messages.show(AppMessage(Tone.ERROR, about = plugin.packageName, text = e.sentence(plugin.manifest.name)))
        } catch (e: IOException) {
            Log.w(TAG, "${plugin.packageName}: ${e.message}")
            messages.show(AppMessage(Tone.ERROR, about = plugin.packageName) { it.getString(if (e is PluginChanged) R.string.plugin_changed else R.string.plugin_allow_failed, plugin.manifest.name) })
        }
    }

    /** The user takes back what they allowed. */
    fun stop(plugin: InstalledPlugin) = working(plugin) {
        messages.clearError()
        try {
            plugins.disallow(plugin.packageName)
        } catch (e: IOException) {
            Log.w(TAG, "${plugin.packageName}: ${e.message}")
            messages.show(AppMessage(Tone.ERROR, about = plugin.packageName) { it.getString(R.string.plugin_stop_failed, plugin.manifest.name) })
        }
    }

    /** Asks a [plugin] that didn't answer once more. */
    fun tryAgain(plugin: InstalledPlugin) = working(plugin) { plugins.check(plugin.packageName) }

    private fun working(plugin: InstalledPlugin, work: suspend () -> Unit) {
        if (plugin.packageName in _busy.value) return
        _busy.update { it + plugin.packageName }
        viewModelScope.launch {
            try {
                work()
            } finally {
                _busy.update { it - plugin.packageName }
            }
        }
    }

    private companion object {
        const val TAG = "PluginsPage"
    }
}
