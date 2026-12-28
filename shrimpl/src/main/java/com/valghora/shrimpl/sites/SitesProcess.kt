package com.valghora.shrimpl.sites

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.webkit.WebView
import com.google.android.material.color.DynamicColors
import com.valghora.shrimpl.core.PageTimers
import com.valghora.shrimpl.data.FilterListStore
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.runtime.AskedPermissions
import com.valghora.shrimpl.runtime.BlockLists
import com.valghora.shrimpl.runtime.ProfileStorage
import com.valghora.shrimpl.runtime.SharedBySites
import com.valghora.shrimpl.runtime.SiteData
import com.valghora.shrimpl.runtime.SiteSession
import com.valghora.shrimpl.runtime.sitePrefs

/**
 * The process that all site windows run in (docs/SHRIMPL_SPEC.md R16.3), apart from Shrimpl's own, so that a site which
 * brings it down leaves Shrimpl and a running build alone. It reads the records and block lists for itself, and
 * Shrimpl's main process alone writes them. Everything here runs on the main thread.
 */
class SitesProcess(private val app: Application) {
    private val shared by lazy {
        SharedBySites(
            BlockLists(FilterListStore.folder(app)),
            PageTimers(WebView::pauseTimers, WebView::resumeTimers),
            AskedPermissions(app.sitePrefs(ASKED)),
        )
    }

    /** The sites that have or had a window since the process started, by key. */
    private val sessions = mutableMapOf<String, SiteSession>()

    /** Windows that Android has made and not destroyed. */
    private var windows = 0

    /** The first thing the process does. */
    fun start() {
        // Invariant: before anything else of WebView's, as Shrimpl's main process has a WebView too and Android lets no two processes
        // share a folder (R16.3).
        WebView.setDataDirectorySuffix(DATA_FOLDER)
        DynamicColors.applyToActivitiesIfAvailable(app)
        app.registerActivityLifecycleCallbacks(WindowCount())
        // Before a window opens, since WebView lets go of no profile that it has opened (R16.6).
        val removed = RemovedSites(app)
        removed.keys().forEach { key -> if (SiteData.remove(app, key)) removed.done(key) }
    }

    /**
     * The site that [intent] asks for, as it is saved now, or null when it is gone: a shortcut or Recents can still name
     * one that was removed (R16.4). Its windows share one session.
     */
    fun session(intent: Intent?): SiteSession? {
        val address = SiteAddress.of(intent) ?: return null
        if (!ProfileStorage.supported) {
            Log.w(TAG, "This WebView can't keep the data of sites apart")
            return null
        }
        val record = WebAppStore.read(app, address.appId)?.takeIf { it.windowKey == address.key } ?: return null
        val open = sessions[address.key]
        if (open != null) {
            (open.host as WindowHost).take(record)
            return open
        }
        val host = WindowHost(app, address, record, shared)
        return SiteSession(app, host.profile, host).also { sessions[address.key] = it }
    }

    /** Removes everything the site [key] left here; false while WebView keeps its profile open, which lasts until the process ends. */
    fun remove(key: String): Boolean {
        sessions -= key
        return SiteData.remove(app, key)
    }

    /** Whether no window is left, so that the process can end without anyone noticing. */
    val idle: Boolean get() = windows == 0

    private inner class WindowCount : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            windows++
        }

        override fun onActivityDestroyed(activity: Activity) {
            windows--
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    companion object {
        /** What the manifest calls the process, after the package name. */
        const val NAME = ":sites"
        private const val DATA_FOLDER = "sites"

        /** The file with what Android was asked for, which counts for all sites. No key is called that. */
        private const val ASKED = "all_sites"
        private const val TAG = "Shrimpl"
    }
}
