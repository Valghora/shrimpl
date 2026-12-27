package com.valghora.shrimpl.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import com.valghora.shrimpl.core.apk.WebAppApk
import java.security.MessageDigest

/**
 * What Android says about an installed web app (docs/SHRIMPL_SPEC.md R2.2): its version, when it was
 * last installed, and its launcher icon already drawn at [InstalledApps.ICON_DP], so Home doesn't draw
 * it while composing.
 */
data class InstalledApp(val packageName: String, val versionCode: Long, val lastUpdated: Long, val icon: Bitmap)

/** A build that is installed: its [versionCode], and its [signer]'s certificate as [InstalledApps.signerFingerprint] gives it. */
data class InstalledBuild(val versionCode: Long, val signer: String)

/** Installed web apps, as the package manager reports them. */
object InstalledApps {
    /** The size installed icons are drawn at: the largest Home shows them, a tile's. */
    const val ICON_DP = 56

    /**
     * The installed app [packageName], or null when it isn't installed. [previous] is returned as it is
     * while the package is unchanged (same version and install time), so its icon isn't loaded and
     * drawn again and Home's rows see an equal value.
     */
    fun find(context: Context, packageName: String, previous: InstalledApp? = null): InstalledApp? = try {
        val pm = context.packageManager
        val info = pm.getPackageInfo(packageName, 0)
        if (previous != null && previous.versionCode == info.longVersionCode && previous.lastUpdated == info.lastUpdateTime) {
            previous
        } else {
            InstalledApp(packageName, info.longVersionCode, info.lastUpdateTime, icon(context, packageName))
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * [packageName]'s launcher icon drawn at [ICON_DP], or Android's own for an app without one while it isn't installed,
     * as between the two halves of a Fix (R11.7); off the main thread.
     */
    fun icon(context: Context, packageName: String): Bitmap {
        val pm = context.packageManager
        val px = (ICON_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        val icon = try {
            pm.getApplicationIcon(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            pm.defaultActivityIcon
        }
        return icon.toBitmap(px, px)
    }

    /** Whether [packageName] is installed, without loading its icon as [find] does. */
    fun isInstalled(context: Context, packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /**
     * The packages of the installed web apps, whether Shrimpl lists them or not: found through their launcher entries,
     * which Shrimpl's <queries> makes visible. A binder call, so off the main thread.
     */
    fun webApps(context: Context): List<String> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return context.packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.packageName }
            .filter { WebAppApk.appIdOf(it) != null }
            .distinct()
    }

    /** Which build of [packageName] is installed, or null when none is; a binder call, so off the main thread. */
    fun build(context: Context, packageName: String): InstalledBuild? = try {
        val info = context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        InstalledBuild(info.longVersionCode, signerFingerprint(info))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /**
     * The SHA-256 fingerprint of [info]'s signing certificate, in the signing key's form (colon-separated
     * upper-case hex), or empty when Android didn't report one. [info] needs GET_SIGNING_CERTIFICATES.
     */
    fun signerFingerprint(info: PackageInfo): String =
        info.signingInfo?.apkContentsSigners?.firstOrNull()?.let { signer ->
            MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString(":") { "%02X".format(it) }
        }.orEmpty()

    /** Opens the web app; false if it isn't installed or has no launcher activity. */
    fun open(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
