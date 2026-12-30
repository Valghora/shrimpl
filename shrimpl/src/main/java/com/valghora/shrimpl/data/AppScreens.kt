package com.valghora.shrimpl.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.valghora.shrimpl.ShrimplActivity
import com.valghora.shrimpl.core.records.RebuildChanges
import java.util.UUID

/** A page a web app opens in Shrimpl from its own settings (docs/SHRIMPL_SPEC.md R11.11, R11.12). */
sealed interface AppScreen {
    val appId: String

    /** The rebuild page, for the [changes] waiting in the app. */
    data class Rebuild(override val appId: String, val changes: RebuildChanges) : AppScreen

    /** The app's edit page, with the custom header color's dialog open for [headerColor]. */
    data class Edit(override val appId: String, val headerColor: Boolean) : AppScreen

    /**
     * The apps to back up, or with [restore] the file to restore apps from (R11.12); with [shrimpl], for Shrimpl's
     * own settings.
     */
    data class Backup(override val appId: String, val restore: Boolean, val shrimpl: Boolean = false) : AppScreen
}

/**
 * The pages [AppOptionsProvider] has checked and let a web app open (R11.11), until they open. Shrimpl's
 * activity is reachable by any app through its launcher entries, so an intent only names a page by a
 * random token, which only the provider's own `PendingIntent` carries: no other app can have Shrimpl ask
 * to rebuild an app with changes of its choosing. Kept in memory: after Shrimpl's process ends, an unused
 * one opens Shrimpl alone.
 */
class AppScreens {
    /** By app ID: a newer page of the same app takes the place of one that never opened. */
    private val waiting = mutableMapOf<String, Pair<String, AppScreen>>()

    /** The token that opens [screen], once. */
    @Synchronized
    fun add(screen: AppScreen): String = UUID.randomUUID().toString().also { waiting[screen.appId] = it to screen }

    /** The page [token] opens, or null when it opened already or was never made. */
    @Synchronized
    fun take(token: String): AppScreen? {
        val (appId, entry) = waiting.entries.firstOrNull { it.value.first == token } ?: return null
        waiting.remove(appId)
        return entry.second
    }

    /** What the web app launches to open [screen]: it can be used once, and the app can neither read nor change what is in it. */
    fun pendingIntent(context: Context, screen: AppScreen): PendingIntent {
        val token = add(screen)
        val intent = Intent(context, ShrimplActivity::class.java)
            .setAction(ShrimplActivity.ACTION_OPEN_SCREEN)
            .setIdentifier(token)
            .putExtra(ShrimplActivity.EXTRA_SCREEN, token)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
    }
}
