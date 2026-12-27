package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.doOnDetach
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
import kotlin.math.ceil

/** What a row says: its [title], over a [description] where the title isn't enough. Not [enabled], it is dimmed and can't be selected. */
class OptionLabel(val title: String, val description: String = "", val enabled: Boolean = true)

/**
 * One row of App options (docs/TEMPLATE_SPEC.md T5.8) as it is now. A row shows the newest one it is given, so after any
 * change the settings are read again and each row follows.
 */
sealed interface PanelOption {
    val label: OptionLabel
}

/** A switch: its state and what a change does. */
class OptionSwitch(override val label: OptionLabel, val checked: Boolean, val onChange: (Boolean) -> Unit) : PanelOption

/**
 * A choice from a menu, as on Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3): [labels] name the values, and
 * [onChange] gets the new index.
 */
class OptionMenu(override val label: OptionLabel, val labels: List<String>, val selected: Int, val onChange: (Int) -> Unit) : PanelOption

/** The page zoom (T5.7), now [zoom] percent; [change] zooms out (-1), resets (0) or zooms in (1). */
class OptionZoom(override val label: OptionLabel, val zoom: Int, val change: (Int) -> Unit) : PanelOption

/** A row that opens another page, with [icon] at its end: a chevron for one in the app, the open symbol for one in Shrimpl. */
class OptionLink(override val label: OptionLabel, @DrawableRes val icon: Int, val onSelect: () -> Unit) : PanelOption

/** Rows that belong together, under [heading] when they have one. */
class OptionSection(val heading: OptionHeading?, val options: List<PanelOption>)

/** A section's [title] with its decorative [icon]. */
class OptionHeading(val title: String, @DrawableRes val icon: Int)

/**
 * The rows of App options (docs/TEMPLATE_SPEC.md T5.8), which look like Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3):
 * groups of rounded items, a group's outer corners round and the inner ones small, each a title with its control at the
 * end. Built in code, like the rest of the template's UI (T3.1).
 */
internal object OptionRows {
    /** The space between a section's text and its widest control: the wrap line of docs/SHRIMPL_SPEC.md R3.3. */
    private const val TEXT_GAP_DP = 24

    /** The edit page's item shape: 20 dp outer corners, 4 dp inner ones, 3 dp between items. */
    private const val OUTER_RADIUS_DP = 20
    private const val INNER_RADIUS_DP = 4
    private const val ITEM_GAP_DP = 3

    /** Over a section without a heading, which is a card of its own. */
    private const val SECTION_GAP_DP = 8

    /** How far dimmed a row that can't be selected is, as Shrimpl's. */
    private const val DISABLED_ALPHA = 0.38f

    /** The color of the items, a tone over the sheet's or dialog's. */
    @AttrRes
    private val ITEM_COLOR = com.google.android.material.R.attr.colorSurfaceContainerHigh

    /** What a sheet or dialog holds; [refresh] shows it as it is now. */
    class Group(val view: View, val refresh: () -> Unit)

    /**
     * The sections [read] returns, one under another. They are always the same, so [Group.refresh] gives each row its
     * newest option. [onChanged] runs after a change.
     */
    fun sections(context: Context, read: () -> List<OptionSection>, onChanged: () -> Unit): Group {
        val page = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val rows = read().flatMap { section ->
            val rows = section.options.map { option ->
                when (option) {
                    is OptionSwitch -> switchRow(context, option, onChanged)
                    is OptionMenu -> menuRow(context, option, onChanged)
                    is OptionZoom -> zoomRow(context, option, onChanged)
                    is OptionLink -> linkRow(context, option)
                }
            }
            section.heading?.let { page.addView(sectionTitle(context, it)) }
            page.addView(
                ItemGroup(context).apply {
                    rows.forEach { addView(it.view) }
                    shapeItems(this)
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (section.heading == null) topMargin = dp(context, SECTION_GAP_DP)
                },
            )
            rows
        }
        return Group(page) { read().flatMap { it.options }.zip(rows).forEach { (option, row) -> row.show(option) } }
    }

