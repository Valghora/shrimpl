package com.valghora.shrimpl.ui.backup

import android.graphics.Bitmap
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstalledApp
import com.valghora.shrimpl.icons.IconImages
import com.valghora.shrimpl.icons.RecordIcon
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.ui.common.siteOf
import com.valghora.shrimpl.ui.home.signedWithOtherKey

/**
 * An app of a backup file, as a restore on this device takes it (docs/SHRIMPL_SPEC.md R11.12): the file's [settings], and its [record],
 * which has them already.
 */
class RestoredApp(
    val settings: AppBackup,
    val record: WebAppRecord,
    val icon: Bitmap,
    /** The images its icon uses, by file name, when no record of it is saved yet; null for an app in the list. */
    val images: Map<String, ByteArray>? = null,
    /** Its app isn't on the device: the user has to sign in again. */
    val isNew: Boolean = false,
    /** The site it opens now and the one in the file, when those are two. */
    val move: BackupStep.Move? = null,
    /** What only the user can do in My Apps before its installed copy can change; null where nothing is in the way. */
    val first: First? = null,
    /** Whether this Shrimpl can build it now. */
    private val builds: Boolean,
) {
    /** What comes before a build. */
    enum class First {
        /** The installed copy is signed with another key (R11.7). */
        FIX,

        /** Another Shrimpl built it (R11.14). */
        MIGRATE,
    }

    /** Whether a restore needs a build, to install the app or for what waits in it. */
    val needsBuild get() = builds && (isNew || record.waits)

    /** Whether none of what is restored reaches the installed app before Migrate: it takes settings only from the Shrimpl that built it. */
    val needsMigrate get() = first == First.MIGRATE

    /** The site a new app opens, which nothing on this device says yet. */
    val site: String? get() = siteOf(record.wanted.startUrl).takeIf { isNew }
}

/**
 * The web apps a backup or a restore can be of (docs/SHRIMPL_SPEC.md R11.12). Its functions ask the package manager, read the signing key and
 * draw icons, so they are called off the main thread.
 */
class BackupApps(private val container: AppContainer) {
    private val backends get() = container.backends

    /** The apps on this device, or [only] this one. */
    fun onDevice(only: String?): List<BackupStep.App> = container.store.records.value
        .filter { only == null || it.appId == only }
        .mapNotNull { record -> iconOnDevice(record)?.let { BackupStep.App(record.appId, record.profile.name, it) } }

    /** What a restore of a file can do. [left] says why some of its apps are left out, when it is this device that can't have or read them. */
    class Restorable(val apps: List<RestoredApp>, val left: List<Wording> = emptyList())

    /**
     * Those of [file] that can be restored: the ones on this device, then the new ones, each by name. With [only],
     * that app alone, if it is on the device.
     */
    suspend fun of(file: List<AppBackup>, only: String?): Restorable {
        val settings = file.associateBy { it.appId }
        val listed = container.store.records.value.filter { it.appId in settings && (only == null || it.appId == only) }
        val keys = backends.keys()
        val installed = listed.associateWith(::installed)
        // Its settings would be lost with the restore if this Shrimpl can't read them (R11.14).
        val (unreadable, readable) = listed.partition { container.isOtherShrimpls(it, installed[it]) && installed[it]?.otherShrimpl?.record == null }
        val names = unreadable.map { it.profile.name }
        val newer: Wording? = if (names.isEmpty()) null else { it -> it.getQuantityString(R.plurals.backup_unreadable_apps, names.size, names.joinToString()) }
        val apps = readable.mapNotNull { known(it, settings.getValue(it.appId), installed[it], keys) }
        if (only != null) return Restorable(apps.filterNot { it.isNew }, listOfNotNull(newer))

        // An app that is being made has its ID already (R11.2).
        val unlisted = settings - container.store.takenIds() - container.work.newIds()
        var left: Wording? = null
        val others = unlisted.values.mapNotNull { app ->
            // Shrimpl's data was cleared, or the app taken off its list: what is installed says what it is (R11.6).
            val found = if (backends.builder == null) null else container.recovery.recover(app.appId)
            if (found != null) {
                known(found.record, app, installed(found.record), keys, found.images)
            } else {
                new(app)?.takeIf { made -> backends.of(made.record).problem().also { if (it != null) left = it } == null }
            }
        }
        val (new, here) = (apps + others).sortedBy { it.record.profile.name.lowercase() }.partition { it.isNew }
        return Restorable(here + new, listOfNotNull(newer, left))
    }

