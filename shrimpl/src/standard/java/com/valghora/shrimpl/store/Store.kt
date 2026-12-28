package com.valghora.shrimpl.store

import android.content.Context
import androidx.compose.runtime.Composable
import com.valghora.shrimpl.BuildConfig
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.KeySettings
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.backend.Installers
import com.valghora.shrimpl.core.discovery.SimpleIcons
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.plugins.IncludedPlugin
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.settings.InstallSection
import com.valghora.shrimpl.ui.settings.UpdateItems
import com.valghora.shrimpl.update.Updates

/**
 * The standard build (docs/SHRIMPL_SPEC.md R12.8): the APK builder with every install method, Shrimpl's own updates,
 * Brand icons and the search of sites on the local network.
 */
object Store : StoreFeatures {
    override val brands = SimpleIcons
    override val searchesLocalNetwork = true
    override val sitePermissions = false
    override val installHelp: InstallHelp? = OwnInstallHelp
    override val beforeMoving: Int? = R.string.backup_before_moving

    override fun parts(context: Context, settings: AppSettings, hasApps: () -> Boolean, onNewKey: () -> Unit): StoreParts {
        val installers = Installers(context, settings)
        val builder = ApkBackend(context, installers, settings.keyBackedUp::value)
        // No card for a key without a copy: Shrimpl asks once by itself (R5.3).
        val key = KeySettings(context, builder.builder.keys, hasApps, hasCopy = null, onCopied = { settings.setKeyBackedUp(true) }, onNewKey)
        return StoreParts(
            builder = builder,
            included = listOf(IncludedPlugin(builder.ref.id, { it.getString(R.string.plugin_apk_builder) }, key)),
            installMethods = installers,
            updates = Updates(context, installers, installedCode = BuildConfig.VERSION_CODE, debug = BuildConfig.DEBUG, preReleases = settings.preReleases::value),
        )
    }

    @Composable
    override fun InstallSettings(messages: MessageState) = InstallSection(messages)

    @Composable
    override fun AboutItems(onChangelog: () -> Unit) = UpdateItems(onChangelog)
}
