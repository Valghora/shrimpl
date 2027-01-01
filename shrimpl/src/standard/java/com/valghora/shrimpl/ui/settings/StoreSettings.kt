package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.valghora.shrimpl.container
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.UpdateQuestion

/** The standard build's: the install method, and Shrimpl's own updates (docs/SHRIMPL_SPEC.md R12.8). */
object StoreSettings : StoreItems {
    @Composable
    override fun Installation(messages: MessageState) = InstallSection(messages)

    @Composable
    override fun About(messages: MessageState, onChangelog: () -> Unit) = UpdateItems(messages, onChangelog)

    @Composable
    override fun Questions() {
        LocalContext.current.container.updates?.let { UpdateQuestion(it) }
    }
}
