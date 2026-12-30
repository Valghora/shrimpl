package com.valghora.shrimpl.update

import android.content.Context
import android.content.pm.PackageManager

/** The F-Droid clients that can have installed Shrimpl, which then update it (docs/SHRIMPL_SPEC.md R14.10). */
object FDroid {
    /** F-Droid and F-Droid Basic, Droid-ify, and Neo Store with its second build. */
    private val CLIENTS = setOf("org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify", "com.machiav3lli.fdroid", "com.machiav3lli.fdroid.neo")

    /**
     * Whether one of them installed this Shrimpl, or its latest update. Android names no installer after an install with
     * `adb`, and a browser or file manager for an APK that was downloaded from F-Droid's website.
     */
    fun installed(context: Context): Boolean = try {
        context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName in CLIENTS
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
