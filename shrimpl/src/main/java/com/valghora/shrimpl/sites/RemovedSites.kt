package com.valghora.shrimpl.sites

import android.content.Context
import java.io.File

/**
 * The keys of removed web apps whose data is still to go (docs/SHRIMPL_SPEC.md R16.6), each an empty file: Shrimpl's main
 * process adds one before anything of the app goes, its record included, and the process of the site windows takes it away once nothing is left.
 */
class RemovedSites(context: Context) {
    private val folder = File(context.noBackupFilesDir, "removed-sites")

    fun keys(): List<String> = folder.list().orEmpty().toList()

    /** Throws an IOException when storage takes nothing: then nothing of the app may go yet. */
    fun add(key: String) {
        folder.mkdirs()
        File(folder, key).createNewFile()
    }

    fun done(key: String) {
        File(folder, key).delete()
    }
}
