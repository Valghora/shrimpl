package com.valghora.shrimpl.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.valghora.shrimpl.ShrimplActivity
import java.util.UUID

/**
 * The edit pages [AppOptionsProvider] has checked and let a web app open (docs/SHRIMPL_SPEC.md R11.11), until they
 * open. Shrimpl's activity is reachable by any app through its launcher entries, so an intent only names a page by a
 * random token, which only the provider's own `PendingIntent` carries: no other app can have Shrimpl open a page of
 * its choosing. Kept in memory: after Shrimpl's process ends, an unused one opens Shrimpl alone.
 */
class AppScreens {
    /** The token by app ID: a newer page of the same app takes the place of one that never opened. */
    private val waiting = mutableMapOf<String, String>()

    /** The token that opens the edit page of [appId], once. */
    @Synchronized
    fun add(appId: String): String = UUID.randomUUID().toString().also { waiting[appId] = it }

    /** The ID of the app whose edit page [token] opens, or null when it opened already or was never made. */
    @Synchronized
    fun take(token: String): String? = waiting.entries.firstOrNull { it.value == token }?.key?.also(waiting::remove)

    /** What the web app launches to open its edit page: it can be used once, and the app can neither read nor change what is in it. */
    fun pendingIntent(context: Context, appId: String): PendingIntent {
        val token = add(appId)
        val intent = Intent(context, ShrimplActivity::class.java)
            .setAction(ShrimplActivity.ACTION_OPEN_SCREEN)
            .setIdentifier(token)
            .putExtra(ShrimplActivity.EXTRA_SCREEN, token)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
    }
}