    /** The heading of a section among others, as Shrimpl's sections have (docs/SHRIMPL_SPEC.md R3.3). */
    private fun sectionTitle(context: Context, heading: OptionHeading): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(context, 4), dp(context, 24), 0, dp(context, 12))
        addView(icon(context, heading.icon, androidx.appcompat.R.attr.colorPrimary), LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply { marginEnd = dp(context, 10) })
        addView(text(context, heading.title, com.google.android.material.R.attr.textAppearanceTitleMedium).apply {
            setTextColor(color(context, androidx.appcompat.R.attr.colorPrimary))
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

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

    /**
     * A column of items whose text wraps on one line, [TEXT_GAP_DP] before the widest control of the
     * group, as a section's on Shrimpl's pages (docs/SHRIMPL_SPEC.md R3.3). Measured, not fixed: a longer
     * value or a larger font moves the line.
     */
    private class ItemGroup(context: Context) : LinearLayout(context) {
        init {
            orientation = VERTICAL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val rows = children.filterIsInstance<Row>().toList()
            val widest = rows.maxOfOrNull { if (it.ownWrapLine) 0 else it.trailingWidth() } ?: 0
            rows.forEach { it.wrapBefore(widest) }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }

    /**
     * An item, as on the edit page: a title over any description, 2 dp apart, then [trailing] at the end, at least
     * 72 dp tall. With [ownWrapLine] its text wraps before its own control alone, and its control doesn't move the
     * group's line.
     */
    private class Row(context: Context, private val trailing: View, val ownWrapLine: Boolean = false) : LinearLayout(context) {
        private val title = text(context, "", com.google.android.material.R.attr.textAppearanceTitleMedium)
        private val description = text(context, "", com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)
        private val words = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(title, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(description, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 2) })
        }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 72)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 14))
            addView(words, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(trailing)
        }

        /** Shows [label], which screen readers hear in full, with its [value] when its control shows one. */
        fun show(label: OptionLabel, value: String? = null) {
            title.text = label.title
            description.text = label.description
            description.isVisible = label.description.isNotEmpty()
            isEnabled = label.enabled
            // The item keeps its color.
            children.forEach { it.alpha = if (label.enabled) 1f else DISABLED_ALPHA }
            contentDescription = listOfNotNull(label.title, value, label.description.ifEmpty { null }).joinToString(", ")
        }

        /** At most [lines] of title, for a title a site wrote. */
        fun limitTitle(lines: Int) {
            title.maxLines = lines
            title.ellipsize = TextUtils.TruncateAt.END
        }

        fun trailingWidth(): Int {
            trailing.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
            return trailing.measuredWidth
        }

        /** Wraps the text [TEXT_GAP_DP] before a control [widest] pixels wide, or before its own. */
        fun wrapBefore(widest: Int) {
            val own = trailingWidth()
            val line = if (ownWrapLine) own else widest
            val margin = line - own + dp(context, TEXT_GAP_DP)
            val params = words.layoutParams as MarginLayoutParams
            if (params.marginEnd == margin) return
            params.marginEnd = margin
            params.resolveLayoutDirection(layoutDirection)
            // Set while the group measures, where asking for a new layout would come too late.
            words.forceLayout()
            forceLayout()
        }
    }

    /** An icon that is decoration, in the theme's [tint]. */
    private fun icon(context: Context, @DrawableRes icon: Int, @AttrRes tint: Int) = ImageView(context).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(color(context, tint))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * Makes the whole [row] one control: the row is the target, and accessibility services hear one
     * [className] named by the row's description; [info] adds its state.
     */
    private fun oneControl(row: Row, className: String, onClick: () -> Unit, info: (AccessibilityNodeInfoCompat) -> Unit = {}) {
        row.isFocusable = true
        row.foreground = selectableBackground(row.context)
        row.forEachDescendant { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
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

    /** A setting's row on screen; [show] gives it the setting as it is now. */
    private class Bound(val view: Row, val show: (PanelOption) -> Unit)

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
        private val rows = ItemGroup(context)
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
            updatePadding(top = dp(context, 16))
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
        return Row(context, button).apply {
            show(OptionLabel(element.label))
            // The row is no control: its title and its X are heard on their own.
            contentDescription = null
            // The X's glyph, 12 dp inside its button, lines up with the other rows' controls.
            updatePadding(right = dp(context, 8), top = dp(context, 8), bottom = dp(context, 8))
            limitTitle(2)
            button.contentDescription = context.getString(R.string.hidden_show_again_named, element.label)
            button.setOnClickListener { onShowAgain(this) }
        }
    }

    // ----- Menus, zoom and switches -----

    /**
     * A menu row: the title over what the selected value does, then the value, at most 160 dp wide, and a
     * down arrow at the end. The whole row opens the menu, and accessibility services hear one drop-down
     * list named by the title, the value and its description. The menu marks the selected value with a
     * check, and a choice applies at once.
     */
    private fun menuRow(context: Context, first: OptionMenu, onChanged: () -> Unit): Bound {
        var option = first
        val value = text(context, "", com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_arrow_drop_down, 0)
            compoundDrawablePadding = dp(context, 8)
            maxWidth = dp(context, 160 + 8 + 24)
            TextViewCompat.setCompoundDrawableTintList(this, textColors)
        }
        val row = Row(context, value)
        val show = { now: OptionMenu ->
            option = now
            value.text = now.labels[now.selected]
            row.show(now.label, now.labels[now.selected])
        }
        show(first)
        oneControl(row, Spinner::class.java.name, {
            menu(context, value, option.labels, option.selected) { index ->
                if (index == option.selected) return@menu
                option.onChange(index)
                onChanged()
            }
        })
        return Bound(row) { show(it as OptionMenu) }
    }

    /** A row that opens another page: one button, with [OptionLink.icon] at its end. */
    private fun linkRow(context: Context, first: OptionLink): Bound {
        var option = first
        val row = Row(context, icon(context, first.icon, com.google.android.material.R.attr.colorOnSurface))
        val show = { now: OptionLink ->
            option = now
            row.show(now.label)
        }
        show(first)
        oneControl(row, Button::class.java.name, { option.onSelect() })
        return Bound(row) { show(it as OptionLink) }
    }

    /** The menu of [labels] at [anchor]'s end, the [selected] one checked; [onPick] gets the index picked. */
    private fun menu(context: Context, anchor: View, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val popup = ListPopupWindow(context)
        popup.anchorView = anchor
        popup.isModal = true
        popup.setContentWidth(menuWidth(context, labels, labels[selected]))
        popup.setDropDownGravity(Gravity.END)
        // Shrimpl's menus' shape: 16 dp corners, 8 dp above and below the items, each item's highlight
        // its own 12 dp shape inset 6 dp from the menu's sides; on surfaceContainerHigh with a shadow.
        popup.setBackgroundDrawable(
            MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, 16).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorSurfaceContainerHigh))
                setPadding(0, dp(context, 8), 0, dp(context, 8))
            },
        )
        popup.setAdapter(menuItems(context, labels, selected))
        popup.setListSelector(Color.TRANSPARENT.toDrawable())
        // A resize can rebuild the rows with the menu open (AppOptionsPanel); it goes with its row.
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

    /**
     * The zoom row: the title, then zoom out, the zoom in percent and zoom in, each a 48 dp target
     * (accessibility skill): two tonal round buttons with the percentage between them. Tapping the
     * percentage resets the zoom to 100 %; each has a tooltip and is heard by what it does, and the
     * percentage is a polite live region, so a change is heard. A button that can't change the zoom
     * further is disabled. These controls are too wide to set the wrap line of the other rows, so the row
     * has one of its own.
     */
    private fun zoomRow(context: Context, first: OptionZoom, onChanged: () -> Unit): Bound {
        var option = first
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
        val controls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(zoomOut)
            addView(reset)
            addView(zoomIn)
        }
        val row = Row(context, controls, ownWrapLine = true)
        val show = { now: OptionZoom ->
            option = now
            val percent = context.getString(R.string.option_zoom_percent, now.zoom)
            // Set only when it changes: setting a live region's text is heard.
            if (reset.text.toString() != percent) reset.text = percent
            reset.contentDescription = "${now.label.title} $percent, ${context.getString(R.string.option_zoom_reset)}"
            zoomOut.isEnabled = now.zoom > DesktopSessionController.ZOOM_LEVELS.first()
            zoomIn.isEnabled = now.zoom < DesktopSessionController.ZOOM_LEVELS.last()
            row.show(now.label)
            // The row is no control: its text and its buttons are heard on their own.
            row.contentDescription = null
        }
        show(first)
        listOf(zoomOut to -1, reset to 0, zoomIn to 1).forEach { (view, direction) ->
            view.setOnClickListener {
                option.change(direction)
                onChanged()
            }
        }
        return Bound(row) { show(it as OptionZoom) }
    }

    /**
     * A switch row: the whole row toggles, and accessibility services hear one switch named by its
     * title and description, with its state (accessibility skill).
     */
    private fun switchRow(context: Context, first: OptionSwitch, onChanged: () -> Unit): Bound {
        var option = first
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
            isChecked = first.checked
            isClickable = false
            isFocusable = false
        }
        val row = Row(context, switch)
        val show = { now: OptionSwitch ->
            option = now
            switch.isChecked = now.checked
            switch.isEnabled = now.label.enabled
            row.show(now.label)
        }
        show(first)
        oneControl(row, Switch::class.java.name, {
            option.onChange(!option.checked)
            onChanged()
            row.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
        }) { info ->
            info.isCheckable = true
            info.setChecked(if (switch.isChecked) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE)
        }
        return Bound(row) { show(it as OptionSwitch) }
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

    private fun selectableBackground(context: Context) =
        context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).use { it.getDrawable(0) }

    private fun resolve(context: Context, attr: Int): Int =
        TypedValue().also { context.theme.resolveAttribute(attr, it, true) }.resourceId

    /** The space from a menu's side to its items' text. */
    private const val MENU_ITEM_SIDE_DP = 18
}
