package com.valghora.shrimpl.runtime

import android.Manifest
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Which address an installed web app's permissions were allowed for (docs/TEMPLATE_SPEC.md T6.5), in [prefs]. Android allows the app and doesn't
 * know its site, which an update can change; after that the user is asked for the new one. What they refuse stays off until another [build], as
 * whatever they choose in the app does (T5.8).
 */
class AddressPermissions(private val prefs: SharedPreferences, private val build: () -> Long) {
    /**
     * The app starts with its site at [host], and has the permissions that [has] says. The first time there is none to compare with: an app
     * that was installed before this was kept goes on without a question.
     */
    fun startsAt(host: String, has: (permission: String) -> Boolean) {
        val before = prefs.getString(HOST, null)
        if (before == host) return
        val held = if (before == null) emptyList() else KINDS.filter { kind -> kind.any(has) }.flatten()
        prefs.edit {
            putString(HOST, host)
            KINDS.flatten().forEach { remove(ASKS + it) }
            // Without a build that refused it: the user hasn't answered.
            held.forEach { putLong(ASKS + it, NOBODY) }
        }
    }

    /** Whether the user has yet to allow the site [permission], or refused it. Quick, and safe on every thread. */
    fun asks(permission: String): Boolean = prefs.contains(ASKS + permission)

    /** Whether the user refused the site [permission] in this build. Quick, and safe on every thread. */
    fun isRefused(permission: String): Boolean = asks(permission) && prefs.getLong(ASKS + permission, NOBODY) == build()

    fun allow(permissions: List<String>) = prefs.edit { permissions.forEach { remove(ASKS + it) } }

    fun refuse(permissions: List<String>) = prefs.edit { permissions.forEach { putLong(ASKS + it, build()) } }

    private companion object {
        const val HOST = "permissions_host"
        const val ASKS = "asks_for_"
        const val NOBODY = -1L

        /**
         * What Android asks the user about, each with what goes with it. The local network isn't one: where the app has that, WebView opens such
         * addresses without asking the app.
         */
        val KINDS = listOf(
            listOf(Manifest.permission.CAMERA), listOf(Manifest.permission.RECORD_AUDIO), LOCATION_PERMISSIONS, listOf(Manifest.permission.POST_NOTIFICATIONS),
        )
    }
}
