package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.doOnDetach
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.adblock.HiddenElement

/** One setting of App options (docs/TEMPLATE_SPEC.md T5.8). Descriptions are the edit page's (docs/SHRIMPL_SPEC.md R1.6). */
sealed interface PanelOption

/** A switch: its fixed [title] and [description], which says what it does when on, its state, and what a change does. */
class OptionSwitch(val title: String, val description: String, val checked: Boolean, val onChange: (Boolean) -> Unit) : PanelOption

/**
 * A choice from a menu, as on Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3): [labels] name the values,
 * [descriptions] say what each does, and [onChange] gets the new index.
 */
class OptionMenu(
    val title: String,
    val labels: List<String>,
    val descriptions: List<String>,
    val selected: Int,
    val onChange: (Int) -> Unit,
) : PanelOption

/**
 * The page zoom (T5.7): zoom out, the zoom in percent, which resets it, and zoom in. [zoom] is the zoom
 * now; [change] zooms out (-1), resets (0) or zooms in (1), and returns the new zoom.
 */
class OptionZoom(val title: String, val description: String, val zoom: Int, val change: (Int) -> Int) : PanelOption

/** What Hide element hid (T5.11), oldest first: a row each, whose X shows it again through [showAgain]. */
class OptionHiddenElements(val list: List<HiddenElement>, val showAgain: (HiddenElement) -> Unit) : PanelOption

/**
 * The rows of App options (docs/TEMPLATE_SPEC.md T5.8), which look like Shrimpl's edit page
 * (docs/SHRIMPL_SPEC.md R3.3): one group of rounded items, the group's outer corners round and the inner
 * ones small, each a title over its description with its control at the end. Built in code, like the rest
 * of the template's UI (T3.1).
 */
internal object OptionRows {
    /**
     * The space between a row's text and its control, as in Shrimpl's settings (the wrap line of
     * docs/SHRIMPL_SPEC.md R3.3), so text wraps well clear of the control.
     */
    private const val TEXT_GAP_DP = 24

    /** The edit page's item shape: 20 dp outer corners, 4 dp inner ones, 3 dp between items. */
    private const val OUTER_RADIUS_DP = 20
    private const val INNER_RADIUS_DP = 4
    private const val ITEM_GAP_DP = 3

    /** [options] as one group of items in [itemColor], or a line saying there are none. [onHiddenChanged] runs after an element shows again. */
    fun group(context: Context, options: List<PanelOption>, @AttrRes itemColor: Int, onHiddenChanged: () -> Unit): View {
        val group = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        options.forEach { option ->
            when (option) {
                is OptionSwitch -> group.addView(switchRow(context, option))
                is OptionMenu -> group.addView(menuRow(context, option))
                is OptionZoom -> group.addView(zoomRow(context, option))
                is OptionHiddenElements -> hiddenRows(context, group, option, itemColor, onHiddenChanged)
            }
        }
        if (options.isEmpty()) group.addView(note(context, R.string.option_section_empty))
        shapeItems(group, itemColor)
        return group
    }

    /** A line of text in place of a group's items. */
    private fun note(context: Context, @StringRes words: Int): TextView =
        text(context, context.getString(words), com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            updatePadding(left = dp(context, 4), right = dp(context, 4), top = dp(context, 4), bottom = dp(context, 4))
            tag = NOT_AN_ITEM
        }

    /** Rounds [group]'s items as one group, with the gap between them. */
    fun shapeItems(group: ViewGroup, @AttrRes itemColor: Int) {
        val items = group.children.filter { it.tag != NOT_AN_ITEM }.toList()
        items.forEachIndexed { index, item ->
            item.background = itemShape(group.context, itemColor, first = index == 0, last = index == items.lastIndex)
            // The item's ripple stays inside its rounded shape.
            item.clipToOutline = true
            (item.layoutParams as ViewGroup.MarginLayoutParams).topMargin = if (index > 0) dp(group.context, ITEM_GAP_DP) else 0
        }
    }

    /** An item's background: [first] and [last] round its outer corners, as the edit page's groups do. */
    private fun itemShape(context: Context, colorAttr: Int, first: Boolean, last: Boolean): MaterialShapeDrawable {
        val outer = dp(context, OUTER_RADIUS_DP).toFloat()
        val inner = dp(context, INNER_RADIUS_DP).toFloat()
        val top = if (first) outer else inner
        val bottom = if (last) outer else inner
        val shape = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(top).setTopRightCornerSize(top)
            .setBottomLeftCornerSize(bottom).setBottomRightCornerSize(bottom)
            .build()
        return MaterialShapeDrawable(shape).apply {
            fillColor = ColorStateList.valueOf(MaterialColors.getColor(context, colorAttr, 0))
        }
    }

