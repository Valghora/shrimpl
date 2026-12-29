package com.valghora.shrimpl.ui.common

import android.content.res.Resources
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.valghora.shrimpl.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * A short message (docs/SHRIMPL_SPEC.md R1.7): that something worked ([Tone.SUCCESS]), went wrong ([Tone.ERROR]) or
 * is good to know ([Tone.INFO]). It goes by itself after a while, unless it [stays] until its Dismiss is selected, as
 * an error does, and any goes when swiped left or right. [undo] gives it an Undo button. [about]: the part of its page
 * that it is about, for one that stays there; null for the whole page. [text] is read as it shows, in the language Shrimpl has then.
 */
class AppMessage(
    val tone: Tone,
    val stays: Boolean = tone == Tone.ERROR,
    val undo: (() -> Unit)? = null,
    val about: Any? = null,
    val text: (Resources) -> String,
) {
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
        /** Messages are shown on the main thread only. Starts higher in each process, as a saved one is compared with them. */
        var turns = System.currentTimeMillis()
    }
}

/** What Shrimpl says that belongs to no screen, such as what came of a backup (R11.12). */
val LocalMessages = staticCompositionLocalOf { MessageState() }

/**
 * The messages of a page, or of a sheet that covers one (docs/SHRIMPL_SPEC.md R1.7): its [own] or the [shared] ones, whichever is newer. One that
 * goes by itself shows in its [MessageHost], one that stays in a [StayingMessage]. [focus] keeps the keyboard focus on the page when it was on the
 * button of a message that goes.
 */
@Stable
class PageMessages internal constructor(internal val own: MessageState, internal val shared: MessageState?, internal val focus: PageFocus) {
    private val newer get() = shared?.takeIf { it.current != null && (own.current == null || it.turn > own.turn) } ?: own

    /** The one that shows. */
    val current: AppMessage? get() = newer.current

    /** As [MessageState.turn], of [current]. */
    internal val turn: Long get() = newer.turn

    fun dismiss(message: AppMessage) {
        own.dismiss(message)
        shared?.dismiss(message)
    }
}

/** The messages of a page that shows its [own] and, with [showsShared], those of [LocalMessages]; with two panes only the list shows the latter. */
@Composable
fun rememberPageMessages(own: MessageState, focus: PageFocus, showsShared: Boolean = !LocalInPane.current): PageMessages {
    val shared = LocalMessages.current.takeIf { showsShared }
    val ownMessage = own.current
    val sharedMessage = shared?.current
    LaunchedEffect(ownMessage, sharedMessage) {
        // The newer one takes the place of the other, which doesn't come back after it.
        if (shared != null && ownMessage != null && sharedMessage != null) if (shared.turn > own.turn) own.dismiss(ownMessage) else shared.dismiss(sharedMessage)
    }
    return remember(own, shared, focus) { PageMessages(own, shared, focus) }
}

/** The messages of the [PageScaffold] this is in; null outside one. */
val LocalPageMessages = compositionLocalOf<PageMessages?> { null }

/** Where a page shows those of [messages] that go by themselves (docs/SHRIMPL_SPEC.md R1.7): at the bottom, above its buttons. */
@Composable
fun MessageHost(messages: PageMessages) {
    AnimatedContent(
        messages.current?.takeUnless { it.stays },
        // The room changes little by little, and the card isn't cut off at its edge meanwhile.
        transitionSpec = { fadeIn() togetherWith fadeOut() using SizeTransform(clip = false) },
        contentAlignment = Alignment.BottomCenter,
        label = "message",
    ) { message ->
        if (message != null) {
            Box(Modifier.fillMaxWidth().padding(MESSAGE_MARGIN), contentAlignment = Alignment.BottomCenter) {
                MessageCard(message, messages, Modifier.widthIn(max = MESSAGE_WIDTH))
            }
        }
    }
}

/**
 * A place of the page for a message that stays (docs/SHRIMPL_SPEC.md R1.7): under the page's title, or under the heading of the section it is
 * about, in the column like a notice. It shows one whose [AppMessage.about] it [holds]. [bring] scrolls the page to a new one; by itself that is no
 * further than for the card and a heading over it to show.
 */
