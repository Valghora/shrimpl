package com.valghora.shrimpl.store

import android.content.Context
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.install.Installers
import com.valghora.shrimpl.install.RootInstaller
import com.valghora.shrimpl.install.SheveryInstaller
import com.valghora.shrimpl.update.FDroid
import com.valghora.shrimpl.update.SelfUpdates
import com.valghora.shrimpl.update.UpdateNotification
import com.valghora.shrimpl.update.Updates

/** The standard build (docs/SHRIMPL_SPEC.md R12.8): Shevery and root installs, and its own updates. */
object Store : StoreFeatures {
    override fun privilegedInstallers(context: Context): List<Installer> = listOf(SheveryInstaller(context), RootInstaller())

    override fun selfUpdates(context: Context, installers: Installers, settings: AppSettings): SelfUpdates? {
        if (FDroid.installed(context)) {
            // One that Shrimpl posted before F-Droid replaced it.
            UpdateNotification.withdraw(context)
            return null
        }
        return Updates(
            context,
            installers,
            installedCode = BuildConfig.VERSION_CODE,
            debug = BuildConfig.DEBUG,
            preReleases = settings.preReleases::value,
            saveFrequency = settings::setUpdateFrequency,
        )
    }
}
