package com.valghora.shrimpl.build

import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.install.Availability
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import java.io.File

/**
 * An installer for builds in tests: [onInstall] gets the APK's name, such as "example-2.apk", and says how the install
 * went. [uninstalled] is what it was asked to uninstall, which goes as [onUninstall] says, and [allowed] whether
 * Android lets it install apps.
 */
internal class FakeInstaller(
    var allowed: Boolean = true,
    private val onUninstall: suspend (String) -> InstallResult = { InstallResult.Success },
    private val onInstall: suspend (String) -> InstallResult,
) : Installer {
    val uninstalled = mutableListOf<String>()

    override val method = InstallMethod.SESSION

    override suspend fun availability() = Availability.AVAILABLE

    override fun needsUnknownSources() = !allowed

    override suspend fun install(apk: File): InstallResult {
        check(apk.length() > 0) { "no APK to install" }
        return if (allowed) onInstall(apk.name) else InstallResult.NeedsUnknownSources
    }

    override suspend fun uninstall(packageName: String): InstallResult {
        uninstalled += packageName
        return onUninstall(packageName)
    }
}
