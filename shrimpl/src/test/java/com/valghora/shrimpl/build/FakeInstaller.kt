package com.valghora.shrimpl.build

import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.install.Availability
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.ui.TestApps
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * An installer for builds in tests: [onInstall] gets the APK's name, such as "example-2.apk", and says how the install
 * went, after which an app of Shrimpl's list is installed. [uninstalled] is what it was asked to uninstall, which goes
 * as [onUninstall] says for an app that is installed, and [allowed] whether Android lets it install apps.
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
        if (!allowed) return InstallResult.NeedsUnknownSources
        return onInstall(apk.name).also { result ->
            val known = TestApps.app.container.store.get(apk.name.substringBeforeLast('-'))
            if (result == InstallResult.Success && known != null) TestApps.install(known)
        }
    }

    override suspend fun uninstall(packageName: String): InstallResult {
        uninstalled += packageName
        if (!TestApps.app.container.isInstalled(packageName)) return InstallResult.Failure("not installed")
        return onUninstall(packageName).also { if (it == InstallResult.Success) shadowOf(TestApps.app.packageManager).removePackage(packageName) }
    }
}
