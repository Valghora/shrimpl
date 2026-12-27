package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.children
import androidx.core.view.doOnDetach
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.adblock.HiddenElement
import kotlin.math.ceil

/**
 * The list of hidden elements (docs/TEMPLATE_SPEC.md T5.11), which looks like a group of Shrimpl's edit page
 * (docs/SHRIMPL_SPEC.md R3.3): rounded items, the group's outer corners round and the inner ones small. Also the menu, the
 * texts and the colors the template's other views share. Built in code, like the rest of the template's UI (T3.1).
 */
internal object OptionRows {
    /** The space between a row's text and its control. */
    private const val TEXT_GAP_DP = 24

    /** The edit page's item shape: 20 dp outer corners, 4 dp inner ones, 3 dp between items. */
    private const val OUTER_RADIUS_DP = 20
    private const val INNER_RADIUS_DP = 4
    private const val ITEM_GAP_DP = 3

    /** The color of the items, a tone over the sheet's or dialog's. */
    @AttrRes
    private val ITEM_COLOR = com.google.android.material.R.attr.colorSurfaceContainerHigh

    /** What a sheet or dialog holds; [refresh] shows it as it is now. */
    class Group(val view: View, val refresh: () -> Unit)

    /** Rounds [group]'s items as one group, with the gap between them. */
    private fun shapeItems(group: ViewGroup) {
        val items = group.children.toList()
        items.forEachIndexed { index, item ->
            item.background = itemShape(group.context, first = index == 0, last = index == items.lastIndex)
            // The item's ripple stays inside its rounded shape.
            item.clipToOutline = true
            (item.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (index > 0) dp(group.context, ITEM_GAP_DP) else 0
        }
    }

    /** An item's background: [first] and [last] round its outer corners, as the edit page's groups do. */
    private fun itemShape(context: Context, first: Boolean, last: Boolean): MaterialShapeDrawable {
        val outer = dp(context, OUTER_RADIUS_DP).toFloat()
        val inner = dp(context, INNER_RADIUS_DP).toFloat()
        val top = if (first) outer else inner
        val bottom = if (last) outer else inner
        val shape = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(top).setTopRightCornerSize(top)
            .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
            .build()
        return MaterialShapeDrawable(shape).apply {
            fillColor = ColorStateList.valueOf(color(context, ITEM_COLOR))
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

    /** A row for each element [read] returns, whose X shows it again through [showAgain]. */
    fun hiddenElements(context: Context, read: () -> List<HiddenElement>, showAgain: (HiddenElement) -> Unit): Group {
        val rows = HiddenRows(context, read(), showAgain)
        return Group(rows.view) { rows.show(read()) }
    }

    /**
     * A row for each hidden element, and the text that shows once none is left. A row goes as soon as its
     * element shows again, and keyboard focus moves to the next row's X.
     */
    private class HiddenRows(private val context: Context, first: List<HiddenElement>, private val showAgain: (HiddenElement) -> Unit) {
        private val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        private val empty = text(context, context.getString(R.string.hidden_empty), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            // Where the title starts.
            updatePadding(left = dp(context, 8), right = dp(context, 8), top = dp(context, 8), bottom = dp(context, 8))
            // Heard when the last row goes and it shows.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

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

        fun show(now: List<HiddenElement>) {
            if (now == shown) return
            shown = now
            fill()
        }

        private fun fill() {
            rows.removeAllViews()
            shown.forEach { element -> rows.addView(hiddenRow(context, element) { showAgain(it, element) }) }
            shapeItems(rows)
            empty.isVisible = shown.isEmpty()
        }

        private fun showAgain(row: View, element: HiddenElement) {
            val index = rows.indexOfChild(row)
            val focused = row.hasFocus()
            shown = shown - element
            rows.removeView(row)
            shapeItems(rows)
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
            setIconResource(R.drawable.ic_close)
            tooltipText = context.getString(R.string.hidden_show_again)
        }
        return Row(context, element.label, button).apply {
            button.contentDescription = context.getString(R.string.hidden_show_again_named, element.label)
            button.setOnClickListener { onShowAgain(this) }
        }
    }

    // ----- Menus -----

    /** The menu of [labels] over [anchor], at its start, or under it without the room, the [selected] one checked; [onPick] gets the index picked. */
    fun menu(context: Context, anchor: View, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val popup = ListPopupWindow(context)
        popup.anchorView = anchor
        popup.isModal = true
        popup.setContentWidth(menuWidth(context, labels, labels[selected]))
        popup.setDropDownGravity(Gravity.START)
        // Shrimpl's menus' shape: 16 dp corners, 8 dp above and below the items, each item's highlight
        // its own 12 dp shape inset 6 dp from the menu's sides; on surfaceContainerHigh with a shadow.
        popup.setBackgroundDrawable(
            MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, 16).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorSurfaceContainerHigh))
                setPadding(0, dp(context, 8), 0, dp(context, 8))
            },
        )
        val items = menuItems(context, labels, selected)
        popup.setAdapter(items)
        val height = heightOf(context, items) + 2 * dp(context, 8)
        val top = IntArray(2).also(anchor::getLocationOnScreen)[1]
        if (top >= height) popup.verticalOffset = -anchor.height - height
        popup.setListSelector(Color.TRANSPARENT.toDrawable())
        // A resize can rebuild the tiles with the menu open (AppOptionsPanel); it goes with its tile.
        anchor.doOnDetach { popup.dismiss() }
        popup.setOnItemClickListener { _, _, position, _ ->
            popup.dismiss()
            onPick(position)
        }
        popup.show()
        // ListPopupWindow has no elevation to set; this is the view its popup raises.
        (popup.listView?.parent as? View)?.elevation = dp(context, 8).toFloat()
    }

