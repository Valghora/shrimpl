package com.valghora.shrimpl.backend

import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.WebAppStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * The web apps of every [DirectBackend], as Shrimpl's pages make, save and remove them (docs/SHRIMPL_SPEC.md R4.6). What takes several
 * steps runs in [scope], so a page that closes meanwhile doesn't leave it half done.
 */
class DirectApps(private val store: WebAppStore, private val backends: Backends, private val scope: CoroutineScope) {
    /** Adds a new app of [backend]'s with [profile] (R3.4). Throws an IOException when it can't be saved. */
    suspend fun create(
        backend: DirectBackend,
        profile: Profile,
        icons: IconOptions,
        images: Map<String, ByteArray>,
        siteColors: SiteColors,
    ): WebAppRecord = scope.async {
        val now = System.currentTimeMillis()
        val record = backend.prepared(
            WebAppRecord.create(profile, icons, templateVersion = 0, signerFingerprint = "", now = now, siteColors = siteColors, backend = backend.ref),
        )
        store.save(record, images)
        backend.saved(record, SavedAs.NEW)
        record
    }.await()

    /**
     * Saves what [change] makes of the settings of [appId], which is an app of [backend]'s from then on (R2.3), and returns the
     * record; null when the app is gone or [change] gives nothing.
     */
    suspend fun save(
        backend: DirectBackend,
        appId: String,
        images: Map<String, ByteArray>,
        change: (WebAppRecord) -> Pair<Profile, IconOptions>?,
    ): WebAppRecord? = scope.async {
        var before: WebAppRecord? = null
        var left = {}
        val saved = store.update(appId, images) { now ->
            val (profile, icons) = change(now) ?: return@update now
            before = now
            if (now.backend != backend.ref) left = backends.leaving(now)
            backend.prepared(now.unbuilt(profile, icons, backend.ref, System.currentTimeMillis()))
        }
        val from = before ?: return@async null
        left()
        saved?.also { backend.saved(it, if (from.backend != backend.ref) SavedAs.NEW else SavedAs.CHANGED) }
    }.await()

    /** Tells its backend that a restore saved [record], to add an app that [isNew] or to change one (R11.12). */
    fun restored(record: WebAppRecord, isNew: Boolean) {
        val backend = backends.of(record) as? DirectBackend ?: return
        scope.launch { backend.saved(record, if (isNew) SavedAs.RESTORED else SavedAs.CHANGED) }
    }

    /** Removes [record]'s app, as [DirectBackend.remove] says. */
    suspend fun remove(backend: DirectBackend, record: WebAppRecord): Boolean =
        scope.async { backend.remove(record) { store.delete(record.appId) } }.await()
}

/** [DirectBackend.leaving] of the backend that [record]'s app belongs to; nothing to do for one that builds, whose app is uninstalled. */
fun Backends.leaving(record: WebAppRecord): () -> Unit = (of(record) as? DirectBackend)?.leaving(record) ?: {}

/** What the draft makes of an app's settings, or null when they are wrong. */
fun WebAppDraft.toSave(): Pair<Profile, IconOptions>? = form.result().profile?.let { it to icons }
