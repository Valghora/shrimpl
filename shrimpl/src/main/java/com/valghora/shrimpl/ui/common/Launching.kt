package com.valghora.shrimpl.ui.common

import android.content.ActivityNotFoundException
import androidx.activity.result.ActivityResultLauncher

/**
 * Opens another app's screen, such as Android's file picker (docs/SHRIMPL_SPEC.md R5.2, R10.1, R11.12), or runs
 * [onNoApp] on a device that has no app for it: a stripped-down or managed one can lack even that.
 */
fun <I> ActivityResultLauncher<I>.launch(input: I, onNoApp: () -> Unit) = try {
    launch(input)
} catch (_: ActivityNotFoundException) {
    onNoApp()
}
