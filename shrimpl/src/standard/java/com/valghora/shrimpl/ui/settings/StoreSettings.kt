package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import com.valghora.shrimpl.ui.common.MessageState

/** The standard build's: the install method, and Shrimpl's own updates (docs/SHRIMPL_SPEC.md R12.8). */
object StoreSettings : StoreItems {
    @Composable
    override fun Installation(messages: MessageState) = InstallSection(messages)

    @Composable
    override fun About(onChangelog: () -> Unit) = UpdateItems(onChangelog)
}
