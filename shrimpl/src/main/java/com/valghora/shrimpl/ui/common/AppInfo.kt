package com.valghora.shrimpl.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** Opens Android's page of the app [packageName], where the user can uninstall it (docs/SHRIMPL_SPEC.md R17.9, R17.10). */
internal fun Context.showAppInfo(packageName: String) = try {
    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
} catch (_: ActivityNotFoundException) {
    // A device without that page has no other way to it.
}
