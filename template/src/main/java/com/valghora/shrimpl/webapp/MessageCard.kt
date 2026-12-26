package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.toColorInt
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable

/**
 * What a [AppMessage] is about, which sets its icon and colors: Shrimpl's Success and Error, or the theme's
 * (the design standard, color.md, "Status").
 */
enum class MessageTone(@param:DrawableRes val icon: Int) {
    SUCCESS(R.drawable.ic_check_circle),
    ERROR(R.drawable.ic_error),
    INFO(R.drawable.ic_info),
}

/**
 * A short message (docs/TEMPLATE_SPEC.md T3.5): [text], and a button, if any, which runs [onAction]. It goes by itself
 * after a while, unless it [stays] until a button is selected, as an error does, and any goes when swiped left or right.
 */
class AppMessage(
    val text: String,
    val tone: MessageTone,
    @StringRes action: Int? = null,
    val stays: Boolean = tone == MessageTone.ERROR,
    val onAction: () -> Unit = {},
) {
    /** The button's label; one that stays always has a button, Dismiss unless told otherwise. */
    @StringRes
    val action: Int? = action ?: R.string.action_dismiss.takeIf { stays }

    /** Its buttons' labels, the one that acts last: Dismiss comes before the [action] of one that stays. */
    val buttons: List<Int> = listOfNotNull(R.string.action_dismiss.takeIf { stays && this.action != it }, this.action)

    companion object {
        /** Some settings are wrong. App options highlights those, so this one goes by itself. */
        fun fixFirst(context: Context) = AppMessage(context.getString(R.string.rebuild_fix_settings), MessageTone.ERROR, stays = false)
    }
}

/**
 * Where messages show (docs/TEMPLATE_SPEC.md T3.5): [view] holds one at a time, in place of any before it, and takes
 * no room without one. A card is as wide as [view] may be, or at most [maxWidthDp], with the shape of Shrimpl's
 * notices (docs/SHRIMPL_SPEC.md R1.5). [onChange] gets the message [show]n as it comes, and null as it goes and as
 * the one that [stand]s comes or goes.
 */
class MessageHost(private val context: Context, private val maxWidthDp: Int? = null, private val onChange: (AppMessage?) -> Unit = {}) {
    /** The swipe of the card there last. */
    private var swipe: SwipeAway? = null

