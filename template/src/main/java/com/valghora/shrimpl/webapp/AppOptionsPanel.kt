package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.core.widget.TextViewCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.DesktopSessionController

/** One row of the App options panel (T5.8). */
sealed interface PanelOption

/** A switch: its fixed [title], which says what it does without a description, its state, and what a change does. */
class OptionSwitch(val title: String, val checked: Boolean, val onChange: (Boolean) -> Unit) : PanelOption

/** A row that opens a page of its own: its [title] and what selecting it does. */
class OptionLink(val title: String, val onClick: () -> Unit) : PanelOption

/**
 * A choice from a menu, as on Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3) but without a description
 * of the selected value: [labels] name the values, and [onChange] gets the new index.
 */
class OptionMenu(
    val title: String,
    val labels: List<String>,
    val selected: Int,
    val onChange: (Int) -> Unit,
) : PanelOption

/**
 * The page zoom (T5.7): zoom out, the zoom in percent, which resets it, and zoom in. [zoom] is the zoom
 * now; [change] zooms out (-1), resets (0) or zooms in (1), and returns the new zoom.
 */
class OptionZoom(val title: String, val zoom: Int, val change: (Int) -> Int) : PanelOption

/**
 * A group of the panel's rows under its [title], as Shrimpl's edit page groups its items, with the
 * decorative [icon] (a drawable resource) before the title.
 */
class OptionSection(val title: String, @DrawableRes val icon: Int, val options: List<PanelOption>)

/**
 * The App options panel (docs/TEMPLATE_SPEC.md T5.8): the app's own options, which apply at once,
 * and Done. A bottom sheet in a compact window, a dialog in a wider one (the window
 * size class, never the device type). Built in code, like the rest of the template's UI (T3.1). It
 * takes the device's light or dark theme, not the app's Dark mode (T6.21), which is the site's.
 *
 * It looks like Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3): each section's heading, then its rows
 * as one group of rounded items, the group's outer corners round and the inner ones small; each row a
 * title and its control at the end.
 */
object AppOptionsPanel {
    /** Below this width the panel is a bottom sheet, Material's compact window class. */
    private const val SHEET_BELOW_DP = 600

    /**
     * The space between a row's text and its control, as in Shrimpl's settings (the wrap line of
     * docs/SHRIMPL_SPEC.md R3.3), so a label wraps well clear of the control.
     */
    private const val TEXT_GAP_DP = 24

    /** The edit page's item shape: 20 dp outer corners, 4 dp inner ones, 3 dp between items. */
    private const val OUTER_RADIUS_DP = 20
    private const val INNER_RADIUS_DP = 4
    private const val ITEM_GAP_DP = 3

    /** Shows the panel with [sections] over [activity]. Returns it, to dismiss later. */
    fun show(activity: Context, sections: List<OptionSection>): Dialog {
        // The activity's theme is the device's light or dark one (T5.8): Dark mode changes only the site.
        val context = activity
        val compact = context.resources.configuration.screenWidthDp < SHEET_BELOW_DP
        return if (compact) sheet(context, sections) else dialog(context, sections)
    }

    private fun dialog(context: Context, sections: List<OptionSection>): Dialog {
        val body = body(context, sections, itemColor(context))
        val builder = MaterialAlertDialogBuilder(context, R.style.ThemeOverlay_Wrapper_OptionsDialog)
            .setTitle(R.string.app_options)
            .setView(NestedScrollView(context).apply { addView(body) })
            .setPositiveButton(R.string.action_done, null)
        return builder.show()
    }

