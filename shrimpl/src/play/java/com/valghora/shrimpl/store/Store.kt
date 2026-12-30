package com.valghora.shrimpl.store

import android.content.Context
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.install.Installers
import com.valghora.shrimpl.update.SelfUpdates

/**
 * The Google Play build (docs/SHRIMPL_SPEC.md R12.8): only the system installer, and no updates of its
 * own, since Play updates Shrimpl and its policy allows no other updater.
 */
object Store : StoreFeatures {
    override fun privilegedInstallers(context: Context): List<Installer> = emptyList()

    override fun selfUpdates(context: Context, installers: Installers, settings: AppSettings): SelfUpdates? = null
}
