package com.valghora.shrimpl.runtime

import android.app.PendingIntent
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings

/**
 * One window's link to where its site's settings are kept (docs/TEMPLATE_SPEC.md T5.9): Shrimpl, from an installed web
 * app or from a window of Shrimpl's own. Everything asked goes in order, off the main thread, so that a change just sent
 * is in the settings read next; every answer comes on the main thread.
 */
interface SettingsLink {
    /** Sends what the user changed in the window. */
    fun send(changes: LiveChanges)

    /** Asks for the site's settings as they are now; without an answer nothing happens. */
    fun fetch(onAnswer: (Answer) -> Unit)

    /** Asks for the page with all of the site's settings (docs/SHRIMPL_SPEC.md R11.11); null when there is none. */
    fun editScreen(onScreen: (PendingIntent?) -> Unit)

    /** Whether the Shrimpl that keeps the settings is there. */
    fun findShrimpl(onAnswer: (Boolean) -> Unit)

    /** The window closed: ends the link once what was sent is on its way. */
    fun shutdown()

    /** The answer to [fetch]. */
    class Answer(
        val settings: LiveSettings,
        /** The whole site as it is now, where its other settings can change without a new build. */
        val site: Profile? = null,
        /** Brings the app's copies of block lists up to date with Shrimpl's, off the main thread; nothing to do where it reads Shrimpl's own. */
        val copyLists: (List<FilterList>) -> Unit = {},
    )
}
