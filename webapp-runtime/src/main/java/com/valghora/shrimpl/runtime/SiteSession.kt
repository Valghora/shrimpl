package com.valghora.shrimpl.runtime

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.PageTimers
import com.valghora.shrimpl.core.PublicAddress
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.core.records.LiveSettings
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * What all sites of an app share (docs/TEMPLATE_SPEC.md T1.4). Invariant: one for the process, given to each site's
 * [SiteHost], as a second one would write the same list files, and stop the timers of the first one's pages.
 */
class SharedBySites(
    val lists: BlockLists,
    /** The timers of all pages in this process (T8.3). */
    val timers: PageTimers<WebView>,
    /** What the app has asked Android for (T6.5). */
    val asked: AskedPermissions,
)

/**
 * What the app that shows a site decides about it (docs/TEMPLATE_SPEC.md T1.4). An installed web app is that one site;
 * an app can also show several, each with a host of its own.
 */
interface SiteHost {
    /**
     * What tells the site from the app's others: in the names of its files and notification channels, and never used for
     * another site. Null in an app that is one site.
     */
    val key: String?

    /** The build whose settings the site has: what the user chose in its window holds until another one (T5.8). */
    val build: Long

    /** Where the site keeps its data. */
    val storage: SiteStorage

    /** What this site shares with the app's others. */
    val shared: SharedBySites

    /**
     * Brings the site's window back, or opens [another]. Android tells the intents of two sites apart
     * ([Intent.filterEquals]), so that a notification never opens another site's window.
     */
    fun windowIntent(another: Boolean): Intent

    /** Android's page where the user turns the app's permissions back on. */
    fun permissionSettings(): Intent

    /**
     * Whether the site may use what Android's [permission] gives the app. An app with several sites holds a permission
     * for all of them, so it answers for each. Asked for every request of a page, on WebView's network thread: the
     * answer has to come at once and be safe to read from there.
     */
    fun mayUse(permission: String): Boolean

    /** The address under which another app can write to [file], in the site's [SiteSession.cacheFolder]. */
    fun share(file: File): Uri

    /** Puts the site's icon, and what else says whose it is, on a [notification]. */
    fun sign(notification: NotificationCompat.Builder)
}

/**
 * One site, as all windows that show it share it (docs/TEMPLATE_SPEC.md T1.4): its settings, its ad blocker, and the
 * names of its files and notifications, which are its own among the sites of the app.
 */
class SiteSession(
    /** The application's context, which outlives every window. */
    val appContext: Context,
    profile: Profile,
    /**
     * The Shrimpl that built this app (T5.9), the only one it takes live settings and filter lists
     * from; null when the APK doesn't name one, and then it takes them from none.
     */
    val builder: BuilderIdentity?,
    val host: SiteHost,
) {
    /** The site and its settings. Replaced on the main thread (T5.9) and read on WebView's network thread and the ad blocker's, so it is volatile. */
    @Volatile
    var profile: Profile = profile
        private set

    val adBlocker = AdBlocker(this)

    /** What names the site's files in this app. */
    val name: String = host.key ?: profile.appId

    /** The host of the site's start page, which no live setting changes. */
    val startHost: String = profile.startUrl.toUri().host.orEmpty()

    /** Takes the live settings Shrimpl has now (T5.9); everything else stays as it is. */
    fun takeLiveSettings(settings: LiveSettings) {
        profile = settings.applyTo(profile)
    }

    /** The site's own folder called [folder] in the app's cache, which may not exist yet. */
    fun cacheFolder(folder: String): File = File(appContext.cacheDir, folder).let { all -> host.key?.let { File(all, it) } ?: all }

    // ----- Requests -----

    /**
     * What stands in for a request that may not go out, or null to let it through: every request of the site's pages,
     * popups and service workers passes here, on WebView's network thread. An ad (T6.19), but never a page itself, or
     * anything on a home network that this site may not reach.
     */
    fun intercept(request: WebResourceRequest, controller: DesktopSessionController, pageHost: String): WebResourceResponse? {
        if (!mayReach(request.url)) return refusal()
        return if (!request.isForMainFrame && adBlocker.blocks(request.url, controller, pageHost)) refusal() else null
    }

    /**
     * Whether the site may ask [url] for something: not when its host is on a home network that the app keeps from the
     * site, unless the site itself is there. This stops ordinary requests, not a site that means to get around it: a
     * redirect, a public name that leads to a private address, a WebSocket and WebRTC all pass (T1.4).
     */
    fun mayReach(url: Uri): Boolean {
        if (host.mayUse(Manifest.permission.ACCESS_LOCAL_NETWORK)) return true
        val to = url.host.orEmpty()
        return to == startHost || !PublicAddress.isPrivateHost(to)
    }

    /** The empty 403 that a page gets for a request that didn't go out. */
    private fun refusal() = WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

    // ----- Notifications (T7.4) -----

    private val notifications = NotificationManagerCompat.from(appContext)
    private val lastNotification = AtomicInteger(0)

    /** A number for a notification that replaces no other. */
    fun nextNotificationId(): Int = lastNotification.incrementAndGet()

    /** Creates the channel [id], called [label] in Android's settings, where a site's channels are under its name. Returns the ID it has in this app. */
    fun channel(id: String, label: String, importance: Int): String {
        val channel = NotificationChannel(host.key?.let { "$it.$id" } ?: id, label, importance)
        val manager = appContext.getSystemService(NotificationManager::class.java)
        host.key?.let {
            manager.createNotificationChannelGroup(NotificationChannelGroup(it, profile.name))
            channel.group = it
        }
        manager.createNotificationChannel(channel)
        return channel.id
    }

    /** A notification of the site's on [channel], which a tap takes away. */
    fun notification(channel: String): NotificationCompat.Builder = NotificationCompat.Builder(appContext, channel)
        .setColor(profile.iconBackground.toColorInt())
        .setAutoCancel(true)
        .setGroup(host.key)
        .also(host::sign)

    /** Whether the site may notify now: Android lets the app, and the app the site. */
    val mayNotify: Boolean
        get() = host.mayUse(Manifest.permission.POST_NOTIFICATIONS) &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Posts [notification], in place of the site's own with the same [id], unless the site may not notify. */
    fun post(id: Int, notification: NotificationCompat.Builder) {
        // Asked here as well, since Lint only knows the check that it sees.
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED && mayNotify) {
            notifications.notify(host.key, id, notification.build())
        }
    }
}
