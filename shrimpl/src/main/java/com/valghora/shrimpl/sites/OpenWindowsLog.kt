package com.valghora.shrimpl.sites

import android.content.Context
import android.os.Process
import android.provider.Settings
import android.util.AtomicFile
import android.util.Log
import com.valghora.shrimpl.core.windows.OpenWindow
import com.valghora.shrimpl.core.windows.OpenWindows
import java.io.File
import java.io.IOException

/**
 * Which windows of web apps are on the screen, one file for each process that had some (docs/SHRIMPL_SPEC.md R16.9): the process
 * of the site windows writes its own, and Shrimpl's main process reads and deletes those of processes that ended.
 */
class OpenWindowsLog(private val context: Context) {
    private val folder = File(context.noBackupFilesDir, "open-windows")

    /** Writes down that this process has [windows] on the screen. */
    fun write(windows: List<OpenWindow>) {
        val file = AtomicFile(File(folder, Process.myPid().toString()))
        if (windows.isEmpty()) return file.delete()
        folder.mkdirs()
        try {
            val out = file.startWrite()
            try {
                out.write(OpenWindows.encode(OpenWindows(boot(), System.currentTimeMillis(), windows)).toByteArray())
                file.finishWrite(out)
            } catch (e: IOException) {
                file.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            // Full storage, say: then they can't be offered.
            Log.w("Shrimpl", "Can't write down the open windows: ${e.message}")
        }
    }

    /** The processes that left a file, by their number. */
    fun processes(): List<Int> = folder.list().orEmpty().mapNotNull(String::toIntOrNull)

    /** What the process [pid] had on the screen, or null when that is from before the device's last start. */
    fun read(pid: Int): OpenWindows? = try {
        OpenWindows.decode(File(folder, pid.toString()).readText())?.takeIf { it.boot == boot() }
    } catch (_: IOException) {
        null
    }

    fun delete(pid: Int) {
        File(folder, pid.toString()).delete()
    }

    private fun boot() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
}
