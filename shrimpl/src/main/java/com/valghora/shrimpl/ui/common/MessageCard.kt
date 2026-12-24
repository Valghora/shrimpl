package com.valghora.shrimpl.ui.common

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ui.theme.AppShapes
import kotlinx.coroutines.delay

/**
 * A short message (docs/SHRIMPL_SPEC.md R1.7): that something worked ([Tone.SUCCESS]), went wrong
 * ([Tone.ERROR]) or is good to know ([Tone.INFO]). It goes by itself after a while, unless it [stays] until
 * its Okay is selected. [text] is read as it shows, in the language Shrimpl has then.
 */
class AppMessage(val tone: Tone, val stays: Boolean = false, val text: (Resources) -> String) {
    companion object {
        fun error(text: String) = AppMessage(Tone.ERROR) { text }
    }
}

/** The message of one screen or ViewModel, one at a time: a new one takes the place of the last. */
@Stable
class MessageState {
    var current by mutableStateOf<AppMessage?>(null)
        private set

    fun show(message: AppMessage) {
        current = message
    }

    /** [message] was read; a newer one stays. */
    fun dismiss(message: AppMessage) {
        if (current === message) current = null
    }
}

/** What Shrimpl says that belongs to no screen, such as what came of a backup (R11.12). */
val LocalMessages = staticCompositionLocalOf { MessageState() }

/**
 * Where a screen's Scaffold shows messages (docs/SHRIMPL_SPEC.md R1.7), at the bottom and above its floating
 * button: its [own], or else [LocalMessages], which with two panes only the list shows ([showsShared]).
 */
@Composable
fun MessageHost(own: MessageState, showsShared: Boolean = !LocalInPane.current) {
    val shared = LocalMessages.current
    val state = if (own.current != null || !showsShared) own else shared
    AnimatedContent(state to state.current, transitionSpec = { fadeIn() togetherWith fadeOut() }, contentAlignment = Alignment.BottomCenter, label = "message") { (from, message) ->
        if (message != null) MessageCard(message, onGone = { from.dismiss(message) })
    }
}

/** [message] as a card in the shape of a notice (R1.5), like the web apps' own (docs/TEMPLATE_SPEC.md T3.5). */
@Composable
private fun MessageCard(message: AppMessage, onGone: () -> Unit) {
    if (!message.stays) {
        // Longer where the user asked Android for more time to read.
        val shownFor = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(MESSAGE_MS, containsText = true) ?: MESSAGE_MS
        LaunchedEffect(message) {
            delay(shownFor)
            onGone()
        }
    }
    val color = message.tone.content
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier
                .widthIn(max = MESSAGE_WIDTH)
                .fillMaxWidth()
                .background(message.tone.container, AppShapes.Notice)
                .heightIn(min = 56.dp)
                .padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = if (message.stays) 4.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                when (message.tone) {
                    Tone.SUCCESS -> Icons.Filled.CheckCircle
                    Tone.ERROR -> ErrorIcon
                    else -> Icons.Filled.Info
                },
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(24.dp),
            )
            Text(
                message.text(LocalResources.current),
                style = MaterialTheme.typography.bodyMedium,
                color = color,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (message.stays) {
                ToneButton(stringResource(R.string.action_ok), message.tone, onGone)
            }
        }
    }
}

private const val MESSAGE_MS = 4_000L

/** A line much longer than this is slow to read across. */
private val MESSAGE_WIDTH = 600.dp
