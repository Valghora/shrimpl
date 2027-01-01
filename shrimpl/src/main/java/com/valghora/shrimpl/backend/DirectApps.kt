package com.valghora.shrimpl.backend

import android.util.Log
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.WebAppStore
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The web apps of every [DirectBackend], as Shrimpl's pages make, save and remove them (docs/SHRIMPL_SPEC.md R4.6). What takes several
 * steps runs in [scope], so a page that closes meanwhile doesn't leave it half done.
 */
class DirectApps(
    private val store: WebAppStore,
    private val backends: Backends,
    private val scope: CoroutineScope,
    /** What the installed apps become that Android is asked to uninstall ([replace]). */
    private val becoming: WebAppStore,
    private val isInstalled: (String) -> Boolean,
) {
    /** The apps whose [replace] is under way in this process. */
    private val replacing: MutableSet<String> = ConcurrentHashMap.newKeySet()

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

    /**
     * [save], for an installed app that [uninstall] removes first (R2.3); null, with nothing changed, when that ends in any other way.
     * What the app becomes is written down before Android asks, which can take long: when Shrimpl ends meanwhile, or can't save the
     * app after, [finishReplacing] does it later. Throws an IOException, with nothing uninstalled, when it can't be written down.
     */
    suspend fun replace(
        backend: DirectBackend,
        appId: String,
        images: Map<String, ByteArray>,
        change: (WebAppRecord) -> Pair<Profile, IconOptions>?,
        uninstall: suspend () -> RemoveResult,
    ): WebAppRecord? = scope.async {
        val now = store.get(appId) ?: return@async null
        val (profile, icons) = change(now) ?: return@async null
        replacing += appId
        try {
            becoming.save(backend.prepared(now.unbuilt(profile, icons, backend.ref, System.currentTimeMillis())), images)
            val saved = if (uninstall() == RemoveResult.Removed) save(backend, appId, images, change) else null
            becoming.delete(appId)
            saved
        } finally {
            replacing -= appId
        }
    }.await()

    /**
     * Saves the apps whose [replace] didn't come to its end and that are uninstalled by now: at Shrimpl's start, and whenever Android has
     * uninstalled a web app, as its question can outlive Shrimpl's process. One that is still there [ASKED_MS] after the question was turned
     * down. What the user does with the app in Shrimpl meanwhile counts instead ([forget]).
     */
    suspend fun finishReplacing() = withContext(Dispatchers.IO) {
        becoming.records.value.filter { it.appId !in replacing }.forEach { app ->
            val listed = store.get(app.appId)
            val over = listed == null || listed.backend == app.backend
            try {
                if (!over && isInstalled(app.packageName)) {
                    if (System.currentTimeMillis() - app.updatedAt > ASKED_MS) becoming.delete(app.appId)
                    return@forEach
                }
                if (!over) {
                    val images = app.iconOptions.imageFiles.filter { becoming.hasImage(app.appId, it) }.associateWith { becoming.image(app.appId, it) }
                    // No question about a shortcut, as nobody may be looking.
                    store.update(app.appId, images) { app }?.let { restored(it, isNew = true) }
                }
                becoming.delete(app.appId)
            } catch (e: IOException) {
                Log.w(TAG, "Can't save ${app.appId}, which was uninstalled: ${e.message}")
            }
        }
    }

    /** The user does something else with [appId] now, so what a [replace] that didn't come to its end left doesn't count any more. */
    suspend fun forget(appId: String) {
        if (appId !in replacing && becoming.get(appId) != null) becoming.delete(appId)
    }

    /** Tells its backend that a restore saved [record], to add an app that [isNew] or to change one (R11.12). */
    fun restored(record: WebAppRecord, isNew: Boolean) {
        val backend = backends.of(record) as? DirectBackend ?: return
        scope.launch { backend.saved(record, if (isNew) SavedAs.RESTORED else SavedAs.CHANGED) }
    }

    /** Removes [record]'s app, as [DirectBackend.remove] says. */
    suspend fun remove(backend: DirectBackend, record: WebAppRecord): Boolean =
        scope.async { backend.remove(record) { store.delete(record.appId) } }.await()

    private companion object {
        const val TAG = "DirectApps"

        /** How long Android's question to uninstall an app may stay open and still count. */
        const val ASKED_MS = 60 * 60_000L
    }
}

/** [DirectBackend.leaving] of the backend that [record]'s app belongs to; nothing to do for one that builds, whose app is uninstalled. */
fun Backends.leaving(record: WebAppRecord): () -> Unit = (of(record) as? DirectBackend)?.leaving(record) ?: {}

/** What the draft makes of an app's settings, or null when they are wrong. */
fun WebAppDraft.toSave(): Pair<Profile, IconOptions>? = form.result().profile?.let { it to icons }
