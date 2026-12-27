package com.valghora.shrimpl.runtime

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.valghora.shrimpl.core.PageTimers
import com.valghora.shrimpl.core.profile.Profile
import java.io.File

/** The sites the tests' app has, by key, each with a session its windows share (docs/TEMPLATE_SPEC.md T1.4). */
object TestSites {
    val sessions = mutableMapOf<String, SiteSession>()

    /** Adds the site [key] shown as [profile]; [refused] are the permissions the app keeps from it. */
    fun add(context: Context, key: String, profile: Profile, lists: BlockLists, timers: PageTimers<WebView>, refused: Set<String> = emptySet()) {
        sessions[key] = SiteSession(context, profile, builder = null, TestSite(context, key, lists, timers, refused))
    }
}

/** One of several sites in one app: a WebView profile of its own, and a window told from the others' by its address. */
class TestSite(
    private val context: Context,
    override val key: String,
    override val lists: BlockLists,
    override val timers: PageTimers<WebView>,
    private val refused: Set<String>,
) : SiteHost {
    override val build = 1L
    override val storage: SiteStorage = ProfileStorage(key)
    override val asked = AskedPermissions(context.getSharedPreferences("asked", Context.MODE_PRIVATE))

    override fun windowIntent(another: Boolean): Intent = Intent(context, TestSiteActivity::class.java)
        .setData("site:$key".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if (another) Intent.FLAG_ACTIVITY_MULTIPLE_TASK else 0)

    override fun permissionSettings() = Intent()
    override fun mayUse(permission: String) = permission !in refused
    override fun share(file: File): Uri = file.toUri()

    override fun sign(notification: NotificationCompat.Builder) {
        notification.setSmallIcon(android.R.drawable.ic_dialog_info)
    }
}

/** The window of the site its intent names. */
class TestSiteActivity : SiteActivity() {
    override val session by lazy { TestSites.sessions.getValue(key(this)) }

    companion object {
        /** The key of the site [window] shows. */
        fun key(window: Activity): String = requireNotNull(window.intent.data).schemeSpecificPart
    }
}
