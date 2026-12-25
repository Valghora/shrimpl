package com.valghora.shrimpl.ui.common

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import kotlinx.coroutines.delay

/**
 * A short message (docs/SHRIMPL_SPEC.md R1.7): that something worked ([Tone.SUCCESS]), went wrong ([Tone.ERROR]) or
 * is good to know ([Tone.INFO]). It goes by itself after a while, unless it [stays] until its Dismiss is selected, as
 * an error does, and any goes when swiped left or right. [undo] gives it an Undo button. [text] is read as it shows,
 * in the language Shrimpl has then.
 */
class AppMessage(val tone: Tone, val stays: Boolean = tone == Tone.ERROR, val undo: (() -> Unit)? = null, val text: (Resources) -> String) {
    companion object {
        fun error(text: String) = AppMessage(Tone.ERROR) { text }

        /** Some of the settings are wrong. The page highlights those, so this one goes by itself. */
        fun fixFirst() = AppMessage(Tone.ERROR, stays = false) { it.getString(R.string.fix_settings_first) }
    }
}

/** The message of one screen or ViewModel, one at a time: a new one takes the place of the last. */
@Stable
class MessageState {
    var current by mutableStateOf<AppMessage?>(null)
        private set

    /** Where [current] is among all messages shown, of every state: the greater came later. */
    internal var turn = 0L
        private set

    fun show(message: AppMessage) {
        turn = ++turns
        current = message
    }

    /** What went wrong is being tried again, so an error still showing no longer holds. */
    fun clearError() {
        if (current?.tone == Tone.ERROR) current = null
    }

    /** [message] was read; a newer one stays. */
    fun dismiss(message: AppMessage) {
        if (current === message) current = null
    }

    private companion object {
        /** Messages are shown on the main thread only. */
        var turns = 0L
    }
}

/** What Shrimpl says that belongs to no screen, such as what came of a backup (R11.12). */
val LocalMessages = staticCompositionLocalOf { MessageState() }

/**
 * Where a [PageScaffold], or a sheet that covers its page, shows messages (docs/SHRIMPL_SPEC.md R1.7), at the bottom and
 * above its buttons: its [own] or [LocalMessages], whichever is newer; with two panes only the list shows the latter
 * ([showsShared]). [focus] keeps the keyboard focus on the page when it was on the button of a message that goes.
 * [margin] is the space around the card.
 */
@Composable
fun MessageHost(
    own: MessageState,
    focus: PageFocus,
    showsShared: Boolean = !LocalInPane.current,
    margin: PaddingValues = PaddingValues(MESSAGE_MARGIN),
) {
    val shared = LocalMessages.current
    val ownMessage = own.current
    val sharedMessage = if (showsShared) shared.current else null
    val state = if (sharedMessage != null && (ownMessage == null || shared.turn > own.turn)) shared else own
    LaunchedEffect(ownMessage, sharedMessage) {
        // The newer one takes the place of the other, which doesn't come back after it.
        if (ownMessage != null && sharedMessage != null) if (state === own) shared.dismiss(sharedMessage) else own.dismiss(ownMessage)
    }
    AnimatedContent(
        state to state.current,
        // The room changes little by little, and the card isn't cut off at its edge meanwhile.
        transitionSpec = { fadeIn() togetherWith fadeOut() using SizeTransform(clip = false) },
        contentAlignment = Alignment.BottomCenter,
        label = "message",
    ) { (from, message) ->
        if (message != null) {
            MessageCard(message, focus, margin, onAway = { from.dismiss(message) }) {
                // The card fades out, so a second select can still reach the button.
                if (from.current === message) {
                    from.dismiss(message)
                    message.undo?.invoke()
                }
            }
        }
    }
}

/**
 * [message] as a card in the shape of a notice (R1.5), like the web apps' own (docs/TEMPLATE_SPEC.md T3.5). [onAway]
 * runs once its time is up or it was swiped away, and accessibility services can dismiss it the same way, as one that
 * goes by itself has no button for it.
 */
@Composable
private fun MessageCard(message: AppMessage, focus: PageFocus, margin: PaddingValues, onAway: () -> Unit, onButton: () -> Unit) {
    var hasFocus by remember { mutableStateOf(false) }
    val holdFocus = { if (hasFocus) focus.hold() }
    val leave = {
        holdFocus()
        onAway()
    }
    if (!message.stays) {
        // Longer where the user asked Android for more time to read or act.
        val hasButton = message.undo != null
        val usual = if (hasButton) MESSAGE_WITH_BUTTON_MS else MESSAGE_MS
        val shownFor = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(usual, containsText = true, containsControls = hasButton) ?: usual
        LaunchedEffect(message) {
            delay(shownFor)
            leave()
        }
    }
    val button = if (message.undo != null) R.string.action_undo else R.string.action_dismiss.takeIf { message.stays }
    val text = message.text(LocalResources.current)
    // The icon that says so is decoration.
    val spoken = if (message.tone == Tone.ERROR) stringResource(R.string.message_error_spoken, text) else null
    Box(Modifier.fillMaxWidth().padding(margin), contentAlignment = Alignment.BottomCenter) {
        SwipeAway(message, leave, Modifier.widthIn(max = MESSAGE_WIDTH).onFocusChanged { hasFocus = it.hasFocus }) {
            ToneCard(
                tone = message.tone,
                icon = when (message.tone) {
                    Tone.SUCCESS -> Icons.Filled.CheckCircle
                    Tone.ERROR -> ErrorIcon
                    else -> Icons.Filled.Info
                },
                iconLabel = null,
                text = text,
                buttons = listOfNotNull(
                    button?.let {
                        stringResource(it) to {
                            holdFocus()
                            onButton()
                        }
                    },
                ),
                textModifier = Modifier.semantics {
                    liveRegion = LiveRegionMode.Polite
                    if (spoken != null) contentDescription = spoken
                    dismiss {
                        leave()
                        true
                    }
                },
            )
        }
    }
}

private const val MESSAGE_MS = 4_000L

/** Time to reach the button as well. */
private const val MESSAGE_WITH_BUTTON_MS = 10_000L

/** The space between a message and the edges of the page it is on. */
private val MESSAGE_MARGIN = 16.dp

/** A line much longer than this is slow to read across. */
private val MESSAGE_WIDTH = 600.dp
