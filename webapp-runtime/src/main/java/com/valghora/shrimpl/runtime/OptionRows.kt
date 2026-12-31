package com.valghora.shrimpl.runtime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.adblock.HiddenElement

/**
 * The list of hidden elements (docs/TEMPLATE_SPEC.md T5.11), and the shapes of rows as Shrimpl's edit page has them
 * (docs/SHRIMPL_SPEC.md R3.3): the items of a group, and the rows of a list the user changes. Also the
 * texts and the colors the template's other views share. Built in code, like the rest of the template's UI (T3.1).
 */
object OptionRows {
    /** The space between a row's text and its control. */
    private const val TEXT_GAP_DP = 24

    /** The edit page's item shape: 20 dp outer corners, 4 dp inner ones, 3 dp between items. */
    const val OUTER_RADIUS_DP = 20
    private const val INNER_RADIUS_DP = 4
    private const val ITEM_GAP_DP = 3

    /** Between the rows of a list the user adds to, takes from or puts in order, which are each a shape of their own. */
    const val LIST_GAP_DP = 4

    /** Material's state layers (the design standard's `color.md`): how much of what is on the surface shows under a pointer, and for a press and keyboard focus. */
    private const val HOVERED_PERCENT = 8
    private const val PRESSED_PERCENT = 10

    /** The color of the items, a tone over the sheet's or dialog's. */
    @AttrRes
    private val ITEM_COLOR = com.google.android.material.R.attr.colorSurfaceContainerHigh

    /** What a sheet or dialog holds; [refresh] shows it as it is now. */
    class Group(val view: View, val refresh: () -> Unit)

    /** Rounds [row], one of a list the user adds to, takes from or puts in order: the same on all its corners, so that it stays as it is wherever it goes. */
    fun shapeRow(row: View) {
        row.background = itemShape(row.context, first = true, last = true)
        // Its ripple stays inside its rounded shape.
        row.clipToOutline = true
    }

