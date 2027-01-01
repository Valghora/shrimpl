package com.valghora.shrimpl.ui.settings

import androidx.compose.runtime.Composable
import com.valghora.shrimpl.ui.common.MessageState

/** What each store's build has of its own in Settings (docs/SHRIMPL_SPEC.md R12.8): the object `StoreSettings` in its source set. */
interface StoreItems {
    /** The Installation section (R6.2), whose [messages] the page shows. */
    @Composable
    fun Installation(messages: MessageState)

    /** The items of the About section (R14.3), whose [messages] the page shows; selecting the version is [onChangelog] (R14.7). */
    @Composable
    fun About(messages: MessageState, onChangelog: () -> Unit)

    /** What the build asks over whatever screen shows (R14.9). */
    @Composable
    fun Questions()
}
