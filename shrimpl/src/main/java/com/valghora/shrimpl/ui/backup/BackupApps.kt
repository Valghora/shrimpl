package com.valghora.shrimpl.ui.backup

import android.content.res.Resources
import android.graphics.Bitmap
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.InstalledApp
import com.valghora.shrimpl.icons.IconImages
import com.valghora.shrimpl.icons.RecordIcon
import com.valghora.shrimpl.plugin.Ability
import com.valghora.shrimpl.plugin.shownName
import com.valghora.shrimpl.plugins.InstalledPlugin
import com.valghora.shrimpl.plugins.PluginState
import com.valghora.shrimpl.store.Store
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
    /** The plugin that makes it, which can't be used now; null for one that is there. */
    val away: BackupStep.Needs? = null,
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

    /** The plugin that a restore can't add it without. */
    val needs: BackupStep.Needs? get() = away.takeIf { isNew }

    /** Whether it is new and a build makes it. */
    val isBuilt get() = builds && isNew

    /** Whether a restore needs a build, to install the app or for what waits in it. */
    val needsBuild get() = builds && (isNew || record.waits)

    /** Whether none of what is restored reaches the installed app before Migrate: it takes settings only from the Shrimpl that built it. */
    val needsMigrate get() = first == First.MIGRATE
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
        val names = unreadable.mapTo(mutableListOf()) { it.profile.name }
        // Made by something that only a later Shrimpl has.
        fun isNewer(app: AppBackup) = backends.current(app.backend).let { it.plugin == null && it != BackendRef.APK_BUILDER && !backends.has(it) }
        fun left() = if (names.isEmpty()) null else names.sorted().let { all -> { it: Resources -> it.getQuantityString(R.plurals.backup_unreadable_apps, all.size, all.joinToString()) } }
        val apps = readable.mapNotNull { known(it, settings.getValue(it.appId), installed[it], keys) }
        if (only != null) return Restorable(apps.filterNot { it.isNew }, listOfNotNull(left()))

        // An app that is being made has its ID already (R11.2).
        val unlisted = settings - container.store.takenIds() - container.work.newIds()
        var left: Wording? = null
        val others = unlisted.values.mapNotNull { app ->
            // Shrimpl's data was cleared, or the app taken off its list: what is installed says what it is (R11.6).
            val found = found(app)
            if (found == null && isNewer(app)) {
                app.newApp()?.let { names += it.name }
                null
            } else if (found != null) {
                val record = found.record
                known(record, app, installed(record), keys, found.images)
            } else {
                new(app)?.takeIf { made -> backends.of(made.record).problem().also { if (it != null) left = it } == null }
            }
        }
        val (new, here) = (apps + others).sortedBy { it.record.profile.name.lowercase() }.partition { it.isNew }
        return Restorable(here + new, listOfNotNull(left(), left))
    }

    /**
     * What the installed copy of [app] says of itself. A plugin that isn't there can't show that the key is its own, so then the file's word on who made
     * it counts: given to another builder, the app would have to be uninstalled. Null where nothing here is or was its builder.
     */
    private fun found(app: AppBackup): EmbeddedRecord.Recovered? {
        val plugin = maker(app).ref.takeIf { it.plugin != null && backends.current(app.backend).plugin != null }
        if (backends.builder == null && plugin == null) return null
        val found = container.recovery.recover(app.appId) ?: return null
        return if (found.record.unverified && plugin != null) found.copy(record = found.record.copy(backend = plugin)) else found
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
            signedWithOtherKey(record, keys[record.backend], installed.signer) -> RestoredApp.First.FIX
            else -> null
        }
        val now = installed?.otherShrimpl?.record?.takeIf { first == RestoredApp.First.MIGRATE }?.let(record::caughtUp) ?: record
        val restored = restored(now, settings) ?: return null
        if (now.profile.startUrl != restored.wanted.startUrl && !canOpen(restored)) return null
        val isNew = installed == null && backends.of(record).installsApps
        val away = if (backends.has(record.backend)) null else needs(record.backend, settings)
        if (isNew && away == null && !backends.has(record.backend)) return null
        return RestoredApp(settings, restored, installed?.icon ?: drawn(record, images), images, isNew, away, first = first, builds = builds(record) && backends.has(record.backend))
    }

    /**
     * The plugin [ref] that isn't there, by the name it has on this device or had in the file of [settings]; null for what isn't a plugin. The APK
     * builder of another Shrimpl is one here (R12.8).
     */
    private fun needs(ref: BackendRef, settings: AppBackup): BackupStep.Needs? {
        if (ref == BackendRef.APK_BUILDER) {
            val name = settings.pluginName?.let { shownName(it, "") }?.ifEmpty { null }
            // It can be here as a plugin that waits to be allowed, and what this Shrimpl knows it by is its name.
            return BackupStep.Needs(ref, name, why(container.plugins.installed.value.firstOrNull { it.manifest.name == name && it.manifest.has(Ability.MAKE_APPS) }))
        }
        val packageName = ref.plugin ?: return null
        val installed = container.plugins.installed.value.firstOrNull { it.packageName == packageName }
        val name = installed?.manifest?.name ?: backends.away[packageName]?.name ?: shownName(settings.pluginName.orEmpty(), packageName)
        return BackupStep.Needs(ref, name, backends.away[packageName]?.why ?: why(installed))
    }

    /** Why the plugin [installed] can't be used, one that the user was never asked about too; null for one that isn't on the device. */
    private fun why(installed: InstalledPlugin?) = when (installed?.state) {
        null -> Away.Why.GONE
        PluginState.TOO_NEW -> Away.Why.TOO_NEW
        else -> Away.Why.NOT_ALLOWED
    }

    /**
     * What makes a new app with [settings] here: the backend in the file, or a plugin of its name that the user has allowed with another key. One
     * of a plugin that isn't there needs it. What the APK Builder in another Shrimpl made goes to a plugin that makes apps, and needs one where
     * there is none.
     */
    private fun maker(settings: AppBackup): Backend {
        val ref = backends.current(settings.backend)
        return backends.all.firstOrNull { it.ref == ref }
            ?: ref.plugin?.let { name -> backends.plugins.firstOrNull { it.ref.packageName == name } ?: backends.of(ref) }
            ?: backends.builder
            ?: backends.of(ref)
    }

    /** A new app with [settings], of its [maker]. Null as in [known]. */
    private suspend fun new(settings: AppBackup): RestoredApp? {
        val profile = settings.newApp() ?: return null
        val backend = maker(settings)
        val needs = if (backends.has(backend.ref)) null else needs(backend.ref, settings)
        val icon = settings.icon?.restored(profile.name, brands = Store.brands != null, picture = ::picture)
        val icons = icon?.icons ?: IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(IconOptions.letterFor(profile.name)))
        val record = WebAppRecord.create(
            profile, icons, templateVersion = 0, signerFingerprint = "", now = System.currentTimeMillis(), buildNumber = 0, backend = backend.ref,
        ).copy(plugins = settings.plugins)
        if (!canOpen(record)) return null
        val images = icon?.images.orEmpty()
        return RestoredApp(
            settings, (backend as? DirectBackend)?.prepared(record) ?: record, drawn(record, images), images, isNew = true, away = needs,
            builds = builds(record) && needs == null,
        )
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