    /** Rounds [items] as one group, with the gap between them. */
    fun shapeItems(items: List<View>) {
        items.forEachIndexed { index, item ->
            item.background = itemShape(item.context, first = index == 0, last = index == items.lastIndex)
            // The item's ripple stays inside its rounded shape.
            item.clipToOutline = true
            (item.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (index > 0) dp(item.context, ITEM_GAP_DP) else 0
        }
    }

    /** An item's background: [first] and [last] round its outer corners, as the edit page's groups do. */
    fun itemShape(context: Context, first: Boolean, last: Boolean, @AttrRes container: Int = ITEM_COLOR): MaterialShapeDrawable {
        val outer = dp(context, OUTER_RADIUS_DP).toFloat()
        val inner = dp(context, INNER_RADIUS_DP).toFloat()
        val top = if (first) outer else inner
        val bottom = if (last) outer else inner
        val shape = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(top).setTopRightCornerSize(top)
            .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
            .build()
        return MaterialShapeDrawable(shape).apply {
            fillColor = ColorStateList.valueOf(color(context, container))
        }
    }

    /** An item, as on the edit page: a title, then [trailing] at the end, at least 72 dp tall. */
    private class Row(context: Context, name: String, trailing: View) : LinearLayout(context) {
        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 72)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            // The glyph of an icon button is 12 dp inside it, so it ends as far in as the text starts.
            setPaddingRelative(dp(context, 20), dp(context, 8), dp(context, 8), dp(context, 8))
            val title = text(context, name, com.google.android.material.R.attr.textAppearanceTitleMedium).apply {
                // A site wrote it.
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(title, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, TEXT_GAP_DP) })
            addView(trailing)
        }
    }

    // ----- Hidden elements (T5.11) -----

    /**
     * A row for each element [read] returns, whose X shows it again through [showAgain]. Without any it says how to hide one, which
     * [inMenu] tells: whether the context menu has Hide element (T5.13).
     */
    fun hiddenElements(context: Context, read: () -> List<HiddenElement>, inMenu: () -> Boolean, showAgain: (HiddenElement) -> Unit): Group {
        val rows = HiddenRows(context, read(), inMenu(), showAgain)
        return Group(rows.view) { rows.show(read(), inMenu()) }
    }

    /**
     * A row for each hidden element, and the text that shows once none is left. A row goes as soon as its
     * element shows again, and keyboard focus moves to the next row's X.
     */
    private class HiddenRows(private val context: Context, first: List<HiddenElement>, inMenu: Boolean, private val showAgain: (HiddenElement) -> Unit) {
        private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        private val empty = text(context, howToHide(inMenu), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            // Where the title starts.
            updatePadding(left = dp(context, 8), right = dp(context, 8), top = dp(context, 8), bottom = dp(context, 8))
            // Heard when the last row goes and it shows.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        private fun howToHide(inMenu: Boolean) = context.getString(if (inMenu) R.string.site_hidden_empty else R.string.site_hidden_empty_not_in_menu)

        /** The elements the rows show. */
        private var shown = first

        val view: View = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(empty)
            addView(rows, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        init {
            fill()
        }

        fun show(now: List<HiddenElement>, inMenu: Boolean) {
            empty.text = howToHide(inMenu)
            if (now == shown) return
            shown = now
            fill()
        }

        private fun fill() {
            rows.removeAllViews()
            shown.forEach { element -> rows.addView(hiddenRow(context, element) { showAgain(it, element) }) }
            rows.children.forEach(::shapeRow)
            separate()
            empty.isVisible = shown.isEmpty()
        }

        private fun separate() = rows.children.forEachIndexed { index, row ->
            row.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = if (index > 0) dp(context, LIST_GAP_DP) else 0 }
        }

        private fun showAgain(row: View, element: HiddenElement) {
            val index = rows.indexOfChild(row)
            val focused = row.hasFocus()
            shown = shown - element
            rows.removeView(row)
            separate()
            if (focused) rows.getChildAt(minOf(index, rows.childCount - 1))?.requestFocus()
            empty.isVisible = shown.isEmpty()
            showAgain(element)
        }
    }

    /**
     * One hidden element: its label and an X that shows it again, a 48 dp icon button with the tooltip
     * "Show again", which names the element for a screen reader (accessibility skill).
     */
    private fun hiddenRow(context: Context, element: HiddenElement, onShowAgain: (View) -> Unit): View {
        val button = MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(R.drawable.site_ic_close)
            tooltipText = context.getString(R.string.site_hidden_show_again)
        }
        return Row(context, element.label, button).apply {
            button.contentDescription = context.getString(R.string.site_hidden_show_again_named, element.label)
            button.setOnClickListener { onShowAgain(this) }
        }
    }

    // ----- Shared parts -----

    /**
     * A text in the theme's [appearance] (an attribute), in the color of Shrimpl's titles, or the variant one when
     * [secondary]. An appearance's own color is grayer for some sizes.
     */
    fun text(context: Context, value: String, @AttrRes appearance: Int, secondary: Boolean = false): TextView = TextView(context).apply {
        text = value
        setTextAppearance(resolve(context, appearance))
        val on = if (secondary) com.google.android.material.R.attr.colorOnSurfaceVariant else com.google.android.material.R.attr.colorOnSurface
        setTextColor(color(context, on))
    }

    /** The theme's color for [attribute]. */
    fun color(context: Context, @AttrRes attribute: Int): Int = MaterialColors.getColor(context, attribute, 0)

    /** Whether [context] has a light theme. */
    fun isLight(context: Context): Boolean = MaterialColors.isColorLight(color(context, com.google.android.material.R.attr.colorSurface))

    /** [value] dp in pixels. */
    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    /**
     * What shows under a pointer, a press and keyboard focus on a control, in the [shape] that gets a color: the design standard's state layers over
     * any [fill], and the ripple of a press.
     *
     * Invariant: the layers are drawn here, as a ripple shows its color at a fifth of its strength under a pointer (`WebAppHighlightTest`). Under
     * one it adds that fifth to a press too, which [PRESSED_PERCENT] then comes to.
     */
    fun selectableBackground(context: Context, fill: Drawable? = null, shape: (Int) -> Drawable = ::ColorDrawable): Drawable {
        val on = color(context, com.google.android.material.R.attr.colorOnSurface)
        fun layer(percent: Int) = ColorUtils.setAlphaComponent(on, percent * 255 / 100)
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(layer(HOVERED_PERCENT)))
            addState(intArrayOf(android.R.attr.state_focused), shape(layer(PRESSED_PERCENT)))
            addState(intArrayOf(android.R.attr.state_hovered), shape(layer(HOVERED_PERCENT)))
        }
        val ripple = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()), intArrayOf(layer(PRESSED_PERCENT), Color.TRANSPARENT))
        return RippleDrawable(ripple, LayerDrawable(listOfNotNull(fill, states).toTypedArray()), shape(Color.WHITE))
    }

    private fun resolve(context: Context, attr: Int): Int =
        TypedValue().also { context.theme.resolveAttribute(attr, it, true) }.resourceId
}