    /**
     * The app of [record] with [settings], which is [installed] unless it isn't an app of the device's, or not there; [images] is null when the
     * record is saved. Null when the settings make no valid app, or one its backend can't have. An app of another Shrimpl's gets them on top
     * of its own, which can be newer than the record (R11.14).
     */
    private suspend fun known(
        record: WebAppRecord,
        settings: AppBackup,
        installed: InstalledApp?,
        keys: Map<BackendRef, SigningKeyCheck>,
        images: Map<String, ByteArray>? = null,
    ): RestoredApp? {
        val first = when {
            installed == null -> null
            container.isOtherShrimpls(record, installed) -> RestoredApp.First.MIGRATE
            signedWithOtherKey(record, keys[record.backend]) -> RestoredApp.First.FIX
            else -> null
        }
        val now = installed?.otherShrimpl?.record?.takeIf { first == RestoredApp.First.MIGRATE }?.let(record::caughtUp) ?: record
        val restored = restored(now, settings) ?: return null
        val (from, to) = now.profile.startUrl to restored.wanted.startUrl
        if (from != to && !canOpen(restored)) return null
        val isNew = installed == null && backends.of(record).installsApps
        if (isNew && !backends.has(record.backend)) return null
        val move = BackupStep.Move(siteOf(from), siteOf(to)).takeIf { it.from != it.to }
        return RestoredApp(settings, restored, installed?.icon ?: drawn(record, images), images, isNew, move, first, builds = builds(record) && backends.has(record.backend))
    }

    /** A new app with [settings], of the backend in the file or, when that isn't there, of the first that builds nothing. Null as in [known]. */
    private suspend fun new(settings: AppBackup): RestoredApp? {
        val profile = settings.newApp() ?: return null
        val backend = backends.all.firstOrNull { it.ref == settings.backend?.let(backends::current) } ?: backends.all.firstOrNull { it is DirectBackend } ?: return null
        val icon = settings.icon?.restored(profile.name, brands = Store.brands != null, picture = ::picture)
        val icons = icon?.icons ?: IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(IconOptions.letterFor(profile.name)))
        val record = WebAppRecord.create(
            profile, icons, templateVersion = 0, signerFingerprint = "", now = System.currentTimeMillis(), buildNumber = 0, backend = backend.ref,
        ).copy(plugins = settings.plugins)
        if (!canOpen(record)) return null
        val images = icon?.images.orEmpty()
        return RestoredApp(settings, (backend as? DirectBackend)?.prepared(record) ?: record, drawn(record, images), images, isNew = true, builds = builds(record))
    }

    /** [record] with [settings] from a backup. */
    fun restored(record: WebAppRecord, settings: AppBackup) = record.restored(settings, builds(record))

    private fun builds(record: WebAppRecord) = backends.of(record) !is DirectBackend

    /** Whether [record]'s backend can open its address; a file from anywhere can't have a window open the local network (R16.7). */
    private suspend fun canOpen(record: WebAppRecord) = backends.of(record).opensLocalNetwork || !container.discovery.isAtHome(record.wanted.startUrl)

    private fun installed(record: WebAppRecord): InstalledApp? = if (backends.of(record).installsApps) container.installedApp(record.packageName) else null

    /** The icon of [record]'s app as a list shows it, or null when it is an app of the device's that isn't installed. */
    private fun iconOnDevice(record: WebAppRecord): Bitmap? =
        if (backends.of(record).installsApps) installed(record)?.icon else drawn(record, images = null)

    private fun drawn(record: WebAppRecord, images: Map<String, ByteArray>?) =
        RecordIcon(record) { images?.getValue(it) ?: container.store.image(record.appId, it) }.round(ICON_PX)

    private fun picture(bytes: ByteArray): ByteArray? = try {
        IconImages.squarePng(bytes)
    } catch (_: IconException) {
        null
    }

    private companion object {
        /** 32 dp at the highest density there is. */
        const val ICON_PX = 128
    }
}