    /** The menu's items: 48 dp tall, the [selected] one checked. */
    private fun menuItems(context: Context, labels: List<String>, selected: Int) =
        object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    minHeight = dp(context, 48)
                    // The background first: setting it resets the padding to the highlight's 6 dp inset.
                    background = menuItemHighlight(context)
                    setPaddingRelative(dp(context, MENU_ITEM_SIDE_DP), 0, dp(context, MENU_ITEM_SIDE_DP), 0)
                    setTextAppearance(resolve(context, com.google.android.material.R.attr.textAppearanceLabelLarge))
                    setTextColor(color(context, com.google.android.material.R.attr.colorOnSurface))
                    val check = if (position == selected) R.drawable.ic_check else 0
                    setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, check, 0)
                    TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnSurfaceVariant)))
                    isSelected = position == selected
                }
        }

    /** How tall all of [items] are together. */
    private fun heightOf(context: Context, items: ArrayAdapter<String>): Int {
        val list = FrameLayout(context)
        return (0 until items.count).sumOf { index ->
            items.getView(index, null, list).run {
                measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                measuredHeight
            }
        }
    }

    /** As wide as the longest of [labels] needs, the [checked] one with its check, within Material's 112 to 280 dp. */
    private fun menuWidth(context: Context, labels: List<String>, checked: String): Int {
        val paint = text(context, "", com.google.android.material.R.attr.textAppearanceLabelLarge).paint
        val widest = labels.maxOf { ceil(paint.measureText(it)).toInt() + if (it == checked) dp(context, 24 + 12) else 0 }
        return (widest + 2 * dp(context, MENU_ITEM_SIDE_DP)).coerceIn(dp(context, 112), dp(context, 280))
    }

    /** A menu item's press, hover and focus highlight: a 12 dp shape, inset 6 dp from the menu's sides. */
    private fun menuItemHighlight(context: Context): Drawable {
        val shape = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, 12).toFloat()).build()).apply {
            fillColor = ColorStateList.valueOf(Color.WHITE)
        }
        val inset = dp(context, 6)
        val highlight = ColorStateList.valueOf(MaterialColors.getColor(context, androidx.appcompat.R.attr.colorControlHighlight, 0))
        return RippleDrawable(highlight, null, InsetDrawable(shape, inset, 0, inset, 0))
    }

    // ----- Shared parts -----

    /**
     * Gives a text [button] on a colored card the card's [color] for it, and what shows under a pointer,
     * a press and keyboard focus with it: the theme's primary, Material's color for those, hardly shows there.
     */
    fun colorButton(button: MaterialButton, @ColorInt color: Int) {
        button.setTextColor(color)
        val usual = button.rippleColor ?: return
        val states = arrayOf(
            intArrayOf(android.R.attr.state_pressed),
            intArrayOf(android.R.attr.state_focused),
            intArrayOf(android.R.attr.state_hovered),
            intArrayOf(),
        )
        button.rippleColor = ColorStateList(states, IntArray(states.size) { ColorUtils.setAlphaComponent(color, Color.alpha(usual.getColorForState(states[it], color))) })
    }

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

    /** What shows under a pointer, a press and keyboard focus on a control. */
    fun selectableBackground(context: Context) =
        context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).use { it.getDrawable(0) }

    private fun resolve(context: Context, attr: Int): Int =
        TypedValue().also { context.theme.resolveAttribute(attr, it, true) }.resourceId

    /** The space from a menu's side to its items' text. */
    private const val MENU_ITEM_SIDE_DP = 18
}
