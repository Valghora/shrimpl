package com.valghora.shrimpl.ui.plugins

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.R
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.PluginSetting
import com.valghora.shrimpl.plugin.Question
import com.valghora.shrimpl.plugin.SettingKind
import com.valghora.shrimpl.plugin.SettingResult
import com.valghora.shrimpl.plugins.PluginRows
import com.valghora.shrimpl.plugins.sentence
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The row [key] of the plugin [plugin], as what a message is about. */
internal data class RowOf(val plugin: String, val key: String)

/**
 * The settings of the plugin [plugin], its ID or package name, called [name], as its page shows and changes them (docs/SHRIMPL_SPEC.md
 * R17.6); [messages] says what came of a change.
 */
class PluginPageViewModel(internal val plugin: String, private val rows: PluginRows, private val name: () -> String, private val messages: MessageState) : ViewModel() {
    private val _list = MutableStateFlow<List<PluginSetting>>(emptyList())

    /** Its rows, none before it has told them. */
    val list: StateFlow<List<PluginSetting>> = _list.asStateFlow()

    private val _silent = MutableStateFlow(false)

    /** Whether it didn't answer when its rows were last read. */
    val silent: StateFlow<Boolean> = _silent.asStateFlow()

    private val _working = MutableStateFlow<String?>(null)

    /** The key of the row whose change is under way. */
    val working: StateFlow<String?> = _working.asStateFlow()

    private val _asking = MutableStateFlow<SettingResult.Ask?>(null)

    /** What the user has to answer before a change goes on. */
    val asking: StateFlow<SettingResult.Ask?> = _asking.asStateFlow()

    // The password dialog's text and the password waiting for the file picker. Held here, not in saved state, so they survive
    // configuration changes but never reach disk.
    val password = TextFieldState()
    val passwordRepeat = TextFieldState()
    private var held: CharArray? = null

    /** Forgets the typed passwords once a dialog closes. */
    fun clearPasswordDrafts() {
        password.clearText()
        passwordRepeat.clearText()
    }

    /** Holds [value] while the user picks where to save, wiping any held before. */
    fun holdPassword(value: CharArray?) {
        held?.fill('\u0000')
        held = value
    }

    /** The held password, handed over once. */
    fun takePassword(): CharArray? = held.also { held = null }

    override fun onCleared() = holdPassword(null)

    /** This device has no app that picks files, so there is nowhere for the row [key] to save to or open from. */
    fun noPicker(key: String) {
        holdPassword(null)
        messages.show(AppMessage(Tone.ERROR, about = RowOf(plugin, key)) { it.getString(R.string.no_file_picker) })
    }

    /** Reads the rows again. */
    fun refresh() {
        viewModelScope.launch { read() }
    }

    private suspend fun read() = try {
        _list.value = rows.list()
        _silent.value = false
    } catch (e: PluginException) {
        Log.w(TAG, "${name()}: ${e.message}")
        _silent.value = true
    }

    /** Gives the switch or choice [setting] the value [value], which shows at once. */
    fun set(setting: PluginSetting, value: String) {
        val kind = when (val now = setting.kind) {
            is SettingKind.Switch -> now.copy(on = value.toBoolean())
            is SettingKind.Choice -> now.copy(value = value)
            else -> now
        }
        _list.value = _list.value.map { if (it.key == setting.key) it.copy(kind = kind) else it }
        change(setting.key) { rows.set(setting.key, value) }
    }

    /** Presses the button [setting], once the user has agreed to its question, if it has one. */
    fun press(setting: PluginSetting) {
        val question = (setting.kind as? SettingKind.Button)?.question
        if (question == null) change(setting.key) { rows.press(setting.key) } else ask(question, setting.key)
    }

    private fun ask(question: Question, key: String) {
        _asking.value = SettingResult.Ask(question, key)
    }

    /** The user answered what was [asking]. */
    fun answer(yes: Boolean) {
        val asked = _asking.value ?: return
        // The change begins first, so that the plugin is kept for it.
        if (yes) change(asked.key) { rows.press(asked.key) }
        _asking.value = null
    }

    /** Has the plugin write the file of [key] to [file]; [password] is wiped either way. */
    fun save(key: String, file: Uri, password: CharArray?) = change(key, password) { rows.save(key, file, password) }

    /** Has the plugin read the file of [key] from [file]; [password] is wiped either way. */
    fun open(key: String, file: Uri, password: CharArray?) = change(key, password) { rows.open(key, file, password) }

    private fun change(key: String, password: CharArray? = null, work: suspend () -> SettingResult) {
        messages.clearError()
        val about = RowOf(plugin, key)
        viewModelScope.launch {
            _working.value = key
            val failed = try {
                told(work(), about)
                null
            } catch (e: PluginException) {
                Log.w(TAG, "${name()}: ${e.message}")
                AppMessage(Tone.ERROR, about = about, text = e.sentence(name()))
            } catch (e: IOException) {
                Log.w(TAG, "${name()}: ${e.message}")
                AppMessage(Tone.ERROR, about = about) { it.getString(R.string.plugin_file_failed) }
            } finally {
                password?.fill('\u0000')
                _working.value = null
            }
            failed?.let(messages::show)
            read()
        }
    }

    private fun told(result: SettingResult, about: RowOf) = when (result) {
        is SettingResult.Done -> result.message?.let { said -> messages.show(AppMessage(Tone.SUCCESS, stays = result.toDo, about = about) { said }) }
        is SettingResult.Nothing -> messages.show(AppMessage(Tone.INFO, about = about) { result.message })
        is SettingResult.Failed -> messages.show(AppMessage(Tone.ERROR, about = about) { result.message })
        is SettingResult.Ask -> {
            ask(result.question, result.key)
            viewModelScope.launch { rows.during { _asking.first { it == null } } }
        }
    }

    private companion object {
        const val TAG = "PluginPage"
    }
}
