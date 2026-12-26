package com.valghora.shrimpl.store

import android.content.Context
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.install.RootInstaller
import com.valghora.shrimpl.install.SheveryInstaller
import com.valghora.shrimpl.update.SelfUpdates
import com.valghora.shrimpl.update.Updates

/** The standard build (docs/SHRIMPL_SPEC.md R12.8): Shevery and root installs, and its own updates. */
object Store : StoreFeatures {
    override fun privilegedInstallers(context: Context): Map<InstallMethod, Installer> =
        mapOf(InstallMethod.SHEVERY to SheveryInstaller(context), InstallMethod.ROOT to RootInstaller())

    override fun selfUpdates(context: Context, installers: Installers, settings: AppSettings): SelfUpdates =
        Updates(context, installers, installedCode = BuildConfig.VERSION_CODE, debug = BuildConfig.DEBUG, preReleases = settings.preReleases::value)
}
