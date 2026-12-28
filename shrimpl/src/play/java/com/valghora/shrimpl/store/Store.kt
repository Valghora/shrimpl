package com.valghora.shrimpl.store

import android.content.Context
import androidx.compose.runtime.Composable
import com.valghora.shrimpl.core.discovery.SimpleIcons
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.settings.VersionOnly

/**
 * The Google Play build (docs/SHRIMPL_SPEC.md R12.8): it makes and installs no apps, and has no updates of its own, since
 * Play updates Shrimpl and its policy allows neither.
 */
object Store : StoreFeatures {
    override val brands: SimpleIcons? = null
    override val searchesLocalNetwork = false
    override val sitePermissions = true
    override val installHelp: InstallHelp? = null
    override val beforeMoving: Int? = null

    override fun parts(context: Context, settings: AppSettings) = StoreParts()

    @Composable
    override fun InstallSettings(messages: MessageState) = Unit

    @Composable
    override fun SigningSettings(messages: MessageState) = Unit

    @Composable
    override fun AboutItems(onChangelog: () -> Unit) = VersionOnly(onChangelog)
}
