package com.valghora.shrimpl.sites

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import android.os.RemoteException
import android.view.WindowInsets
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.core.records.WebAppRecord
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The site windows as Shrimpl's main process opens, closes and forgets them (docs/SHRIMPL_SPEC.md R16.4, R16.6). */
class SiteWindows(context: Context) {
    private val context = context.applicationContext
    private val removed = RemovedSites(this.context)

    /**
     * Brings [record]'s window back, or opens one at the size the user chose, at [page] if given; [another] opens one more.
     * False for an app that has no window.
     */
    fun open(from: Context, record: WebAppRecord, page: String? = null, another: Boolean = false): Boolean {
        val address = record.siteAddress ?: return false
        val new = another || tasks(address).isEmpty()
        from.startActivity(address.intent(from, another, page), if (new) options(from, record.profile.defaultWindowDp) else null)
        return true
    }

    /**
     * Where a new window goes, or null to leave it to Android: only a desktop has windows of a chosen size, and elsewhere
     * asking for one could take the window out of full screen.
     */
    private fun options(from: Context, size: WindowSize): Bundle? {
        val desktop = context.packageManager.hasSystemFeature(PackageManager.FEATURE_PC) ||
            (from as? Activity)?.isInMultiWindowMode == true && context.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        if (!desktop || from !is Activity) return null
        val density = from.resources.displayMetrics.density
        val open = context.getSystemService(ActivityManager::class.java).appTasks.count { SiteAddress.of(it.taskInfo?.baseIntent) != null }
        // One more than the last also after one in between was closed, whose place would be under another's.
        place = if (open == 0) 0 else maxOf(place + 1, open)
        val bar = from.window.decorView.rootWindowInsets?.getInsets(WindowInsets.Type.captionBar())?.top?.takeIf { it > 0 } ?: (TITLE_BAR_DP * density).roundToInt()
        return ActivityOptions.makeBasic().setLaunchBounds(bounds(size, density, from.windowManager.maximumWindowMetrics.bounds, place, bar)).toBundle()
    }

    /** Which of the windows open together the last one was ([bounds]). */
    private var place = 0

    private fun tasks(address: SiteAddress) =
        context.getSystemService(ActivityManager::class.java).appTasks.filter { SiteAddress.of(it.taskInfo?.baseIntent) == address }

    /**
     * Closes [record]'s windows and removes the data its site left. False when WebView still has it open because of another
     * app's window: it goes the next time all of them are closed and one opens (R16.6). [forget] takes the app off the list,
     * once its data is sure to go and without waiting for it. Throws an IOException, with nothing removed, when storage is full.
     */
    suspend fun remove(record: WebAppRecord, forget: suspend () -> Unit = {}): Boolean {
        val address = record.siteAddress ?: return true
        withContext(Dispatchers.IO) { willGo(record) }
        tasks(address).forEach { it.finishAndRemoveTask() }
        forget()
        return withContext(Dispatchers.IO) { removeData(address.key) }
    }

    /** Writes down that [record]'s data is to go once no record has its key any more, which outlives this process. Throws an IOException when it can't. */
    fun willGo(record: WebAppRecord) {
        record.windowKey?.let(removed::add)
    }

    /** Asks the process of the windows, and once more when that had to end to let go of the profile. */
    private fun removeData(key: String): Boolean {
        repeat(2) {
            try {
                return context.contentResolver.acquireUnstableContentProviderClient(SiteDataProvider.authority(context))
                    ?.use { it.call(SiteDataProvider.METHOD_REMOVE, key, null) }?.getBoolean(SiteDataProvider.KEY_REMOVED) == true
            } catch (_: RemoteException) {
                // It ended; the next one starts by removing what is still to go.
            }
        }
        return false
    }

    companion object {
        /** The height of a window's title bar where Shrimpl's own doesn't say. */
        private const val TITLE_BAR_DP = 40

        /**
         * A window of [size] dp in [screen], as large as that lets it be: the first in the middle, and each further one (its [place], from 0)
         * a title bar's height ([bar]) down and to the right, so the title bars of those under it can be seen. It starts over at the screen's edge.
         */
        internal fun bounds(size: WindowSize, density: Float, screen: Rect, place: Int, bar: Int): Rect {
            val width = (size.width * density).roundToInt().coerceAtMost(screen.width())
            val height = (size.height * density).roundToInt().coerceAtMost(screen.height())
            val left = screen.left + (screen.width() - width) / 2
            val top = screen.top + (screen.height() - height) / 2
            fun step(room: Int) = place % (room / bar + 1) * bar
            return Rect(left, top, left + width, top + height).apply { offset(step(screen.right - right), step(screen.bottom - bottom)) }
        }
    }
}

/** The address of this app's window, or null for an installed app. */
val WebAppRecord.siteAddress: SiteAddress? get() = windowKey?.let { SiteAddress(appId, it) }
