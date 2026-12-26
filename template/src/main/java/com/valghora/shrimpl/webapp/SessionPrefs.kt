package com.valghora.shrimpl.webapp

import android.content.Context
import androidx.core.content.edit
import com.valghora.shrimpl.core.OptionStore
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.UaStore
import com.valghora.shrimpl.core.ZoomStore
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges
import java.util.UUID

/** ZoomStore, UaStore and OptionStore backed by one private SharedPreferences file (docs/TEMPLATE_SPEC.md T6.1). */
class SessionPrefs(context: Context) : ZoomStore, UaStore, OptionStore {

    private val prefs = context.getSharedPreferences("${WebApp.profile.appId}_session", Context.MODE_PRIVATE)

    override fun load(): Int? = if (prefs.contains(KEY_ZOOM)) prefs.getInt(KEY_ZOOM, 0) else null

    override fun save(value: Int) = prefs.edit { putInt(KEY_ZOOM, value) }

    override fun clear() = prefs.edit { remove(KEY_ZOOM) }

    /** The Site layout chosen in App options (T6.11), one of [liveChoices]. */
    override var userChoice: UaMode?
        get() = liveChoices.userAgentMode
        set(value) {
            liveChoices = liveChoices.copy(userAgentMode = value)
        }

    override var learnedDesktop: Boolean
        get() = prefs.getBoolean(KEY_UA_LEARNED_DESKTOP, false)
        set(value) = prefs.edit { putBoolean(KEY_UA_LEARNED_DESKTOP, value) }

    override var liveChoices: LiveChanges
        get() = LiveChanges.decode(prefs.getString(KEY_LIVE_CHOICES, null))
        set(value) = put(KEY_LIVE_CHOICES, value.takeIf { it != LiveChanges() }?.encode())

    override var waiting: RebuildChanges
        get() = RebuildChanges.decode(prefs.getString(KEY_WAITING, null)) ?: RebuildChanges()
        set(value) = put(KEY_WAITING, value.takeIf { it != RebuildChanges() }?.encode())

    /** The restore in Shrimpl that [waiting] was last taken from (T5.14); null before the first. */
    var restored: Long?
        get() = if (prefs.contains(KEY_RESTORED)) prefs.getLong(KEY_RESTORED, 0) else null
        set(value) = prefs.edit { if (value == null) remove(KEY_RESTORED) else putLong(KEY_RESTORED, value) }

    /**
     * Writes [value], or removes it when null; nothing when that is what is kept, since the app sets these each time
     * it opens.
     */
    private fun put(key: String, value: String?) {
        if (prefs.getString(key, null) == value) return
        prefs.edit { if (value == null) remove(key) else putString(key, value) }
    }

    override var optionsBuild: Long?
        get() = if (prefs.contains(KEY_OPTIONS_BUILD)) prefs.getLong(KEY_OPTIONS_BUILD, 0) else null
        set(value) = prefs.edit { if (value == null) remove(KEY_OPTIONS_BUILD) else putLong(KEY_OPTIONS_BUILD, value) }

    /**
     * Whether the App options hint (T5.8) was dealt with: Dismiss was selected, App options opened or an
     * element was picked to hide. It is about the user, not this build, so a new build keeps it.
     */
    var optionsHintSeen: Boolean
        get() = prefs.getBoolean(KEY_OPTIONS_HINT_SEEN, false)
        set(value) = prefs.edit { putBoolean(KEY_OPTIONS_HINT_SEEN, value) }

    /** A random token the App options shortcut carries, so only that shortcut opens the panel (T5.8). */
    val shortcutToken: String
        get() = prefs.getString(KEY_TOGGLE_TOKEN, null) ?: UUID.randomUUID().toString().also { token ->
            prefs.edit { putString(KEY_TOGGLE_TOKEN, token) }
        }

    /**
     * Whether the app asked Android for [permission] before (T6.5). Android can't tell "never asked"
     * from "Don't allow" chosen twice; with this it can.
     */
    fun wasAsked(permission: String): Boolean = prefs.getBoolean(KEY_ASKED + permission, false)

    /** Records that Android was asked for [permissions] (T6.5). */
    fun markAsked(permissions: List<String>) = prefs.edit { permissions.forEach { putBoolean(KEY_ASKED + it, true) } }

    /** A granted permission starts over: if it is revoked in Settings, Android asks again. */
    fun clearAsked(permissions: List<String>) = prefs.edit { permissions.forEach { remove(KEY_ASKED + it) } }

    /** The SHA-256 of the certificate the user chose to continue with at [site], its host and port (T6.25). */
    fun acceptedCertificate(site: String): String? = prefs.getString(KEY_CERTIFICATE + site, null)

    /** Records that the user continued to [site] with the certificate of [fingerprint] (T6.25). */
    fun acceptCertificate(site: String, fingerprint: String) = put(KEY_CERTIFICATE + site, fingerprint)

    private companion object {
        const val KEY_CERTIFICATE = "certificate_"
        const val KEY_ASKED = "asked_"
        const val KEY_TOGGLE_TOKEN = "toggle_token"
        const val KEY_LIVE_CHOICES = "live_choices"
        const val KEY_WAITING = "waiting_changes"
        const val KEY_RESTORED = "restored"
        const val KEY_OPTIONS_BUILD = "options_build"
        const val KEY_OPTIONS_HINT_SEEN = "options_hint_seen"
        /** The page zoom (T5.7). Older builds kept a text zoom here, which becomes the nearest zoom level. */
        const val KEY_ZOOM = "text_zoom"
        const val KEY_UA_LEARNED_DESKTOP = "ua_learned_desktop"
    }
}