    /**
     * An item's row, as on the edit page: [title] over [detail], then [trailing] at the end, at least
     * 72 dp tall. The text wraps [TEXT_GAP_DP] before the control. [leading] comes before the text.
     */
    private fun row(context: Context, title: String, detail: TextView?, trailing: View?, leading: View? = null): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 72)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            updatePadding(left = dp(context, 20), right = dp(context, 20), top = dp(context, 14), bottom = dp(context, 14))
            leading?.let { addView(it, LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply { marginEnd = dp(context, 16) }) }
            val words = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(context, title, com.google.android.material.R.attr.textAppearanceTitleMedium))
                detail?.let(::addView)
            }
            addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (trailing != null) marginEnd = dp(context, TEXT_GAP_DP) })
            trailing?.let(::addView)
        }

    private fun detailText(context: Context, value: String): TextView =
        text(context, value, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)

    /**
     * Makes the whole [row] one control: the row is the target, and accessibility services hear one
     * [className] named by the row's description; [info] adds its state.
     */
    private fun oneControl(row: View, className: String, onClick: () -> Unit, info: (AccessibilityNodeInfoCompat) -> Unit = {}) {
        row.isFocusable = true
        row.isClickable = true
        row.foreground = selectableBackground(row.context)
        (row as ViewGroup).forEachDescendant { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        row.setOnClickListener { onClick() }
        ViewCompat.setAccessibilityDelegate(row, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, node: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, node)
                node.className = className
                info(node)
            }
        })
    }

    private fun ViewGroup.forEachDescendant(action: (View) -> Unit) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            action(child)
            if (child is ViewGroup) child.forEachDescendant(action)
        }
    }

    // ----- Categories -----

    /** A category's row in the list: [select] shows its new state, [summarize] its new summary. */
    class CategoryRow(val view: View, val select: (Boolean) -> Unit, val summarize: (String) -> Unit)

    /**
     * A category: its decorative icon, title and summary, the whole row one button heard with both. With a
     * [chevron] it opens a page of its own; without, it sits beside its settings, and selecting it is
     * heard and shown by more than color, with a bold title.
     */
    fun categoryRow(context: Context, category: OptionCategory, chevron: Boolean, @AttrRes itemColor: Int, onClick: () -> Unit): CategoryRow {
        val icon = ImageView(context).apply { setImageResource(category.icon) }
        val summary = detailText(context, category.summary)
        val trailing = if (chevron) ImageView(context).apply { setImageResource(R.drawable.ic_chevron_right) } else null
        val row = row(context, category.title, summary, trailing, leading = icon)
        val title = (summary.parent as ViewGroup).getChildAt(0) as TextView
        val regular = title.typeface
        oneControl(row, android.widget.Button::class.java.name, onClick)
        val summarize = { value: String ->
            summary.text = value
            row.contentDescription = "${category.title}, $value"
        }
        summarize(category.summary)
        val select = { selected: Boolean ->
            row.isSelected = selected
            title.typeface = if (selected) Typeface.create(regular, Typeface.BOLD) else regular
            val on = com.google.android.material.R.attr.colorOnPrimaryContainer
            title.setTextColor(color(context, if (selected) on else com.google.android.material.R.attr.colorOnSurface))
            summary.setTextColor(color(context, if (selected) on else com.google.android.material.R.attr.colorOnSurfaceVariant))
            icon.imageTintList = ColorStateList.valueOf(color(context, if (selected) on else androidx.appcompat.R.attr.colorPrimary))
            (row.background as? MaterialShapeDrawable)?.fillColor =
                ColorStateList.valueOf(color(context, if (selected) com.google.android.material.R.attr.colorPrimaryContainer else itemColor))
        }
        return CategoryRow(row, select, summarize)
    }

    // ----- Hidden elements (T5.11) -----

    /**
     * Adds a row for each hidden element to [group], and the text that shows once none is left. A row goes
     * as soon as its element shows again, and keyboard focus moves to the next row's X.
     */
    private fun hiddenRows(context: Context, group: LinearLayout, option: OptionHiddenElements, @AttrRes itemColor: Int, onChanged: () -> Unit) {
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = NOT_AN_ITEM
        }
        val empty = note(context, R.string.hidden_empty).apply {
            isVisible = option.list.isEmpty()
            // Heard when the last row goes and it shows.
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        option.list.forEach { element ->
            rows.addView(hiddenRow(context, element) { row ->
                val index = rows.indexOfChild(row)
                val focused = row.hasFocus()
                rows.removeView(row)
                shapeItems(rows, itemColor)
                if (focused) rows.getChildAt(minOf(index, rows.childCount - 1))?.requestFocus()
                option.showAgain(element)
                empty.isVisible = rows.isEmpty()
                onChanged()
            })
        }
        shapeItems(rows, itemColor)
        group.addView(empty)
        group.addView(rows, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /**
     * One hidden element: its label and an X that shows it again, a 48 dp icon button with the tooltip
     * "Show again", which names the element for a screen reader (accessibility skill).
     */
    private fun hiddenRow(context: Context, element: HiddenElement, onShowAgain: (View) -> Unit): View {
        val button = iconButton(context, R.drawable.ic_close, R.string.hidden_show_again)
        val row = row(context, element.label, null, button).apply {
            // The X's glyph, 12 dp inside its button, lines up with the other rows' controls.
            updatePadding(right = dp(context, 8), top = dp(context, 8), bottom = dp(context, 8))
            ((getChildAt(0) as ViewGroup).getChildAt(0) as TextView).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
        }
        button.contentDescription = context.getString(R.string.hidden_show_again_named, element.label)
        button.setOnClickListener { onShowAgain(row) }
        return row
    }

    // ----- Menus, zoom and switches -----

    /**
     * A menu row: the title over what the selected value does, then the value and a down arrow at the
     * end. The whole row opens the menu, and accessibility services hear one drop-down list named by the
     * title, the value and its description. The menu marks the selected value with a check, and a choice
     * applies at once.
     */
    private fun menuRow(context: Context, option: OptionMenu): View {
        var selected = option.selected
        val value = text(context, option.labels[selected], com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_arrow_drop_down, 0)
            compoundDrawablePadding = dp(context, 8)
            TextViewCompat.setCompoundDrawableTintList(this, textColors)
        }
        val detail = detailText(context, option.descriptions[selected])
        return row(context, option.title, detail, value).apply {
            val describe = {
                detail.text = option.descriptions[selected]
                contentDescription = "${option.title}, ${option.labels[selected]}, ${option.descriptions[selected]}"
            }
            describe()
            oneControl(this, android.widget.Spinner::class.java.name, {
                menu(context, value, option.labels, selected) { index ->
                    if (index == selected) return@menu
                    selected = index
                    value.text = option.labels[index]
                    describe()
                    option.onChange(index)
                }
            })
        }
    }

    /** The menu of [labels] at [anchor]'s end, the [selected] one checked; [onPick] gets the index picked. */
    private fun menu(context: Context, anchor: View, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val popup = ListPopupWindow(context)
        popup.anchorView = anchor
        popup.isModal = true
        popup.setContentWidth(dp(context, 200))
        popup.setDropDownGravity(Gravity.END)
        // Shrimpl's menus' shape: 16 dp corners, 8 dp above and below the items, each item's highlight
        // its own 12 dp shape inset 6 dp from the menu's sides; on surfaceContainerHighest, above the rows.
        popup.setBackgroundDrawable(
            MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, 16).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0))
                setPadding(0, dp(context, 8), 0, dp(context, 8))
            },
        )
        popup.setListSelector(Color.TRANSPARENT.toDrawable())
        popup.setAdapter(object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    minHeight = dp(context, 48)
                    // The background first: setting it resets the padding to the highlight's 6 dp inset.
                    background = menuItemHighlight(context)
                    setPaddingRelative(dp(context, 18), 0, dp(context, 18), 0)
                    setTextAppearance(resolve(context, com.google.android.material.R.attr.textAppearanceBodyLarge))
                    setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
                    val check = if (position == selected) R.drawable.ic_check else 0
                    setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, check, 0)
                    TextViewCompat.setCompoundDrawableTintList(
                        this,
                        ColorStateList.valueOf(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)),
                    )
                    isSelected = position == selected
                }
        })
        // A resize can rebuild the rows with the menu open (AppOptionsPanel); it goes with its row.
        anchor.doOnDetach { popup.dismiss() }
        popup.setOnItemClickListener { _, _, position, _ ->
            popup.dismiss()
            onPick(position)
        }
        popup.show()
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

    /**
     * The zoom row: the title, then zoom out, the zoom in percent and zoom in, each a 48 dp target
     * (accessibility skill): two tonal round buttons with the percentage between them. Tapping the
     * percentage resets the zoom to 100 %; each has a tooltip and is heard by what it does, and the
     * percentage is a polite live region, so a change is heard. A button that can't change the zoom
     * further is disabled.
     */
    private fun zoomRow(context: Context, option: OptionZoom): View {
        fun button(icon: Int, label: String) =
            MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonFilledTonalStyle).apply {
                setIconResource(icon)
                contentDescription = label
                tooltipText = label
            }
        val zoomOut = button(R.drawable.ic_zoom_out, context.getString(R.string.shortcut_zoom_out))
        val zoomIn = button(R.drawable.ic_zoom_in, context.getString(R.string.shortcut_zoom_in))
        val reset = text(context, "", com.google.android.material.R.attr.textAppearanceTitleMedium).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            minWidth = dp(context, 64)
            minHeight = dp(context, 48)
            isClickable = true
            isFocusable = true
            background = selectableBackground(context)
            tooltipText = context.getString(R.string.option_zoom_reset)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            })
        }
        val show = { zoom: Int ->
            val percent = context.getString(R.string.option_zoom_percent, zoom)
            reset.text = percent
            reset.contentDescription = "${option.title} $percent, ${context.getString(R.string.option_zoom_reset)}"
            zoomOut.isEnabled = zoom > DesktopSessionController.ZOOM_LEVELS.first()
            zoomIn.isEnabled = zoom < DesktopSessionController.ZOOM_LEVELS.last()
        }
        show(option.zoom)
        zoomOut.setOnClickListener { show(option.change(-1)) }
        reset.setOnClickListener { show(option.change(0)) }
        zoomIn.setOnClickListener { show(option.change(1)) }
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(zoomOut)
            addView(reset)
            addView(zoomIn)
        }
        return row(context, option.title, detailText(context, option.description), controls)
    }

    /**
     * A switch row: the whole row toggles, and accessibility services hear one switch named by its
     * title and description, with its state (accessibility skill).
     */
    private fun switchRow(context: Context, option: OptionSwitch): View {
        val switch = MaterialSwitch(context).apply {
            // Shrimpl's switches: a check when on and a cross when off, the check in the primary color.
            setThumbIconDrawable(
                StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_checked), AppCompatResources.getDrawable(context, R.drawable.ic_check))
                    addState(intArrayOf(), AppCompatResources.getDrawable(context, R.drawable.ic_close))
                },
            )
            thumbIconSize = dp(context, 16)
            thumbIconTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(
                    MaterialColors.getColor(context, androidx.appcompat.R.attr.colorPrimary, 0),
                    MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, 0),
                ),
            )
            isChecked = option.checked
            isClickable = false
            isFocusable = false
        }
        return row(context, option.title, detailText(context, option.description), switch).apply {
            contentDescription = "${option.title}, ${option.description}"
            oneControl(this, android.widget.Switch::class.java.name, {
                switch.isChecked = !switch.isChecked
                option.onChange(switch.isChecked)
                sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED)
            }) { info ->
                info.isCheckable = true
                info.setChecked(
                    if (switch.isChecked) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE,
                )
            }
        }
    }

    // ----- Shared parts -----

    /** An icon-only button: a 48 dp target whose [label] is its tooltip and what screen readers hear. */
    fun iconButton(context: Context, @DrawableRes icon: Int, label: Int): MaterialButton =
        MaterialButton(context, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
            setIconResource(icon)
            contentDescription = context.getString(label)
            tooltipText = contentDescription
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

    /** [value] dp in pixels. */
    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    private fun selectableBackground(context: Context) =
        context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).use { it.getDrawable(0) }

    private fun resolve(context: Context, attr: Int): Int =
        TypedValue().also { context.theme.resolveAttribute(attr, it, true) }.resourceId

    /** Marks a group's child that isn't an item, so it gets no item's shape. */
    private const val NOT_AN_ITEM = "not-an-item"
}
