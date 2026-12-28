package com.valghora.shrimpl.runtime

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Which permissions the app has asked Android for (docs/TEMPLATE_SPEC.md T6.5), in [prefs]. Android can't tell "never
 * asked" from "Don't allow" chosen twice; with this the app can. Android's answer counts for the app, so all of its
 * sites share one.
 */
class AskedPermissions(private val prefs: SharedPreferences) {
    fun has(permission: String): Boolean = prefs.getBoolean(KEY + permission, false)

    /** Records that Android was asked for [permissions]. */
    fun mark(permissions: List<String>) = prefs.edit { permissions.forEach { putBoolean(KEY + it, true) } }

    /** A granted permission starts over: if it is revoked in Settings, Android asks again. */
    fun clear(permissions: List<String>) = prefs.edit { permissions.forEach { remove(KEY + it) } }

    private companion object {
        const val KEY = "asked_"
    }
}

/** The private file of [site]'s settings in this app (docs/TEMPLATE_SPEC.md T6.1). */
fun Context.sitePrefs(site: String): SharedPreferences = getSharedPreferences(sitePrefsName(site), Context.MODE_PRIVATE)

internal fun sitePrefsName(site: String) = "${site}_session"
