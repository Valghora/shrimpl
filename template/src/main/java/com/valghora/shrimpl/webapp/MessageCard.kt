package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.graphics.toColorInt
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel

/**
 * What a [AppMessage] is about, which sets its icon and colors: Shrimpl's Success and Error, or the theme's
 * (docs/UI_TEXT.md).
 */
enum class MessageTone(@param:DrawableRes val icon: Int) {
    SUCCESS(R.drawable.ic_check_circle),
    ERROR(R.drawable.ic_error),
    INFO(R.drawable.ic_info),
}

/**
 * A short message (docs/TEMPLATE_SPEC.md T3.5): [text], and a button labeled [action], if any, which runs
 * [onAction]. It goes by itself after a while, unless it [stays] until its button is selected.
 */
class AppMessage(
    val text: String,
    val tone: MessageTone,
    @param:StringRes val action: Int? = null,
    val stays: Boolean = false,
    val onAction: () -> Unit = {},
)

/**
 * Where messages show (docs/TEMPLATE_SPEC.md T3.5): [view] holds one at a time, in place of any before it, and takes
 * no room without one. A card is as wide as [view] may be, or at most [maxWidthDp], with the shape of Shrimpl's
 * notices (docs/SHRIMPL_SPEC.md R1.5). [onChange] gets the message as it comes, and null as it goes.
 */
class MessageHost(private val context: Context, private val maxWidthDp: Int? = null, private val onChange: (AppMessage?) -> Unit = {}) {
    val view: FrameLayout = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtMost(maxWidthDp?.let { OptionRows.dp(context, it) } ?: Int.MAX_VALUE)
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.getMode(widthMeasureSpec)), heightMeasureSpec)
        }
    }.apply {
        isVisible = false
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private val leave = Runnable(::dismiss)

    /** Shows [message], which screen readers hear. */
    fun show(message: AppMessage) {
        view.removeCallbacks(leave)
        view.removeAllViews()
        val words = OptionRows.text(context, "", com.google.android.material.R.attr.textAppearanceBodyMedium)
        view.addView(card(message, words))
        view.isVisible = true
        // A screen reader hears a change in a live region, not what one comes with, so the text comes last.
        words.text = message.text
        if (!message.stays) view.postDelayed(leave, time(message))
        onChange(message)
    }

    fun dismiss() {
        view.removeCallbacks(leave)
        view.removeAllViews()
        view.isVisible = false
        onChange(null)
    }

    /** How long [message] shows, or longer where the user asked Android for more time to read or act. */
    private fun time(message: AppMessage): Long {
        val content = AccessibilityManager.FLAG_CONTENT_TEXT or if (message.action != null) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
        val usual = if (message.action != null) WITH_ACTION_MS else TEXT_MS
        return context.getSystemService(AccessibilityManager::class.java).getRecommendedTimeoutMillis(usual, content).toLong()
    }

    /** The card of [message], with [words] for its text. */
    private fun card(message: AppMessage, words: TextView) = LinearLayout(context).apply {
        fun dp(value: Int) = OptionRows.dp(context, value)
        val (container, content) = colors(message.tone)
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(HEIGHT_DP)
        setPaddingRelative(dp(16), dp(4), dp(if (message.action == null) 16 else 4), dp(4))
        background = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(CORNER_DP).toFloat()).build()).apply {
            fillColor = ColorStateList.valueOf(container)
        }
        // Takes the clicks its button doesn't, which would otherwise reach the page under it.
        isClickable = true
        isFocusable = false
        addView(
            ImageView(context).apply {
                setImageResource(message.tone.icon)
                imageTintList = ColorStateList.valueOf(content)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(12) },
        )
        addView(
            words.apply { setTextColor(content) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        message.action?.let { label ->
            addView(MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(label)
                OptionRows.colorButton(this, content)
                setOnClickListener {
                    dismiss()
                    message.onAction()
                }
            })
        }
    }

    /** A message's background and what is on it. Success and Error are the same in light and dark themes. */
    private fun colors(tone: MessageTone): Pair<Int, Int> = when (tone) {
        MessageTone.SUCCESS -> SUCCESS_CONTAINER.toColorInt() to SUCCESS_CONTENT.toColorInt()
        MessageTone.ERROR -> ERROR_CONTAINER.toColorInt() to ERROR_CONTENT.toColorInt()
        MessageTone.INFO -> OptionRows.color(context, com.google.android.material.R.attr.colorSecondaryContainer) to
            OptionRows.color(context, com.google.android.material.R.attr.colorOnSecondaryContainer)
    }

    companion object {
        /** The space between a message over the page and the window's edges. */
        const val MARGIN_DP = 16

        /** The widest a message over the page is; a longer line is slow to read across. */
        const val MAX_WIDTH_DP = 600
        private const val HEIGHT_DP = 56
        private const val CORNER_DP = 28
        private const val TEXT_MS = 4_000
        private const val WITH_ACTION_MS = 10_000
        private const val SUCCESS_CONTAINER = "#D4F5DC"
        private const val SUCCESS_CONTENT = "#0F5223"
        private const val ERROR_CONTAINER = "#FFDAD6"
        private const val ERROR_CONTENT = "#8C1D18"
    }
}
