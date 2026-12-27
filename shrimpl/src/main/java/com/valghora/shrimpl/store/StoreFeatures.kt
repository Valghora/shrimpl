package com.valghora.shrimpl.store

import android.content.Context
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.update.SelfUpdates

/**
 * What a store build adds to Shrimpl (docs/SHRIMPL_SPEC.md R12.8). Each flavor's source set has an
 * object `com.valghora.shrimpl.store.Store` implementing it: the standard build (GitHub, Obtainium,
 * F-Droid) adds Shevery and root installs and its own updates; the Google Play build adds nothing.
 */
interface StoreFeatures {
    /** The install methods besides the system installer (R6.1). */
    fun privilegedInstallers(context: Context): Map<InstallMethod, Installer>

    /** Shrimpl's own updates (R14), or null where the store updates Shrimpl. */
    fun selfUpdates(context: Context, installers: Installers, settings: AppSettings): SelfUpdates?
}
