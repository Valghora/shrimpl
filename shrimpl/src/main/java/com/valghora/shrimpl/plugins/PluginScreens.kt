package com.valghora.shrimpl.plugins

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.util.Log

/** R17.4, R17.6: whether this is an activity of the plugin [packageName]'s own. Shrimpl would otherwise open whatever the plugin names in its place. */
internal fun PendingIntent.isActivityOf(packageName: String) = isActivity && creatorPackage == packageName

/** Opens this activity of a plugin's, which Android allows while a window of Shrimpl's shows. */
internal fun PendingIntent.openFrom(context: Context) = try {
    val visible = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
    send(context, 0, null, null, null, null, visible.toBundle())
} catch (e: PendingIntent.CanceledException) {
    Log.w("Plugins", "$creatorPackage took its screen back: ${e.message}")
}