    private fun sheet(context: Context, sections: List<OptionSection>): Dialog {
        val sheet = BottomSheetDialog(context, R.style.ThemeOverlay_Wrapper_OptionsSheet)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = dp(context, 8), bottom = dp(context, 16))
            addView(text(context, context.getString(R.string.app_options), com.google.android.material.R.attr.textAppearanceHeadlineSmall).apply {
                updatePadding(left = dp(context, 24), right = dp(context, 24))
                ViewCompat.setAccessibilityHeading(this, true)
            })
            addView(body(context, sections, itemColor(context)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                updatePadding(left = dp(context, 12), right = dp(context, 12), top = dp(context, 8))
                addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
                addView(textButton(context, R.string.action_done) { sheet.dismiss() })
            })
        }
        sheet.setContentView(NestedScrollView(context).apply { addView(content) })
        // Open at full height, so every option shows without dragging the sheet up first.
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.behavior.skipCollapsed = true
        sheet.show()
        return sheet
    }

    private fun isDark(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /**
     * The items' color (an attribute), set apart from the panel's surfaceContainer background: one tone
     * up in the dark theme, two in the light one, where one is too faint to see.
     */
    private fun itemColor(context: Context) =
        if (isDark(context)) com.google.android.material.R.attr.colorSurfaceContainerHigh else com.google.android.material.R.attr.colorSurfaceContainerHighest

    /** A menu's color (an attribute): above the rows it opens over in the dark theme, Shrimpl's own in the light one. */
    private fun menuColor(context: Context) =
        if (isDark(context)) com.google.android.material.R.attr.colorSurfaceContainerHighest else com.google.android.material.R.attr.colorSurfaceContainerHigh

    /** Each section: its heading, then its rows as one group, in [itemColor] (an attribute). */
    private fun body(context: Context, sections: List<OptionSection>, itemColor: Int): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(left = dp(context, 16), right = dp(context, 16))
            sections.filter { it.options.isNotEmpty() }.forEach { section ->
                addView(text(context, section.title, com.google.android.material.R.attr.textAppearanceTitleMedium).apply {
                    val primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary)
                    setTextColor(primary)
                    // A compound drawable, so a screen reader hears the title alone.
                    setCompoundDrawablesRelativeWithIntrinsicBounds(section.icon, 0, 0, 0)
                    TextViewCompat.setCompoundDrawableTintList(this, ColorStateList.valueOf(primary))
                    compoundDrawablePadding = dp(context, 10)
                    gravity = Gravity.CENTER_VERTICAL
                    updatePadding(left = dp(context, 4), top = dp(context, 24), bottom = dp(context, 12))
                    ViewCompat.setAccessibilityHeading(this, true)
                })
                section.options.forEachIndexed { index, option ->
                    val row = when (option) {
                        is OptionSwitch -> switchRow(context, option)
                        is OptionLink -> linkRow(context, option)
                        is OptionMenu -> menuRow(context, option)
                        is OptionZoom -> zoomRow(context, option)
                    }
                    row.background = itemShape(context, itemColor, first = index == 0, last = index == section.options.lastIndex)
                    // The row's ripple stays inside its rounded shape.
                    row.clipToOutline = true
                    addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        if (index > 0) topMargin = dp(context, ITEM_GAP_DP)
                    })
                }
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
     * An item's row, as on the edit page: [title] and [trailing] at the end, at least 72 dp tall. The
     * title wraps [TEXT_GAP_DP] before the control.
     */
    private fun row(context: Context, title: String, trailing: View?): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 72)
            updatePadding(left = dp(context, 20), right = dp(context, 20), top = dp(context, 14), bottom = dp(context, 14))
            addView(
                text(context, title, com.google.android.material.R.attr.textAppearanceTitleMedium),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (trailing != null) marginEnd = dp(context, TEXT_GAP_DP) },
            )
            trailing?.let(::addView)
        }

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

    /** A row that opens a page: the title and a chevron, the whole row a button heard by its title. */
    private fun linkRow(context: Context, option: OptionLink): View {
        val chevron = ImageView(context).apply { setImageResource(R.drawable.ic_chevron_right) }
        return row(context, option.title, chevron).apply {
            contentDescription = option.title
            oneControl(this, android.widget.Button::class.java.name, option.onClick)
        }
    }

    /**
     * A menu row: the title, then the value and a down arrow at the end. The whole row opens the menu,
     * and accessibility services hear one drop-down list named by the title and the value. The menu marks
     * the selected value with a check, and a choice applies at once.
     */
    private fun menuRow(context: Context, option: OptionMenu): View {
        var selected = option.selected
        val value = text(context, option.labels[selected], com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_arrow_drop_down, 0)
            compoundDrawablePadding = dp(context, 8)
            TextViewCompat.setCompoundDrawableTintList(this, textColors)
        }
        return row(context, option.title, value).apply {
            val describe = { contentDescription = "${option.title}, ${option.labels[selected]}" }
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
        // Shrimpl's menus: 16 dp corners on a lighter surface (menuColor), 8 dp above and below the items, each
        // item's highlight its own 12 dp shape inset 6 dp from the menu's sides.
        popup.setBackgroundDrawable(
            MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, 16).toFloat()).build()).apply {
                fillColor = ColorStateList.valueOf(MaterialColors.getColor(context, menuColor(context), 0))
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
        return row(context, option.title, controls)
    }

    /**
     * A switch row: the whole row toggles, and accessibility services hear one switch named by its
     * title, with its state (accessibility skill).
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
        return row(context, option.title, switch).apply {
            contentDescription = option.title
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

    private fun text(context: Context, value: String, appearance: Int, secondary: Boolean = false) = TextView(context).apply {
        text = value
        setTextAppearance(resolve(context, appearance))
        if (secondary) setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant))
    }

    private fun textButton(context: Context, label: Int, onClick: () -> Unit) =
        MaterialButton(context, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(label)
            setOnClickListener { onClick() }
        }

    private fun selectableBackground(context: Context) =
        context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).use { it.getDrawable(0) }

    private fun resolve(context: Context, attr: Int): Int =
        TypedValue().also { context.theme.resolveAttribute(attr, it, true) }.resourceId

    private fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
