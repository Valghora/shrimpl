package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import com.valghora.shrimpl.ui.common.MessageState

/** The Google Play build's, which installs no apps and which Play updates (docs/SHRIMPL_SPEC.md R12.8). */
object StoreSettings : StoreItems {
    @Composable
    override fun Installation(messages: MessageState) = Unit

    @Composable
    override fun About(onChangelog: () -> Unit) = VersionOnly(onChangelog)
}
