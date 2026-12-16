package com.valghora.shrimpl.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.util.Log
import androidx.core.graphics.createBitmap
import com.valghora.shrimpl.core.build.WebAppBuilder
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lists the web apps a previous install of Shrimpl built (docs/SHRIMPL_SPEC.md R11.6). Uninstalling
 * Shrimpl deletes its records, but each web app's APK carries its profile and icon options; on the
 * first start without records, every installed `com.valghora.shrimpl.app.*` package gets its record back.
 * Any app can take that package name, so a record whose APK isn't signed with [currentKey] (Shrimpl's
 * key's fingerprint, or null) is kept [WebAppRecord.unverified] until Shrimpl builds it.
 */
class WebAppRecovery(
    private val context: Context,
    private val store: WebAppStore,
    private val settings: AppSettings,
    private val currentKey: () -> String?,
) {
    /** Runs once: only when Shrimpl has no records yet, so apps the user removed from the list stay removed. */
    suspend fun runOnce() = withContext(Dispatchers.IO) {
        if (settings.recoveryDone) return@withContext
        if (store.records.value.isEmpty()) recoverAll()
        settings.recoveryDone = true
    }

    private suspend fun recoverAll() {
        val key = currentKey()
        val pm = context.packageManager
        val prefix = WebAppBuilder.PACKAGE_PREFIX + "."
        // Web apps are found through their launcher entry, which Shrimpl's <queries> makes visible.
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.packageName }
            .filter { it.startsWith(prefix) }
            .distinct()
            .mapNotNull { name ->
                try {
                    pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                }
            }
            .forEach { info ->
                try {
                    val recovered = ZipFile(requireNotNull(info.applicationInfo).sourceDir).use { apk ->
                        EmbeddedRecord.recover(apk, installed(info), ::drawnIcon)
                    }
                    val record = recovered.record.let { it.copy(unverified = it.signerFingerprint != key) }
                    if (store.get(record.appId) == null) store.save(record, recovered.images)
                } catch (e: IOException) {
                    Log.w(TAG, "Skipping ${info.packageName}: ${e.message}")
                } catch (e: EmbeddedRecord.RecoveryException) {
                    Log.w(TAG, "Skipping ${info.packageName}: ${e.message}")
                } catch (e: RuntimeException) {
                    // Recovery runs at every start until it finishes, so one unreadable APK must not
                    // crash Shrimpl each time it opens.
                    Log.w(TAG, "Skipping ${info.packageName}", e)
                } catch (e: OutOfMemoryError) {
                    Log.w(TAG, "Skipping ${info.packageName}: out of memory", e)
                }
            }
    }

    private fun installed(info: PackageInfo) = EmbeddedRecord.Installed(
        packageName = info.packageName,
        versionCode = info.longVersionCode,
        versionName = info.versionName.orEmpty(),
        signerFingerprint = InstalledApps.signerFingerprint(info),
        firstInstalled = info.firstInstallTime,
        lastUpdated = info.lastUpdateTime,
    )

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

    private companion object {
        const val TAG = "Shrimpl"

        /** The largest drawn icon: an adaptive icon's 108 dp at xxxhdpi. */
        const val MAX_ICON_PX = 432
    }
}