    val view: Unfolding = object : Unfolding(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(maxWidthDp?.let { OptionRows.dp(context, it) } ?: Int.MAX_VALUE)
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.getMode(widthMeasureSpec)), heightMeasureSpec)
        }

        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (swipe?.takes(event) != true) return super.dispatchTouchEvent(event)
            // What is under the finger, such as the button, no longer gets the touch.
            val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            return true
        }
    }.apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }

    private val leave = Runnable(::dismiss)

    /** What [show] got last, while it shows. */
    private var told: AppMessage? = null

    /** What [stand] got last, whether it shows or [told] has its place. */
    private var standing: AppMessage? = null

    /** Shows [message], which screen readers hear. */
    fun show(message: AppMessage) {
        view.removeCallbacks(leave)
        told = message
        put(message)
        if (!message.stays) view.postDelayed(leave, time(message))
        onChange(message)
    }

    /**
     * Shows [message] for as long as it holds, until another or null takes its place here. A message [show]n
     * meanwhile has its place first, and it comes back after, without screen readers hearing it again.
     */
    fun stand(message: AppMessage?) {
        if (message === standing) return
        standing = message
        if (told != null) return
        if (message == null) view.fold() else put(message)
        onChange(null)
    }

    /** What went wrong is tried again, so an error about it no longer holds. */
    fun clearError() {
        if (told?.tone == MessageTone.ERROR) dismiss()
    }

    /** Takes [message] away, for another host to show it, if it still shows here; whether it did. */
    fun withdraw(message: AppMessage): Boolean {
        if (message !== told) return false
        dismiss()
        return true
    }

    /** Gives the card there, if any, the colors of the theme as it is now. */
    fun restyle() {
        put(told ?: standing ?: return, heard = true, fades = false)
    }

    private fun dismiss() {
        view.removeCallbacks(leave)
        told = null
        val back = standing
        if (back == null) view.fold() else put(back, heard = true)
        onChange(null)
    }

    /**
     * Takes [message] away for good, unless something else has its place by now. Only its button runs its action, but
     * where that is Dismiss, any way of dismissing it does.
     */
    private fun end(message: AppMessage, byButton: Boolean) {
        if (message !== (told ?: standing)) return
        if (message === standing) standing = null
        dismiss()
        if (byButton || message.action == R.string.action_dismiss) message.onAction()
    }

    /** Puts [message]'s card in place, where it [fades] in; screen readers have [heard] it already, or hear it now. */
    private fun put(message: AppMessage, heard: Boolean = false, fades: Boolean = true) {
        view.accessibilityLiveRegion = if (heard) View.ACCESSIBILITY_LIVE_REGION_NONE else View.ACCESSIBILITY_LIVE_REGION_POLITE
        val words = OptionRows.text(context, "", com.google.android.material.R.attr.textAppearanceBodyMedium)
        // Only the icon, which is decoration, says so on screen.
        if (message.tone == MessageTone.ERROR) words.contentDescription = context.getString(R.string.message_error_spoken, message.text)
        // One that goes by itself has no button to dismiss it.
        ViewCompat.replaceAccessibilityAction(words, AccessibilityActionCompat.ACTION_DISMISS, null) { _, _ ->
            end(message, byButton = false)
            true
        }
        val card = card(message, words)
        swipe = SwipeAway(card) { end(message, byButton = false) }
        view.show(card, fades)
        // A screen reader hears a change in a live region, not what one comes with, so the text comes last.
        words.text = message.text
    }

    /** How long [message] shows, or longer where the user asked Android for more time to read or act. */
    private fun time(message: AppMessage): Long {
        val content = AccessibilityManager.FLAG_CONTENT_TEXT or if (message.action != null) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
        val usual = if (message.action != null) WITH_ACTION_MS else TEXT_MS
        return context.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(usual, content).toLong()
    }

    /** The card of [message], with [words] for its text. */
    private fun card(message: AppMessage, words: TextView): View {
        val colors = colors(message.tone)
        val icon = ImageView(context).apply {
            setImageResource(message.tone.icon)
            imageTintList = ColorStateList.valueOf(colors.accent)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        words.setTextColor(colors.content)
        val buttons = message.buttons.map { label ->
            MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(label)
                // As wide as its label and padding, so every label ends the same distance from the card's end.
                minWidth = 0
                minimumWidth = 0
                OptionRows.colorButton(this, colors.accent)
                setOnClickListener { end(message, byButton = label == message.action) }
            }
        }
        return MessageCard(colors.container, icon, words, buttons)
    }

    /** A message's background, its text, and its icon and button. */
    private class Colors(@param:ColorInt val container: Int, @param:ColorInt val content: Int, @param:ColorInt val accent: Int)

    /** The colors of [tone] in the light or dark theme: Shrimpl's for Success and Error, the theme's own for Info (docs/DESIGN.md). */
    private fun colors(tone: MessageTone): Colors {
        val light = OptionRows.isLight(context)
        return when (tone) {
            MessageTone.SUCCESS -> if (light) SUCCESS_LIGHT else SUCCESS_DARK
            MessageTone.ERROR -> if (light) ERROR_LIGHT else ERROR_DARK
            MessageTone.INFO -> {
                val on = OptionRows.color(context, com.google.android.material.R.attr.colorOnSecondaryContainer)
                Colors(OptionRows.color(context, com.google.android.material.R.attr.colorSecondaryContainer), on, on)
            }
        }
    }

    /**
     * A message's card in the color [container], laid out as Shrimpl's notices and messages are (docs/SHRIMPL_SPEC.md
     * R3.3): one button beside [words] that take at most [MAX_LINES_BESIDE] lines there, else under them, as two are in
     * a row. Two that don't fit a row stack, the last on top. The last label ends where the card's corner begins to curve.
     */
    private inner class MessageCard(
        @ColorInt container: Int,
        private val icon: View,
        private val words: TextView,
        private val buttons: List<View>,
    ) : ViewGroup(context) {
        private val shape = MaterialShapeDrawable().apply { fillColor = ColorStateList.valueOf(container) }

        /** Whether the button, if any, is beside [words] rather than under them. */
        private var beside = true

        /** Whether [buttons] under [words] share one row. */
        private var inRow = true

        init {
            background = shape
            // Takes the clicks its buttons don't, which would otherwise reach the page under it.
            isClickable = true
            isFocusable = false
            words.setLineHeight(TypedValue.COMPLEX_UNIT_SP, LINE_SP)
            addView(icon, LayoutParams(dp(ICON_DP), dp(ICON_DP)))
            addView(words, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            buttons.forEach { addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)) }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            icon.measure(exactly(dp(ICON_DP)), exactly(dp(ICON_DP)))
            val room = width - dp(SIDE_DP) - dp(BUTTON_END_DP)
            buttons.forEach { it.measure(atMost(room), UNBOUNDED) }
            inRow = buttons.sumOf { it.measuredWidth } + dp(BUTTON_GAP_DP) * (buttons.size - 1) <= room
            val besideEnd = buttons.singleOrNull()?.let { dp(BUTTON_END_DP) + it.measuredWidth + dp(GAP_DP) } ?: dp(SIDE_DP)
            words.measure(atMost(width - dp(TEXT_START_DP) - besideEnd), UNBOUNDED)
            beside = buttons.size < 2 && words.lineCount <= MAX_LINES_BESIDE
            if (!beside) words.measure(atMost(width - dp(TEXT_START_DP) - dp(SIDE_DP)), UNBOUNDED)
            val height = when {
                beside -> maxOf(dp(HEIGHT_DP), textHeight() + dp(VERTICAL_DP) * 2, buttonsHeight() + dp(BUTTON_VERTICAL_DP) * 2)
                buttons.isEmpty() -> textHeight() + dp(TEXT_TOP_DP) * 2
                else -> buttonTop() + buttonsHeight() - labelInset() + dp(VERTICAL_DP)
            }
            // A pill with one line of text, at any text size.
            shape.setCornerSize(if (beside && words.lineCount == 1) height / 2f else dp(CORNER_DP).toFloat())
            setMeasuredDimension(width, resolveSize(height, heightMeasureSpec))
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val middle = (bottom - top) / 2
            // On the middle of the first line, at any text size.
            val iconTop = dp(TEXT_TOP_DP) + (words.lineHeight - icon.measuredHeight) / 2 + dp(ICON_DROP_DP)
            place(icon, dp(SIDE_DP), if (beside) middle - icon.measuredHeight / 2 else iconTop)
            // The room the lines have over the font's own height goes below each, except the last.
            val leading = (words.lineHeight * words.lineCount - words.measuredHeight) / 2
            place(words, dp(TEXT_START_DP), if (beside) middle - words.measuredHeight / 2 else dp(TEXT_TOP_DP) + leading)
            var end = width - dp(BUTTON_END_DP)
            var buttonTop = if (beside) middle - buttonsHeight() / 2 else buttonTop()
            buttons.asReversed().forEach { button ->
                place(button, end - button.measuredWidth, buttonTop)
                if (inRow) end -= button.measuredWidth + dp(BUTTON_GAP_DP) else buttonTop += button.measuredHeight
            }
        }

        private fun buttonsHeight() = if (inRow) buttons.maxOfOrNull { it.measuredHeight } ?: 0 else buttons.sumOf { it.measuredHeight }

        /** Puts [child] [start] from this card's start, whichever side that is on. */
        private fun place(child: View, start: Int, top: Int) {
            val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - start - child.measuredWidth else start
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }

        private fun textHeight() = words.lineHeight * words.lineCount

        /** Under the text: the label, not the touch area around it, is [VERTICAL_DP] from the text and the card's bottom. */
        private fun buttonTop() = dp(TEXT_TOP_DP) + textHeight() + dp(VERTICAL_DP) - labelInset()

        private fun labelInset() = ((buttons.firstOrNull()?.measuredHeight ?: 0) - words.lineHeight) / 2

        private fun dp(value: Int) = OptionRows.dp(context, value)

        private fun exactly(size: Int) = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)

        private fun atMost(size: Int) = MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.AT_MOST)
    }

    companion object {
        /** The space between a message over the page and the window's edges. */
        const val MARGIN_DP = 16

        /** The widest a message over the page is; a longer line is slow to read across. */
        const val MAX_WIDTH_DP = 600
        private const val TEXT_MS = 4_000
        private const val WITH_ACTION_MS = 10_000
        private val SUCCESS_LIGHT = Colors("#D4F5DC".toColorInt(), "#0F5223".toColorInt(), "#0F5223".toColorInt())
        private val SUCCESS_DARK = Colors("#1A361E".toColorInt(), "#D4F5DC".toColorInt(), "#94D699".toColorInt())
        private val ERROR_LIGHT = Colors("#FFDAD6".toColorInt(), "#8C1D18".toColorInt(), "#8C1D18".toColorInt())
        private val ERROR_DARK = Colors("#4C2521".toColorInt(), "#FFDAD6".toColorInt(), "#FFB4AA".toColorInt())

        private val UNBOUNDED = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

        /** The most lines a text takes beside its button; a longer one would make a tall, narrow column. */
        private const val MAX_LINES_BESIDE = 2
        private const val LINE_SP = 20f
        private const val HEIGHT_DP = 56
        private const val CORNER_DP = 28
        private const val ICON_DP = 24
        private const val SIDE_DP = 16
        private const val GAP_DP = 12
        private const val TEXT_START_DP = SIDE_DP + ICON_DP + GAP_DP

        /** The least space above and below the text. */
        private const val VERTICAL_DP = 12

        /** The space over a text with its button under it. */
        private const val TEXT_TOP_DP = 15

        /** Letters sit a little below the middle of their line, and so does the icon beside them. */
        private const val ICON_DROP_DP = 1

        /** The least space above and below a button beside the text. */
        private const val BUTTON_VERTICAL_DP = 4

        /** With the button's own 12 dp padding, its label ends 28 dp from the card's end. */
        private const val BUTTON_END_DP = 16

        /** Between two buttons in a row: 40 dp between their labels. */
        private const val BUTTON_GAP_DP = 16
    }
}