@Composable
fun StayingMessage(modifier: Modifier = Modifier, bring: (suspend () -> Unit)? = null, holds: (about: Any?) -> Boolean) {
    val messages = LocalPageMessages.current ?: return
    val presence = rememberStayingMessage(messages, holds)
    val view = remember { BringIntoViewRequester() }
    val heading = with(LocalDensity.current) { HEADING_ROOM.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    BringNewMessage(messages, presence) {
        if (bring != null) return@BringNewMessage bring()
        // It grows into its place, so before that there is nothing to scroll to.
        snapshotFlow { presence.settled }.first { it }
        view.bringIntoView(Rect(0f, -heading, size.width.toFloat(), size.height.toFloat()))
    }
    StayingMessageCard(messages, presence, Modifier.bringIntoViewRequester(view).onSizeChanged { size = it }.then(modifier))
}

/** The one of [messages] that stays where [holds] takes what it is about, as [StayingMessageCard] shows it. */
@Composable
fun rememberStayingMessage(messages: PageMessages, holds: (about: Any?) -> Boolean): NoticePresence<AppMessage> =
    rememberNoticePresence(messages.current?.takeIf { it.stays && holds(it.about) })

/** Runs [bring] once for each message that turns up in [presence], and not again as the window is recreated. */
@Composable
fun BringNewMessage(messages: PageMessages, presence: NoticePresence<AppMessage>, bring: suspend () -> Unit) {
    var brought by rememberSaveable { mutableLongStateOf(0) }
    val latest by rememberUpdatedState(bring)
    LaunchedEffect(presence.shown) {
        if (!presence.holds || messages.turn == brought) return@LaunchedEffect
        brought = messages.turn
        latest()
    }
}

/** The card of [presence]'s message, which comes and goes as a notice does ([NoticeCard]), with its [modifier]'s spacing. */
@Composable
fun StayingMessageCard(messages: PageMessages, presence: NoticePresence<AppMessage>, modifier: Modifier = Modifier) {
    val message = presence.shown ?: return
    PresentCard(presence) {
        // Saved, so a card that scrolls back into a list isn't announced again.
        var heard by rememberSaveable { mutableLongStateOf(0) }
        val turn = remember(message) { messages.turn }
        val announces = remember(message) { heard != turn }
        LaunchedEffect(message) { heard = turn }
        MessageCard(message, messages, modifier, announces)
    }
}

/**
 * [message], one of [messages], as a card in the shape of a notice (R1.5), like the web apps' own (docs/TEMPLATE_SPEC.md T3.5). It goes
 * once its time is up or it is swiped away, and accessibility services can dismiss it the same way, as one that
 * goes by itself has no button for it. Screen readers hear it as it appears if it [announces] itself.
 */
@Composable
private fun MessageCard(message: AppMessage, messages: PageMessages, modifier: Modifier, announces: Boolean = true) {
    var hasFocus by remember { mutableStateOf(false) }
    val leave = {
        if (hasFocus) messages.focus.hold()
        messages.dismiss(message)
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
    SwipeAway(message, leave, modifier.onFocusChanged { hasFocus = it.hasFocus }) {
        ToneCard(
            tone = message.tone,
            icon = when (message.tone) {
                Tone.SUCCESS -> Symbols.CheckCircle
                Tone.ERROR -> ErrorIcon
                else -> Symbols.Info
            },
            iconLabel = null,
            text = text,
            buttons = listOfNotNull(
                button?.let {
                    stringResource(it) to {
                        // The card takes a moment to go, so a second select can still reach the button.
                        if (messages.current === message) {
                            leave()
                            message.undo?.invoke()
                        }
                    }
                },
            ),
            textModifier = Modifier.semantics {
                if (announces) liveRegion = LiveRegionMode.Polite
                if (spoken != null) contentDescription = spoken
                dismiss {
                    leave()
                    true
                }
            },
        )
    }
}

private const val MESSAGE_MS = 4_000L

/** Time to reach the button as well. */
private const val MESSAGE_WITH_BUTTON_MS = 10_000L

/** The space between a message at the bottom and the edges of the page it is on. */
private val MESSAGE_MARGIN = 16.dp

/** A section's heading with the space around it, over a message about the section. */
private val HEADING_ROOM = 60.dp

/** A line much longer than this is slow to read across. */
private val MESSAGE_WIDTH = 600.dp
