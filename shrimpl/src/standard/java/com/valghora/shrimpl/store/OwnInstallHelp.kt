package com.valghora.shrimpl.store

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.net.toUri
import com.valghora.shrimpl.R

/** Shrimpl installs apps itself in the standard build, once "Install unknown apps" is on for it (docs/SHRIMPL_SPEC.md R6.2, R6.3). */
object OwnInstallHelp : InstallHelp {
    override val permissionTitle = R.string.build_title_permission
    override val permissionDetail = R.string.build_permission_detail
    override val methodStopped = R.string.build_method_unavailable
    override val methodStoppedForList = R.string.batch_method_unavailable
    override val systemInstaller = R.string.action_use_system_installer

    override fun isAllowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    override fun openSettings(context: Context) =
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
}
