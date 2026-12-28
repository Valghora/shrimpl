package com.valghora.shrimpl.backend

import android.content.Context
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.runtime.ProfileStorage
import com.valghora.shrimpl.sites.SiteShortcuts
import com.valghora.shrimpl.sites.SiteWindows
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Web apps in Shrimpl's own window (docs/SHRIMPL_SPEC.md R16), which every build has: nothing is built, installed or signed. [permissions] is
 * whether their sites can use the camera, microphone and location (R16.5).
 */
class SiteWindowBackend(
    context: Context,
    private val windows: SiteWindows,
    private val permissions: Boolean,
    private val scope: CoroutineScope,
) : DirectBackend {
    private val context = context.applicationContext
    private val shortcuts = SiteShortcuts(this.context)

    override val ref = BackendRef.SITE_WINDOW
    override val card = BackendCard({ it.getString(R.string.open_as_web) }, { it.getString(R.string.open_as_web_detail) }, R.drawable.ic_section_window)
    override val installsApps = false
    override val opensLocalNetwork = false

    /** How [problem] asks WebView. Tests set it, as there is no WebView where they run. */
    internal var keepsSitesApart: () -> Boolean = { ProfileStorage.supported }

    /** No window opens when this device's WebView can't keep sites apart (R16.4). */
    override suspend fun problem(): Wording? =
        if (withContext(Dispatchers.IO) { keepsSitesApart() }) null else { it -> it.getString(R.string.web_apps_unsupported) }

    override fun supports(option: AppOption): Boolean = supports(option, permissions)

    override fun open(context: Context, record: WebAppRecord): Boolean = windows.open(context, record)

    /** With the key its data is kept under, a new one if it has none (R16.2). */
    override fun prepared(record: WebAppRecord) = if (record.windowKey != null) record else record.copy(windowKey = UUID.randomUUID().toString())

    /** Asks about the shortcut of a new app, and has that of another follow its name and icon (R16.8). A window that is open takes the settings when it next comes to the front. */
    override suspend fun saved(record: WebAppRecord, how: SavedAs) = when (how) {
        SavedAs.NEW -> shortcuts.request(record)
        SavedAs.RESTORED -> Unit
        SavedAs.CHANGED -> shortcuts.update(record)
    }

    /** Its data is written down as to go first, and goes with the window and the shortcut once an installed app has taken its place (R16.6). */
    override fun leaving(record: WebAppRecord): () -> Unit {
        windows.willGo(record)
        return {
            scope.launch {
                shortcuts.disable(record, context.getString(R.string.shortcut_replaced, record.profile.name))
                windows.remove(record)
            }
        }
    }

    /** False when WebView keeps the data until the other windows are closed (R16.6). */
    override suspend fun remove(record: WebAppRecord, forget: suspend () -> Unit): Boolean = windows.remove(record) {
        forget()
        shortcuts.disable(record, context.getString(R.string.shortcut_removed, record.profile.name))
    }

    override suspend fun takesShortcuts(): Boolean = withContext(Dispatchers.IO) { shortcuts.supported }

    override fun askForShortcut(record: WebAppRecord) {
        scope.launch { shortcuts.request(record) }
    }

    companion object {
        /** Whether a window can have [option] (R16.5), where Shrimpl itself may ask for the camera, microphone and location or not ([permissions]). */
        fun supports(option: AppOption, permissions: Boolean): Boolean = when (option) {
            AppOption.MICROPHONE, AppOption.CAMERA, AppOption.LOCATION -> permissions
            // Both are in the manifest, where all windows share them.
            AppOption.STAY_CONNECTED, AppOption.MIN_WINDOW -> false
            else -> true
        }
    }
}
