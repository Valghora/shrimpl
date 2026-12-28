package com.valghora.shrimpl.backend

import android.content.Context
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.apkbuilder.SessionInstaller
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.install.RootInstaller
import com.valghora.shrimpl.install.SheveryInstaller

/**
 * The install methods, and the choice between them (docs/SHRIMPL_SPEC.md R6.2): the system installer, Shevery and root,
 * all of them in the standard build only (R12.8).
 */
class Installers(context: Context, private val settings: AppSettings) : InstallMethods {
    val session = SessionInstaller(context)
    private val byMethod = InstallMethod.entries.associateWith { method ->
        when (method) {
            InstallMethod.SESSION -> session
            InstallMethod.SHEVERY -> SheveryInstaller(context)
            InstallMethod.ROOT -> RootInstaller()
        }
    }

    override val methods: List<InstallMethod> = InstallMethod.entries

    override fun isGranted(method: InstallMethod): Boolean = byMethod.getValue(method).grantedWithoutAsking()

    override suspend fun requestAccess(method: InstallMethod): Boolean = byMethod.getValue(method).requestAccess()

    /** The method chosen in Settings (the system installer by default). */
    fun preferred(): Installer = byMethod.getValue(settings.installMethod.value)
}
