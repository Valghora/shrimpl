package com.valghora.shrimpl.build

import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.install.Availability
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import java.io.File

/** An installer for builds in tests: [onInstall] gets the APK's name, such as "example-2.apk", and says how the install went. */
internal class FakeInstaller(private val onInstall: suspend (String) -> InstallResult) : Installer {
    override val method = InstallMethod.SESSION

    override suspend fun availability() = Availability.AVAILABLE

    override suspend fun install(apk: File): InstallResult {
        check(apk.length() > 0) { "no APK to install" }
        return onInstall(apk.name)
    }

    override suspend fun uninstall(packageName: String) = InstallResult.Success
}
