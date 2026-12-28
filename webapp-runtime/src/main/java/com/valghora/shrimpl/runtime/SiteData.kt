package com.valghora.shrimpl.runtime

import android.app.NotificationManager
import android.content.Context
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.io.File

/** Where the site [key] has its own files among those every site keeps in the cache's [folder] (docs/TEMPLATE_SPEC.md T1.4). */
internal fun siteFolder(context: Context, folder: String, key: String) = File(File(context.cacheDir, folder), key)

/** What an app with several sites keeps for each of them (docs/TEMPLATE_SPEC.md T1.4). */
object SiteData {
    /**
     * Removes everything the site [key] left in the app: its WebView profile, settings, files, notifications and their
     * channels. False while WebView still has the profile open, which it does until the process ends: the rest is gone
     * then, and the profile goes when this is called again in a new process. On the main thread, as WebView asks.
     */
    fun remove(context: Context, key: String): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.tag == key }.forEach { manager.cancel(it.tag, it.id) }
        // The channels go with their group.
        manager.deleteNotificationChannelGroup(key)
        context.deleteSharedPreferences(sitePrefsName(key))
        context.cacheDir.listFiles().orEmpty().filter(File::isDirectory).forEach { siteFolder(context, it.name, key).deleteRecursively() }
        return removeProfile(key)
    }

    private fun removeProfile(key: String): Boolean {
        // A WebView without profiles never made one.
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return true
        return try {
            // False says there was none.
            ProfileStore.getInstance().deleteProfile(key)
            true
        } catch (_: IllegalStateException) {
            false
        }
    }
}
