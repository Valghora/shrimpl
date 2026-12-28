package com.valghora.shrimpl.sites

import android.content.Context
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.runtime.ProfileStorage
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The web apps in Shrimpl's own windows, as its pages make, save and remove them (docs/SHRIMPL_SPEC.md R16). What takes several
 * steps runs in [scope], so a page that closes meanwhile doesn't leave it half done.
 */
class WindowApps(
    context: Context,
    private val store: WebAppStore,
    private val windows: SiteWindows,
    private val shortcuts: SiteShortcuts,
    private val scope: CoroutineScope,
) {
    private val context = context.applicationContext

    /** How [supported] asks WebView. Tests set it, as there is no WebView where they run. */
    internal var keepsSitesApart: () -> Boolean = { ProfileStorage.supported }

    /** Whether this device's WebView can keep sites apart, without which no window opens (R16.4). */
    suspend fun supported(): Boolean = withContext(Dispatchers.IO) { keepsSitesApart() }

    /** Whether the launcher takes shortcuts now (R16.8). */
    suspend fun takesShortcuts(): Boolean = withContext(Dispatchers.IO) { shortcuts.supported }

    /** Has Android ask the user to add [record]'s shortcut (R16.8). */
    fun askForShortcut(record: WebAppRecord) {
        scope.launch { shortcuts.request(record) }
    }

    /** Adds a new app with [profile] (R3.4), and has Android ask about its shortcut. Throws an IOException when it can't be saved. */
    suspend fun create(profile: Profile, icons: IconOptions, images: Map<String, ByteArray>, siteColors: SiteColors): WebAppRecord = scope.async {
        val now = System.currentTimeMillis()
        val record = WebAppRecord.create(
            profile, icons, templateVersion = 0, signerFingerprint = "", now = now, siteColors = siteColors, backend = BackendRef.SITE_WINDOW,
        ).inWindow(profile, icons, newKey(), now)
        store.save(record, images)
        shortcuts.request(record)
        record
    }.await()

    /**
     * Saves what [change] makes of the settings of [appId], which are an installed app's until then or a window's already
     * (R2.3), and returns the record; null when the app is gone or [change] gives nothing. A window that is open takes the
     * settings when it next comes to the front, and its shortcut follows.
     */
    suspend fun save(appId: String, images: Map<String, ByteArray>, change: (WebAppRecord) -> Pair<Profile, IconOptions>?): WebAppRecord? = scope.async {
        var changed = false
        val saved = store.update(appId, images) { now ->
            change(now)?.let { (profile, icons) ->
                changed = true
                now.inWindow(profile, icons, now.windowKey ?: newKey(), System.currentTimeMillis())
            } ?: now
        }
        saved?.takeIf { changed }?.also { shortcuts.update(it) }
    }.await()

    /** Has the shortcut follow [record]'s name and icon, which a restore changed (R11.12). */
    fun changed(record: WebAppRecord) {
        scope.launch { shortcuts.update(record) }
    }

    /**
     * Removes [record]'s app with its data (R16.6). False when WebView keeps the data until the other windows are closed: it
     * goes after that. Throws an IOException when storage is full, with the app as it was.
     */
    suspend fun remove(record: WebAppRecord): Boolean = scope.async {
        windows.remove(record) {
            store.delete(record.appId)
            shortcuts.disable(record, context.getString(R.string.shortcut_removed, record.profile.name))
        }
    }.await()

    /**
     * What to do as the window of [record] gives way to an installed app (R2.3): this writes down that its data is to go, so it
     * comes before the new record is saved and throws an IOException when it can't, and what it returns takes the window away with
     * its data and shortcut, once the record is saved.
     */
    fun replacing(record: WebAppRecord): () -> Unit {
        windows.willGo(record)
        return {
            scope.launch {
                shortcuts.disable(record, context.getString(R.string.shortcut_replaced, record.profile.name))
                windows.remove(record)
            }
        }
    }

    private fun newKey() = UUID.randomUUID().toString()
}

/** What the draft makes of an app's settings, or null when they are wrong. */
fun WebAppDraft.toSave(): Pair<Profile, IconOptions>? = form.result().profile?.let { it to icons }
