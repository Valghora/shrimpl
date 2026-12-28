package com.valghora.shrimpl.sites

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Log
import com.valghora.shrimpl.container
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.runtime.without
import java.io.IOException
import kotlinx.coroutines.runBlocking

/**
 * Writes what the user changes in a site window to the app's record (docs/SHRIMPL_SPEC.md R16.3), in Shrimpl's main process, the
 * only one that writes them. It isn't exported and takes calls from Shrimpl alone; [call] is its only entry point. The
 * method's argument is the key of the site.
 */
class RecordsProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Process.myUid()) throw SecurityException("Shrimpl's own")
        val context = context ?: return null
        if (method == METHOD_SHOWING) {
            extras?.getBinder(KEY_PROCESS)?.let(context.container.windowsWatch::watch)
            return null
        }
        val record = context.container.store.records.value.firstOrNull { it.windowKey != null && it.windowKey == arg } ?: return null
        when (method) {
            METHOD_CHANGE -> {
                val changes = LiveChanges.decode(extras?.getString(KEY_CHANGES))
                update(context, record, changes::applyTo)
            }
            METHOD_REFUSE -> update(context, record) { it.without(extras?.getStringArray(KEY_PERMISSIONS).orEmpty().toList()) }
            METHOD_EDIT -> return Bundle().apply { putParcelable(KEY_SCREEN, context.container.appScreens.pendingIntent(context, record.appId)) }
        }
        return null
    }

    /** On a binder thread, which a small write may block: the window waits off its main thread. */
    private fun update(context: Context, record: WebAppRecord, change: (Profile) -> Profile) {
        try {
            runBlocking {
                context.container.store.update(record.appId) { now ->
                    val profile = change(now.profile)
                    // The app can have been removed and made again since.
                    if (now.windowKey != record.windowKey || profile == now.profile) now else now.copy(profile = profile, updatedAt = System.currentTimeMillis())
                }
            }
        } catch (e: IOException) {
            Log.w("Shrimpl", "Can't save what ${record.appId}'s window sent: ${e.message}")
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        /** Saves the live settings in [KEY_CHANGES]. */
        const val METHOD_CHANGE = "change"
        const val KEY_CHANGES = "changes"

        /** Turns the settings of [KEY_PERMISSIONS] off. */
        const val METHOD_REFUSE = "refuse"
        const val KEY_PERMISSIONS = "permissions"

        /** Answers with what opens the site's edit page, in [KEY_SCREEN]. */
        const val METHOD_EDIT = "edit"
        const val KEY_SCREEN = "screen"

        /** Says that the process [KEY_PROCESS] is from has windows on the screen (R16.9); it needs no site. */
        const val METHOD_SHOWING = "showing"
        const val KEY_PROCESS = "process"

        fun authority(context: Context) = "${context.packageName}.records"
    }
}
