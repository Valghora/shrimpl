package com.valghora.shrimpl.sites

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.lifecycle.lifecycleScope
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplApp
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.icons.RecordIcon
import com.valghora.shrimpl.runtime.SiteActivity
import com.valghora.shrimpl.runtime.SiteSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A web app in Shrimpl's own window (docs/SHRIMPL_SPEC.md R16.4): the same window an installed web app has, with the site's
 * icon and name in the title bar and in Recents, where Android would show Shrimpl's. Its title, by which a screen reader tells
 * windows apart, is the name too.
 */
class SiteWindow : SiteActivity() {
    private val host get() = session.host as WindowHost

    private var titleBar: SiteTitleBar? = null
    private var headerColor = 0
    private var headerDark = false
    private var inFront = true

    /** The icon as drawn for this window, and what it was drawn from. */
    private var drawnOf: RecordIcon? = null
    private var recentsIcon: Bitmap? = null

    override fun site(): SiteSession? = (application as ShrimplApp).sites.session(intent)

    override fun addressChanged(address: String) = (application as ShrimplApp).sites.moved(this, address)

    /** Not when it is opened again from Recents, whose intent is the old one: that page may be what ended the process (R16.9). */
    override fun addressToOpen(): String? =
        intent.getStringExtra(SiteAddress.EXTRA_PAGE).takeIf { intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!closed) title = session.profile.name
    }

    override fun createTitleBar(): View = SiteTitleBar(this).also {
        titleBar = it
        it.name = session.profile.name
        showIcon()
    }

    override fun headerChanged(color: Int, dark: Boolean) {
        headerColor = color
        headerDark = dark
        titleBar?.colorFor(dark, custom = session.profile.headerMode == HeaderMode.CUSTOM, inFront)
    }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (closed) return
        inFront = isTopResumedActivity
        headerChanged(headerColor, headerDark)
        // Both can have been changed in Shrimpl since.
        if (isTopResumedActivity) {
            title = session.profile.name
            showIcon()
        }
    }

    /** Draws the site's icon off the main thread, where it takes a few frames, unless this window shows it already. */
    private fun showIcon() {
        val icon = host.icon
        if (icon === drawnOf) return
        drawnOf = icon
        lifecycleScope.launch {
            val (small, large) = withContext(Dispatchers.Default) {
                icon.round(resources.getDimensionPixelSize(R.dimen.title_bar_icon)) to icon.round(resources.getDimensionPixelSize(R.dimen.recents_icon))
            }
            titleBar?.icon = small
            recentsIcon = large
            setTaskDescription(taskDescription(headerColor))
        }
    }

    /** By the site's icon as well (R16.4). */
    override fun taskDescription(color: Int): ActivityManager.TaskDescription {
        val icon = recentsIcon ?: return super.taskDescription(color)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN) return beforeIcons(icon, color)
        return ActivityManager.TaskDescription.Builder()
            .setLabel(session.profile.name).setIcon(Icon.createWithBitmap(icon)).setPrimaryColor(color).setBackgroundColor(color).build()
    }

    /** Android 16's builder takes only an icon of the app's resources, so this uses the constructor it replaced. */
    private fun beforeIcons(icon: Bitmap, color: Int) = ActivityManager.TaskDescription(session.profile.name, icon, color)
}
