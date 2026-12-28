package com.valghora.shrimpl.runtime

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import java.io.File

/** The sites the tests' app has, by key, each with a session its windows share (docs/TEMPLATE_SPEC.md T1.4). */
object TestSites {
    val sessions = mutableMapOf<String, SiteSession>()

    /** Adds the site [key] shown as [profile], which may reach the local network if [opensLocalNetwork]. */
    fun add(context: Context, key: String, profile: Profile, shared: SharedBySites, opensLocalNetwork: Boolean = true) {
        sessions[key] = SiteSession(context, profile, TestSite(context, key, shared, opensLocalNetwork))
    }
}

/** One of several sites in one app: a WebView profile of its own, and a window told from the others' by its address. */
class TestSite(
    private val context: Context,
    override val key: String,
    override val shared: SharedBySites,
    override val opensLocalNetwork: Boolean,
) : SiteHost {
    override val build = 1L
    override val storage: SiteStorage = ProfileStorage(key)

    /** What the site's settings page would have changed, for the windows to take when they come to the front next. */
    var changed: Profile? = null

    override fun settingsLink(session: SiteSession) = object : SettingsLink {
        override fun send(changes: LiveChanges) = Unit
        override fun fetch(onAnswer: (SettingsLink.Answer) -> Unit) = changed?.let { onAnswer(SettingsLink.Answer(LiveSettings.of(it), it)) } ?: Unit
        override fun editScreen(onScreen: (PendingIntent?) -> Unit) = onScreen(null)
        override fun findShrimpl(onAnswer: (Boolean) -> Unit) = onAnswer(true)
        override fun shutdown() = Unit
    }

    override fun windowIntent(another: Boolean): Intent = Intent(context, TestSiteActivity::class.java)
        .setData("site:$key".toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or if (another) Intent.FLAG_ACTIVITY_MULTIPLE_TASK else 0)

    override fun permissionSettings() = Intent()
    override fun mayUse(permission: String) = true
    override fun share(file: File): Uri = file.toUri()

    override fun sign(notification: NotificationCompat.Builder) {
        notification.setSmallIcon(android.R.drawable.ic_dialog_info)
    }
}

/** The window of the site its intent names. */
class TestSiteActivity : SiteActivity() {
    override fun site() = TestSites.sessions[key(this)]

    /** What fills the title bar, and every address the window's page had. */
    var bar: View? = null
    val addresses = mutableListOf<String>()

    override fun createTitleBar() = TextView(this).also { bar = it }

    override fun addressChanged(address: String) {
        addresses += address
    }

    override fun addressToOpen() = opensAt[key(this)]

    companion object {
        /** Where the next window of a site opens, by the site's key. */
        val opensAt = mutableMapOf<String, String>()

        /** The key of the site [window] shows. */
        fun key(window: Activity): String = requireNotNull(window.intent.data).schemeSpecificPart
    }
}
