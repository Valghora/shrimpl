package com.valghora.shrimpl.sites

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import com.valghora.shrimpl.ShrimplApp
import java.util.concurrent.CompletableFuture

/**
 * Removes a site's data in the process of the site windows, where its WebView profile is (docs/SHRIMPL_SPEC.md R16.6). It
 * isn't exported and takes calls from Shrimpl alone.
 */
class SiteDataProvider : ContentProvider() {
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() = true

    /**
     * Removes the data of the site whose key is [arg]: true once nothing is left. While WebView holds the profile, the
     * process ends itself if no window is left soon, and the caller, whose call fails with it, asks the next process.
     */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid()) throw SecurityException("Shrimpl's own")
        if (method != METHOD_REMOVE || arg == null) return null
        // Android serves calls before the application's onCreate is through; the main thread gets there after it.
        val removed = onMain { sites -> sites.remove(arg) }
        if (removed) {
            context?.let { RemovedSites(it).done(arg) }
        } else {
            val end = System.currentTimeMillis() + CLOSING_MS
            while (System.currentTimeMillis() < end) {
                if (onMain { it.idle }) Process.killProcess(Process.myPid())
                Thread.sleep(LOOK_AGAIN_MS)
            }
        }
        return Bundle().apply { putBoolean(KEY_REMOVED, removed) }
    }

    private fun <T> onMain(work: (SitesProcess) -> T): T {
        val result = CompletableFuture<T>()
        main.post {
            try {
                result.complete(work((context?.applicationContext as ShrimplApp).sites))
            } catch (e: RuntimeException) {
                result.completeExceptionally(e)
            }
        }
        return result.get()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val METHOD_REMOVE = "remove"
        const val KEY_REMOVED = "removed"

        /** How long the windows of a removed site may take to close, and how often to look. */
        private const val CLOSING_MS = 3000L
        private const val LOOK_AGAIN_MS = 100L

        fun authority(context: Context) = "${context.packageName}.sitedata"
    }
}
