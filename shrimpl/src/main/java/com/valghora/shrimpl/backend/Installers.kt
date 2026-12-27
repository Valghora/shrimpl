package com.valghora.shrimpl.backend

import android.content.Context
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.apkbuilder.SessionInstaller
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.data.InstallMethod
import com.valghora.shrimpl.store.Store

/** The install methods as Shrimpl's pages use them (docs/SHRIMPL_SPEC.md R6.2), which gives them no way to the builder (R4.6). */
interface InstallMethods {
    /** The methods Settings offers, in the order it lists them. */
    val methods: List<InstallMethod>

    /** Whether the user has let Shrimpl use [method] already, so Settings shows it without asking. */
    fun isGranted(method: InstallMethod): Boolean

    /** Asks for [method]'s access (the root manager's prompt, Shizuku's dialog); whether it was granted. */
    suspend fun requestAccess(method: InstallMethod): Boolean
}

/**
 * The install methods this build offers, and the choice between them (docs/SHRIMPL_SPEC.md R6.2):
 * the system installer always, and Shevery and root in the standard build only (R12.8).
 */
class Installers(context: Context, private val settings: AppSettings) : InstallMethods {
    val session = SessionInstaller(context)
    private val byMethod = mapOf(InstallMethod.SESSION to session) + Store.privilegedInstallers(context)

    override val methods: List<InstallMethod> = InstallMethod.entries.filter { it in byMethod }

    init {
        // A method saved by a build that offered it, before a store's build replaced that one.
        if (settings.installMethod.value !in byMethod) settings.setInstallMethod(InstallMethod.SESSION)
    }

    /** The installer for [method]; the system installer for a method this build doesn't offer. */
    private fun of(method: InstallMethod): Installer = byMethod[method] ?: session

    override fun isGranted(method: InstallMethod): Boolean = of(method).grantedWithoutAsking()

    override suspend fun requestAccess(method: InstallMethod): Boolean = of(method).requestAccess()

    /** The method chosen in Settings (the system installer by default). */
    fun preferred(): Installer = of(settings.installMethod.value)
}
