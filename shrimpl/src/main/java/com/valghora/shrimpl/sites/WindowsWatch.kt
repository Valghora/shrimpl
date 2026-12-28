package com.valghora.shrimpl.sites

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.RemoteException
import androidx.core.content.edit
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.windows.ClosedWindows
import com.valghora.shrimpl.core.windows.WindowsEnd
import com.valghora.shrimpl.data.WebAppStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Web apps whose windows closed without the user closing them, each with one window or more. */
data class ClosedApps(val why: ClosedWindows.Why, val apps: List<WebAppRecord>)

/**
 * Notices that the process of the site windows ended with windows on the screen, and offers to reopen them
 * (docs/SHRIMPL_SPEC.md R16.9). It never reopens them by itself: the site that brought the process down could do it again.
 * It belongs to Shrimpl's main process, which learns of the end at once while it runs, and otherwise when it next starts.
 */
class WindowsWatch(context: Context, private val store: WebAppStore, private val windows: SiteWindows, private val scope: CoroutineScope) {
    private val context = context.applicationContext
    private val log = OpenWindowsLog(this.context)
    private val prefs = context.getSharedPreferences("closed-windows", Context.MODE_PRIVATE)
    private val notification = ClosedWindowsNotification(this.context)
    private val looking = Mutex()
    private val closed = MutableStateFlow(prefs.getString(CLOSED, null)?.let(ClosedWindows::decode))

    /** The process that is being watched. */
    private var watched: IBinder? = null

    /** Windows of Shrimpl's own that show. */
    @Volatile
    private var screens = 0

    /** What to offer, until it was answered; without the apps that are gone since. */
    val offer: StateFlow<ClosedApps?> = combine(closed, store.records, ::apps).stateIn(scope, SharingStarted.Eagerly, apps(closed.value, store.records.value))

    private fun apps(closed: ClosedWindows?, records: List<WebAppRecord>): ClosedApps? {
        val apps = closed?.windows.orEmpty().distinctBy { it.key }.mapNotNull { window -> records.firstOrNull { it.windowKey == window.key } }
        return if (closed == null || apps.isEmpty()) null else ClosedApps(closed.why, apps)
    }

    /** Looks for what an earlier process left, and from then on knows whether Shrimpl shows, which decides on a notification. */
    fun start(app: Application) {
        app.registerActivityLifecycleCallbacks(Screens())
        scope.launch { look(justEnded = false) }
    }

    /** The process that [process] lives in has windows on the screen from now on. */
    @Synchronized
    fun watch(process: IBinder) {
        if (process == watched) return
        watched = process
        try {
            process.linkToDeath({ scope.launch { look(justEnded = true) } }, 0)
        } catch (_: RemoteException) {
            scope.launch { look(justEnded = true) }
        }
    }

    /** Dismiss: they aren't offered any more. */
    fun dismiss() = set(null)

    /** Opens the windows again from the screen [from], each where its page was. */
    fun reopen(from: Context) {
        val last = closed.value?.takeIf { it.why != ClosedWindows.Why.AGAIN } ?: return
        prefs.edit { putLong(REOPENED, System.currentTimeMillis()) }
        set(null)
        last.windows.groupBy { it.key }.forEach { (key, all) ->
            val record = store.records.value.firstOrNull { it.windowKey == key } ?: return@forEach
            all.forEachIndexed { i, window -> windows.open(from, record, window.address, another = i > 0) }
        }
    }

    private fun set(value: ClosedWindows?) {
        prefs.edit { putString(CLOSED, value?.let(ClosedWindows::encode)) }
        closed.value = value
        notification.withdraw()
    }

    /** Takes in what each process that ended had on the screen. [justEnded]: one did, though Android may not know it yet. */
    internal suspend fun look(justEnded: Boolean) = looking.withLock {
        withContext(Dispatchers.IO) {
            for (pid in log.processes()) {
                val open = log.read(pid)
                if (open == null) {
                    log.delete(pid)
                    continue
                }
                var end = endOf(pid, open.since)
                val until = System.currentTimeMillis() + if (justEnded) SETTLE_MS else 0
                while (end == null && System.currentTimeMillis() < until) {
                    delay(LOOK_AGAIN_MS)
                    end = endOf(pid, open.since)
                }
                if (end == null && runs(pid)) continue
                // It may have written more until it ended.
                val last = log.read(pid)?.windows.orEmpty()
                log.delete(pid)
                val at = end?.timestamp ?: System.currentTimeMillis()
                val found = ClosedWindows.of(end?.let(::why) ?: WindowsEnd.UNEXPECTED, last, at, prefs.getLong(REOPENED, 0)) ?: continue
                set(found)
                apps(found, store.records.value)?.takeIf { screens == 0 }?.let(notification::show)
            }
        }
    }

    private val activities get() = context.getSystemService(ActivityManager::class.java)

    private fun runs(pid: Int) = activities.runningAppProcesses.orEmpty().any { it.pid == pid && it.processName == context.packageName + SitesProcess.NAME }

    /** What Android knows of the end of the process [pid], which was alive at [since]; null while it doesn't. */
    private fun endOf(pid: Int, since: Long): ApplicationExitInfo? =
        activities.getHistoricalProcessExitReasons(context.packageName, pid, 1).firstOrNull { it.timestamp >= since && it.processName.endsWith(SitesProcess.NAME) }

    private fun why(end: ApplicationExitInfo): WindowsEnd = when (end.reason) {
        // WebView's update ends each process that uses it, as one that depends on it.
        ApplicationExitInfo.REASON_PACKAGE_UPDATED, ApplicationExitInfo.REASON_DEPENDENCY_DIED -> WindowsEnd.UPDATE
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_PERMISSION_CHANGE -> WindowsEnd.USER
        else -> WindowsEnd.UNEXPECTED
    }

    private inner class Screens : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            // The list shows the offer itself.
            if (screens++ == 0) notification.withdraw()
        }

        override fun onActivityStopped(activity: Activity) {
            screens--
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val CLOSED = "closed"
        const val REOPENED = "reopened_at"

        /** How long Android may take to know why a process ended. */
        const val SETTLE_MS = 3000L
        const val LOOK_AGAIN_MS = 100L
    }
}
