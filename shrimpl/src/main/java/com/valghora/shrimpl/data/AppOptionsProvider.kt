package com.valghora.shrimpl.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.Log
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.HexColor
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.ProfileValidator
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.runBlocking

/**
 * A web app's link to the Shrimpl that built it: it saves what the app's App options panel changed to
 * the app's record, so its edit page shows it (docs/SHRIMPL_SPEC.md R11.9), answers the app's live
 * settings, so a change saved on the edit page reaches it without a rebuild (R11.10), hands it the
 * ad blocking lists it uses (R15.3), and opens its rebuild, edit and backup pages (R11.11, R11.12). The provider is
 * exported, so it answers only the caller itself, about itself: a package of one of Shrimpl's records,
 * signed with the key that record was built with (android-permissions-security skill). It holds no
 * data; [call] is its only entry point.
 */
class AppOptionsProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        AppOptionsSync.METHOD -> extras?.let(::saveOptions)
        AppOptionsSync.METHOD_SETTINGS -> liveSettings(extras)
        AppOptionsSync.METHOD_REBUILD -> rebuildScreen(RebuildChanges.decode(extras?.getString(AppOptionsSync.KEY_CHANGES)))
        AppOptionsSync.METHOD_EDIT -> editScreen(headerColor = extras?.getBoolean(AppOptionsSync.KEY_HEADER_COLOR) == true)
        AppOptionsSync.METHOD_BACKUP -> backupScreen(extras)
        else -> null
    }

    /**
     * The caller's live settings (R11.10), or nothing when Shrimpl didn't build it. What waits for a rebuild
     * in the app comes in [extras], and a restore it hasn't taken yet goes back with the settings (R11.12).
     */
    private fun liveSettings(extras: Bundle?): Bundle? {
        val context = context ?: return null
        val caller = callerRecord(context.container.store.records.value) ?: return null
        val record = update(caller) { it.heard(extras) } ?: caller
        val settings = LiveSettings.of(record.profile)
        return Bundle().apply {
            putString(AppOptionsSync.KEY_USER_AGENT_MODE, settings.userAgentMode.name)
            // Always on now (T5.5). An app built while it was a setting takes no answer without it.
            putBoolean(AppOptionsSync.KEY_LINK_MENU, true)
            putBoolean(AppOptionsSync.KEY_KEEP_ALIVE, false)
            putBoolean(AppOptionsSync.KEY_PAUSE_SCREEN_OFF, settings.pauseWhenScreenOff)
            putBoolean(AppOptionsSync.KEY_PAUSE_POWER_SAVE, settings.pauseOnPowerSave)
            putString(AppOptionsSync.KEY_AD_BLOCKING, settings.adBlocking.name)
            putString(AppOptionsSync.KEY_DARK_MODE, settings.darkMode.name)
            putBoolean(AppOptionsSync.KEY_APP_BANNERS, settings.hideAppBanners)
            // T5.12: left out until the user chooses, so the app follows the input connected.
            settings.pullToRefresh?.let { putBoolean(AppOptionsSync.KEY_PULL_TO_REFRESH, it) }
            putString(AppOptionsSync.KEY_HEADER_MODE, settings.headerMode.name)
            putString(AppOptionsSync.KEY_HEADER_COLOR, settings.headerColor)
            putString(AppOptionsSync.KEY_HIDDEN_ELEMENTS, HiddenElements.encode(settings.hiddenElements))
            record.restored?.let {
                putLong(AppOptionsSync.KEY_RESTORED, it)
                putString(AppOptionsSync.KEY_CHANGES, (record.waiting ?: RebuildChanges()).encode())
            }
            // R15.3: the version of each list the app's settings use; 0 until Shrimpl has a copy.
            FilterList.forSettings(settings.adBlocking, settings.hideAppBanners).forEach { list ->
                putLong(AppOptionsSync.KEY_LIST_VERSION + list.id, context.container.filterLists.version(list))
            }
        }
    }

    /**
     * A list's file (R15.3), read-only, for a caller whose ad blocking uses it. A list is too large for a
     * [call] answer, which Binder caps near 1 MB.
     */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context ?: throw FileNotFoundException(uri.toString())
        val segments = uri.pathSegments
        val list = segments.takeIf { it.size == 2 && it[0] == AppOptionsSync.LIST_PATH }?.let { FilterList.byId(it[1]) }
            ?: throw FileNotFoundException(uri.toString())
        val record = callerRecord(context.container.store.records.value) ?: throw SecurityException("Not an app Shrimpl built")
        if (list !in FilterList.forSettings(record.profile.adBlocking, record.profile.hideAppBanners)) throw SecurityException("${list.id} isn't on for this app")
        val file = context.container.filterLists.file(list) ?: throw FileNotFoundException(list.id)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Saves the panel's changes to the caller's record (R11.9). */
    private fun saveOptions(extras: Bundle): Bundle? {
        val context = context ?: return null
        val caller = callerRecord(context.container.store.records.value) ?: return saved(false)
        val changes = LiveChanges(
            userAgentMode = extras.flag(AppOptionsSync.KEY_DESKTOP_SITE)?.let { if (it) UaMode.DESKTOP else UaMode.MOBILE },
            headerMode = extras.choice<HeaderMode>(AppOptionsSync.KEY_HEADER_MODE),
            headerColor = extras.getString(AppOptionsSync.KEY_HEADER_COLOR)?.takeIf(HexColor::isValid),
            darkMode = extras.choice<DarkMode>(AppOptionsSync.KEY_DARK_MODE),
            pullToRefresh = extras.flag(AppOptionsSync.KEY_PULL_TO_REFRESH),
            adBlocking = extras.choice<AdBlocking>(AppOptionsSync.KEY_AD_BLOCKING),
            hideAppBanners = extras.flag(AppOptionsSync.KEY_APP_BANNERS),
            pauseWhenScreenOff = extras.flag(AppOptionsSync.KEY_PAUSE_SCREEN_OFF),
            pauseOnPowerSave = extras.flag(AppOptionsSync.KEY_PAUSE_POWER_SAVE),
            // T5.10: decode keeps only entries the app could have made, so a caller can't store anything else.
            hiddenElements = extras.getString(AppOptionsSync.KEY_HIDDEN_ELEMENTS)?.let(HiddenElements::decode),
        )
        val kept = update(caller) { record ->
            val heard = record.heard(extras)
            val profile = changes.applyTo(heard.profile)
            if (profile == heard.profile) heard else heard.copy(profile = profile, updatedAt = System.currentTimeMillis())
        }
        return saved(kept != null)
    }

    /**
     * Saves what [change] makes of the record of [caller], and returns it; null when it can't be written, as with
     * full storage: an exception here would end Shrimpl. On a binder thread: blocking it for one small atomic
     * write is fine, and the web app waits off its main thread.
     */
    private fun update(caller: WebAppRecord, change: (WebAppRecord) -> WebAppRecord): WebAppRecord? {
        val store = context?.container?.store ?: return null
        return try {
            runBlocking { store.update(caller.appId, change = change) }
        } catch (e: IOException) {
            Log.w(TAG, "Can't save what ${caller.appId} sent: ${e.message}")
            null
        }
    }

    /** This record with what the app says waits for a rebuild in it (R11.12); an app from before it says so says nothing. */
    private fun WebAppRecord.heard(extras: Bundle?): WebAppRecord {
        val changes = RebuildChanges.decode(extras?.getString(AppOptionsSync.KEY_CHANGES)) ?: return this
        return appWaits(changes, taken = extras?.takeIf { it.containsKey(AppOptionsSync.KEY_RESTORED) }?.getLong(AppOptionsSync.KEY_RESTORED))
    }

    /** The page to back up or restore several apps or Shrimpl on (R11.12), which tells the caller nothing about the others. */
    private fun backupScreen(extras: Bundle?): Bundle? {
        val context = context ?: return null
        val record = callerRecord(context.container.store.records.value) ?: return null
        update(record) { it.heard(extras) }
        fun asked(key: String) = extras?.getBoolean(key) == true
        return screen(context, AppScreen.Backup(record.appId, asked(AppOptionsSync.KEY_RESTORE), asked(AppOptionsSync.KEY_SHRIMPL)))
    }

    /** The rebuild page for the caller with its [changes] (R11.11), or null when they change nothing or make no valid app. */
    private fun rebuildScreen(changes: RebuildChanges?): Bundle? {
        val context = context ?: return null
        val record = callerRecord(context.container.store.records.value) ?: return null
        if (changes == null || changes.options.isEmpty()) return null
        if (ProfileValidator.validate(changes.applyTo(record.profile)).isNotEmpty()) return null
        return screen(context, AppScreen.Rebuild(record.appId, changes))
    }

    /** The caller's edit page (R11.11). */
    private fun editScreen(headerColor: Boolean): Bundle? {
        val context = context ?: return null
        val record = callerRecord(context.container.store.records.value) ?: return null
        return screen(context, AppScreen.Edit(record.appId, headerColor))
    }

    private fun screen(context: Context, screen: AppScreen) =
        Bundle().apply { putParcelable(AppOptionsSync.KEY_SCREEN, context.container.appScreens.pendingIntent(context, screen)) }

    /** The answer to [saveOptions]: whether this Shrimpl built the caller and saved the change. */
    private fun saved(value: Boolean) = Bundle().apply { putBoolean(AppOptionsSync.KEY_SAVED, value) }

    /**
     * The record of the app calling, if it is one Shrimpl built (or a recovered one Shrimpl trusts,
     * R11.6) and still signed with that record's key.
     */
    private fun callerRecord(records: List<WebAppRecord>): WebAppRecord? {
        val pm = context?.packageManager ?: return null
        val packages = pm.getPackagesForUid(Binder.getCallingUid()).orEmpty().toSet()
        val record = records.firstOrNull { it.packageName in packages } ?: return null
        val container = context?.container ?: return null
        if (!record.trusted(container.currentKeyFingerprint())) return null
        val info = try {
            pm.getPackageInfo(record.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        return record.takeIf { InstalledApps.signerFingerprint(info) == it.signerFingerprint }
    }

    /** The value [key] names, or null when it names none of [T]'s. */
    private inline fun <reified T : Enum<T>> Bundle.choice(key: String): T? = getString(key)?.let { name -> enumValues<T>().firstOrNull { it.name == name } }

    private fun Bundle.flag(key: String): Boolean? = if (containsKey(key)) getBoolean(key) else null

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private companion object {
        const val TAG = "Shrimpl"
    }
}
