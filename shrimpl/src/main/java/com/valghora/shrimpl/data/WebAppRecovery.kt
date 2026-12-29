package com.valghora.shrimpl.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import androidx.core.graphics.createBitmap
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lists the web apps a previous install of Shrimpl, or another Shrimpl, built (docs/SHRIMPL_SPEC.md R11.6). Uninstalling
 * Shrimpl deletes its records, but each web app's APK carries its profile and icon options; on the
 * first start without records, every installed `com.valghora.shrimpl.app.*` package gets its record back.
 * An app belongs to the backend that signs with its key. Any app can take that package name, so one whose key none
 * of the [backends] has is kept [WebAppRecord.unverified] until Shrimpl builds it.
 */
class WebAppRecovery(
    private val context: Context,
    private val store: WebAppStore,
    private val settings: AppSettings,
    private val making: suspend () -> Set<String>,
    private val backends: Backends,
) {
    /** Runs once: only when Shrimpl has no records yet, so apps the user removed from the list stay removed. */
    suspend fun runOnce() = withContext(Dispatchers.IO) {
        if (settings.recoveryDone) return@withContext
        if (store.records.value.isEmpty()) findMissing()
        settings.recoveryDone = true
    }

    /**
     * Lists the installed web apps that aren't in the list (Find installed apps in Settings), and returns how many those are. An app that
     * is being made ([making]) isn't missing.
     */
    suspend fun findMissing(): Int = withContext(Dispatchers.IO) {
        val making = making()
        InstalledApps.webApps(context).mapNotNull(WebAppApk::appIdOf).count { appId ->
            val recovered = if (appId in making || store.get(appId) != null) null else recover(appId)
            try {
                if (recovered != null) store.save(recovered.record, recovered.images)
                recovered != null
            } catch (e: IOException) {
                Log.w(TAG, "Can't save $appId: ${e.message}")
                false
            }
        }
    }

    /**
     * [record] as its app says it is, once another Shrimpl may have built that (R11.14), and saves it. Null, with nothing changed, when the
     * app can't be read. Throws an IOException when the record can't be saved.
     */
    suspend fun catchUp(record: WebAppRecord): WebAppRecord? = withContext(Dispatchers.IO) {
        recover(record.appId)?.let { installed -> store.update(record.appId, installed.images) { it.caughtUp(installed.record) } }
    }

    /**
     * Gives the apps in the list whose backend isn't there to the one that has taken its place (R17.10): the included one that does
     * the same, the plugin of that name, which the user has allowed with another key since, or whatever has shown that it signs with the key that signed them.
     */
    suspend fun adopt() = withContext(Dispatchers.IO) {
        store.records.value.filter { !backends.has(it.backend) }.forEach { record ->
            val plugin = record.backend.packageName?.let { name -> backends.plugins.firstOrNull { it.ref.packageName == name } }
            val by = backends.current(record.backend).takeIf(backends::has) ?: plugin?.ref ?: record.signerFingerprint.ifEmpty { null }?.let(backends::signing)?.ref ?: return@forEach
            try {
                store.update(record.appId) { if (it.backend == record.backend) it.copy(backend = by) else it }
            } catch (e: IOException) {
                Log.w(TAG, "Can't save ${record.appId}: ${e.message}")
            }
        }
    }

    /** What the installed web app [appId] says of itself, for the list; null when it isn't installed or can't be read. Off the main thread. */
    fun recover(appId: String): EmbeddedRecord.Recovered? {
        val name = WebAppApk.packageNameFor(appId)
        return try {
            val info = context.packageManager.getPackageInfo(name, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            read(info, ::drawnIcon)?.let { recovered -> recovered.copy(record = owned(recovered.record)) }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /** [record], just read, as the app of the backend that signs like it, or for one of another key, of the one that would build it again. */
    private fun owned(record: WebAppRecord): WebAppRecord {
        val owner = backends.signing(record.signerFingerprint, settles = true)
        return record.copy(unverified = owner == null, backend = (owner ?: backends.builder)?.ref ?: record.backend)
    }

    /**
     * The launcher icon's two layers drawn into one square PNG of at most [MAX_ICON_PX]; null when
     * either can't be decoded.
     */
    private fun drawnIcon(background: ByteArray, foreground: ByteArray): ByteArray? {
        val back = decodeBounded(background) ?: return null
        val front = decodeBounded(foreground) ?: return null
        val size = maxOf(back.width, back.height, front.width, front.height).coerceAtMost(MAX_ICON_PX)
        val out = createBitmap(size, size)
        Canvas(out).apply {
            val bounds = Rect(0, 0, size, size)
            drawBitmap(back, null, bounds, null)
            drawBitmap(front, null, bounds, null)
        }
        return ByteArrayOutputStream().use { stream ->
            out.compress(Bitmap.CompressFormat.PNG, 100, stream)
            stream.toByteArray()
        }
    }

    /**
     * [bytes] decoded at the smallest power-of-two scale that keeps it at least [MAX_ICON_PX] across,
     * so a huge layer in another app's APK can't use up the memory.
     */
    private fun decodeBounded(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_ICON_PX) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val TAG = "Shrimpl"

        /** The largest drawn icon: an adaptive icon's 108 dp at xxxhdpi. */
        private const val MAX_ICON_PX = 432

        /**
         * What the installed web app [info], which has its signing certificates, says of itself; null when it can't be read. [drawnIcon] is as
         * in [EmbeddedRecord.recover]. It is another app's file, read at every start of Shrimpl, so nothing in it may end the process.
         */
        fun read(info: PackageInfo, drawnIcon: (background: ByteArray, foreground: ByteArray) -> ByteArray?): EmbeddedRecord.Recovered? = try {
            ZipFile(requireNotNull(info.applicationInfo).sourceDir).use { EmbeddedRecord.recover(it, installed(info), drawnIcon) }
        } catch (e: IOException) {
            skipped(info.packageName, e)
        } catch (e: EmbeddedRecord.RecoveryException) {
            skipped(info.packageName, e)
        } catch (e: RuntimeException) {
            skipped(info.packageName, e)
        } catch (e: OutOfMemoryError) {
            skipped(info.packageName, e)
        }

        private fun skipped(packageName: String, why: Throwable): EmbeddedRecord.Recovered? {
            Log.w(TAG, "Skipping $packageName: $why")
            return null
        }

        private fun installed(info: PackageInfo) = EmbeddedRecord.Installed(
            packageName = info.packageName,
            versionCode = info.longVersionCode,
            versionName = info.versionName.orEmpty(),
            signerFingerprint = InstalledApps.signerFingerprint(info),
            firstInstalled = info.firstInstallTime,
            lastUpdated = info.lastUpdateTime,
        )
    }
}
