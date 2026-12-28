package com.valghora.shrimpl.sites

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri

/**
 * Which web app a site window shows (docs/SHRIMPL_SPEC.md R16.4): [appId]'s, whose data is kept under [key]. It is the data
 * of the window's intent, by which Android finds the window again and tells two apart.
 */
data class SiteAddress(val appId: String, val key: String) {
    private val uri: Uri get() = "$SCHEME://$HOST/$appId/$key".toUri()

    /** Opens the window, or brings it back; [another] opens one more of the same site. A new one opens at [page], if given. */
    fun intent(context: Context, another: Boolean = false, page: String? = null): Intent =
        Intent(Intent.ACTION_VIEW, uri, context, SiteWindow::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
            // The manifest's launch mode finds the site's window by its address, unless told to make one more.
            if (another) addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            page?.let { putExtra(EXTRA_PAGE, it) }
        }

    companion object {
        private const val SCHEME = "shrimpl"
        private const val HOST = "site"

        /** Where a window that was reopened opens (R16.9). */
        const val EXTRA_PAGE = "page"

        /** The address in [intent], or null when it has none. */
        fun of(intent: Intent?): SiteAddress? {
            val uri = intent?.data?.takeIf { it.scheme == SCHEME && it.host == HOST } ?: return null
            return uri.pathSegments.takeIf { it.size == 2 }?.let { (appId, key) -> SiteAddress(appId, key) }
        }
    }
}
