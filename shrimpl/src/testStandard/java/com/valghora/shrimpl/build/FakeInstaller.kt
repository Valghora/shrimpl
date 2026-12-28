package com.valghora.shrimpl.build

import com.valghora.shrimpl.apkbuilder.Availability
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.builder
import com.valghora.shrimpl.ui.common.BuildController
import java.io.File
import org.robolectric.Shadows.shadowOf

/**
 * An installer for builds in tests: [onInstall] gets the APK's name, such as "example-2.apk", and says how the install
 * went, after which an app of Shrimpl's list is installed. [uninstalled] is what it was asked to uninstall, which goes
 * as [onUninstall] says for an app that is installed, and [allowed] whether Android lets it install apps. [work] is the
 * run it installs for.
 */
internal class FakeInstaller(
    var allowed: Boolean = true,
    private val onUninstall: suspend (String) -> InstallResult = { InstallResult.Success },
    private val onInstall: suspend (String) -> InstallResult,
) : Installer {
    val uninstalled = mutableListOf<String>()

    @Volatile
    var work: String? = null
        private set

    override suspend fun availability() = Availability.AVAILABLE

    override fun needsUnknownSources() = !allowed

    override suspend fun install(apk: File, work: String?, onSession: suspend (Int) -> Unit): InstallResult {
        check(apk.length() > 0) { "no APK to install" }
        this.work = work
        if (!allowed) return InstallResult.NeedsUnknownSources
        return onInstall(apk.name).also { result ->
            val known = TestApps.app.container.store.get(apk.name.substringBeforeLast('-'))
            if (result == InstallResult.Success && known != null) TestApps.install(known)
        }
    }

    override suspend fun uninstall(packageName: String, work: String?): InstallResult {
        uninstalled += packageName
        if (!TestApps.app.container.isInstalled(packageName)) return InstallResult.Failure("not installed")
        return onUninstall(packageName).also { if (it == InstallResult.Success) shadowOf(TestApps.app.packageManager).removePackage(packageName) }
    }
}

/** Shrimpl's own backend, except that it installs with [installer] rather than as Settings say. */
internal fun backendWith(installer: Installer): BuildingBackend = ApkBackend(TestApps.app, TestApps.builder) { installer }

internal fun BuildController.start(order: BuildOrder, installer: Installer) = start(order, backendWith(installer))

internal fun BuildController.startAll(orders: List<BuildOrder>, installer: Installer) = startAll(orders, backendWith(installer))

internal fun BuildController.startFix(orders: List<BuildOrder>, installer: Installer) = startFix(orders, backendWith(installer))
