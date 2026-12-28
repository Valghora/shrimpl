package com.valghora.shrimpl.webapp

import android.content.Intent
import android.os.Bundle
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.valghora.shrimpl.runtime.SiteActivity
import com.valghora.shrimpl.runtime.SiteSession

/**
 * The web app's one activity (docs/TEMPLATE_SPEC.md T3.1): the window of the app's own site, kept connected with Stay
 * connected (T8.5), and opened at App options by the launcher shortcut (T5.8).
 */
class MainActivity : SiteActivity() {
    override val session: SiteSession = WebApp.session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        publishOptionsShortcut()
        handleOptionsIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOptionsIntent(intent)
    }

    override fun keepConnected() = ConnectionService.hold(this, taskId)

    override fun releaseConnection() = ConnectionService.release(this, taskId)

    /** The launcher shortcut that opens App options (T5.8), in the app icon's menu. */
    private fun publishOptionsShortcut() {
        val label = getString(com.valghora.shrimpl.runtime.R.string.site_app_options)
        val shortcut = ShortcutInfoCompat.Builder(this, SHORTCUT_APP_OPTIONS)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(
                Intent(this, MainActivity::class.java)
                    .setAction(Intent.ACTION_VIEW)
                    .putExtra(EXTRA_APP_OPTIONS, prefs.shortcutToken),
            )
            .build()
        ShortcutManagerCompat.setDynamicShortcuts(this, listOf(shortcut))
    }

    /**
     * Opens App options when the launcher shortcut started this activity. The activity is exported (it
     * is the launcher's), so only the shortcut's own token counts (android-intent-security skill).
     */
    private fun handleOptionsIntent(intent: Intent?) {
        val token = intent?.getStringExtra(EXTRA_APP_OPTIONS) ?: return
        intent.removeExtra(EXTRA_APP_OPTIONS)
        setIntent(intent)
        if (token != prefs.shortcutToken) return
        ShortcutManagerCompat.reportShortcutUsed(this, SHORTCUT_APP_OPTIONS)
        showAppOptions()
    }

    private companion object {
        const val SHORTCUT_APP_OPTIONS = "app_options"
        const val EXTRA_APP_OPTIONS = "app_options"
    }
}
