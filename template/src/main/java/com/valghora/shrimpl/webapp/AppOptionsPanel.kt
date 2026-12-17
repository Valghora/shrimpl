package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.AbsoluteCornerSize
import com.google.android.material.shape.CornerSize
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.DesktopSessionController

/** One row of the App options panel (T5.8). */
sealed interface PanelOption

/** A switch: its fixed [title], which says what it does without a description, its state, and what a change does. */
class OptionSwitch(val title: String, val checked: Boolean, val onChange: (Boolean) -> Unit) : PanelOption

/**
 * A choice of a few values in a segmented button: [labels] name them, [descriptions] say what each does
 * (the row describes the selected value, docs/SHRIMPL_SPEC.md R1.6), and [onChange] gets the new index.
 */
class OptionChoice(
    val title: String,
    val labels: List<String>,
    val descriptions: List<String>,
    val selected: Int,
    val onChange: (Int) -> Unit,
) : PanelOption

/** A row that opens a page of its own: its [title], a [detail] line under it, and what selecting it does. */
class OptionLink(val title: String, val detail: String, val onClick: () -> Unit) : PanelOption

/**
 * A choice from a menu, as on Shrimpl's edit page (docs/SHRIMPL_SPEC.md R3.3): [labels] name the values,
 * [descriptions] say what each does (the row describes the selected one, R1.6), and [onChange] gets
 * the new index.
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
class OptionZoom(val title: String, val zoom: Int, val change: (Int) -> Int) : PanelOption

/**
 * The App options panel (docs/TEMPLATE_SPEC.md T5.8): the app's own options, which apply at once,
 * and Done. A bottom sheet in a compact window, a dialog in a wider one (the window
 * size class, never the device type). Built in code, like the rest of the template's UI (T3.1). It
 * takes the device's light or dark theme, not the app's Dark mode (T6.21), which is the site's.
 */
object AppOptionsPanel {
    /** Below this width the panel is a bottom sheet, Material's compact window class. */
    private const val SHEET_BELOW_DP = 600

    /**
     * The space between a row's text and its switch, as in Shrimpl's settings (the wrap line of
     * docs/SHRIMPL_SPEC.md R3.3), so a label wraps well clear of the switch. Every row's switch is the
     * same width, so the panel's text has one right edge.
     */
    private const val TEXT_GAP_DP = 24

    /** Shows the panel with [options] over [activity]. Returns it, to dismiss later. */
    fun show(activity: Context, options: List<PanelOption>): Dialog {
        // The activity's theme is the device's light or dark one (T5.8): Dark mode changes only the site.
        val context = activity
        val compact = context.resources.configuration.screenWidthDp < SHEET_BELOW_DP
        return if (compact) sheet(context, options) else dialog(context, options)
    }

    private fun dialog(context: Context, options: List<PanelOption>): Dialog {
        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.app_options)
            .setView(body(context, options, insetDp = 24))
            .setPositiveButton(R.string.action_done, null)
        return builder.show()
    }

    private fun sheet(context: Context, options: List<PanelOption>): Dialog {
        val sheet = BottomSheetDialog(context)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(top = dp(context, 8), bottom = dp(context, 16))
            addView(text(context, context.getString(R.string.app_options), com.google.android.material.R.attr.textAppearanceHeadlineSmall).apply {
                updatePadding(left = dp(context, 24), right = dp(context, 24), bottom = dp(context, 8))
                ViewCompat.setAccessibilityHeading(this, true)
            })
            addView(body(context, options, insetDp = 24))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                updatePadding(left = dp(context, 12), right = dp(context, 12), top = dp(context, 8))
                addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
                addView(textButton(context, R.string.action_done) { sheet.dismiss() })
            })
        }
        sheet.setContentView(content)
        sheet.show()
        return sheet
    }

    /** One row per option; every app has at least Zoom, Ad blocking, Dark mode and Hidden elements. */
    private fun body(context: Context, options: List<PanelOption>, insetDp: Int): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            options.forEach { option ->
                addView(
                    when (option) {
                        is OptionSwitch -> row(context, option, insetDp)
                        is OptionChoice -> choiceRow(context, option, insetDp)
                        is OptionLink -> linkRow(context, option, insetDp)
                        is OptionMenu -> menuRow(context, option, insetDp)
                        is OptionZoom -> zoomRow(context, option, insetDp)
                    },
                )
            }
        }

    /**
     * A row that opens a page: the title and its detail, the whole row a button of at least 56 dp
     * (accessibility skill), heard as one button named by both.
     */
    private fun linkRow(context: Context, option: OptionLink, insetDp: Int): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 56)
            updatePadding(left = dp(context, insetDp), right = dp(context, insetDp), top = dp(context, 8), bottom = dp(context, 8))
            isFocusable = true
            isClickable = true
            background = selectableBackground(context)
            listOf(
                text(context, option.title, com.google.android.material.R.attr.textAppearanceBodyLarge),
                text(context, option.detail, com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true),
            ).forEach { line ->
                line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                addView(line)
            }
            contentDescription = "${option.title}, ${option.detail}"
            setOnClickListener { option.onClick() }
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Button::class.java.name
                }
            })
        }

    /**
     * A choice row: the title, the selected value's description and a full-width segmented button below
     * them, 48 dp tall (accessibility skill). Each segment is a toggle button that says whether it is
     * selected; the description is a live region, so a screen reader reads what the new value does.
     */
    private fun choiceRow(context: Context, option: OptionChoice, insetDp: Int): View {
        val description = text(context, option.descriptions[option.selected], com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val title = text(context, option.title, com.google.android.material.R.attr.textAppearanceBodyLarge)
        val group = MaterialButtonToggleGroup(context).apply {
            isSingleSelection = true
            isSelectionRequired = true
            contentDescription = option.title
        }
        option.labels.forEachIndexed { index, label ->
            group.addView(
                MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    id = View.generateViewId()
                    text = label
                    minHeight = dp(context, 48)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (index == option.selected) group.check(group.getChildAt(index).id)
        }
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val index = (0 until group.childCount).first { group.getChildAt(it).id == checkedId }
            description.text = option.descriptions[index]
            option.onChange(index)
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            updatePadding(left = dp(context, insetDp), right = dp(context, insetDp), top = dp(context, 12), bottom = dp(context, 12))
            addView(title)
            addView(description)
            addView(group, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(context, 12) })
        }
    }

    /**
     * A menu row: the title and the selected value's description, then the value and a down arrow at the
     * end, as Shrimpl's edit page shows a choice. The whole row opens the menu, at least 56 dp tall, and
     * accessibility services hear one drop-down list named by the title, the value and its description.
     * The menu marks the selected value with a check, and a choice applies at once.
     */
    private fun menuRow(context: Context, option: OptionMenu, insetDp: Int): View {
        var selected = option.selected
        val title = text(context, option.title, com.google.android.material.R.attr.textAppearanceBodyLarge)
        val description = text(context, option.descriptions[selected], com.google.android.material.R.attr.textAppearanceBodyMedium, secondary = true)
        val value = text(context, option.labels[selected], com.google.android.material.R.attr.textAppearanceBodyLarge).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_arrow_drop_down, 0)
            compoundDrawablePadding = dp(context, 8)
            TextViewCompat.setCompoundDrawableTintList(this, textColors)
        }
        listOf(title, description, value).forEach { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 56)
            updatePadding(left = dp(context, insetDp), right = dp(context, insetDp), top = dp(context, 8), bottom = dp(context, 8))
            isFocusable = true
            isClickable = true
            background = selectableBackground(context)
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(title)
                    addView(description)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, TEXT_GAP_DP) },
            )
            addView(value)
            val describe = { contentDescription = "${option.title}, ${option.labels[selected]}, ${option.descriptions[selected]}" }
            describe()
            setOnClickListener {
                menu(context, value, option.labels, selected) { index ->
                    if (index == selected) return@menu
                    selected = index
                    value.text = option.labels[index]
                    description.text = option.descriptions[index]
                    describe()
                    option.onChange(index)
                }
            }
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Spinner::class.java.name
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
        popup.setAdapter(object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    minHeight = dp(context, 48)
                    setTextAppearance(resolve(context, com.google.android.material.R.attr.textAppearanceBodyLarge))
                    setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
                    val check = if (position == selected) R.drawable.ic_check else 0
                    setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, check, 0)
                    TextViewCompat.setCompoundDrawableTintList(this, textColors)
                    isSelected = position == selected
                }
        })
        popup.setOnItemClickListener { _, _, position, _ ->
            popup.dismiss()
            onPick(position)
        }
        popup.show()
    }

    /**
     * The zoom row: the title, then a row of zoom out, the zoom in percent and zoom in, each
     * 48 dp (accessibility skill). The percentage resets to 100 %; each button has a tooltip and is heard
     * by what it does, and the percentage is a polite live region, so a change is heard. A button that
     * can't change the zoom further is disabled.
     */
    private fun zoomRow(context: Context, option: OptionZoom, insetDp: Int): View {
        val title = text(context, option.title, com.google.android.material.R.attr.textAppearanceBodyLarge)
        fun button(icon: Int, label: String) =
            MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                minHeight = dp(context, 48)
                minWidth = dp(context, 56)
                minimumWidth = dp(context, 56)
                insetTop = 0
                insetBottom = 0
                maxLines = 1
                updatePadding(left = dp(context, 12), right = dp(context, 12))
                if (icon != 0) {
                    setIconResource(icon)
                    iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                    iconPadding = 0
                }
                contentDescription = label
                tooltipText = label
            }
        val zoomOut = button(R.drawable.ic_zoom_out, context.getString(R.string.shortcut_zoom_out))
        val zoomIn = button(R.drawable.ic_zoom_in, context.getString(R.string.shortcut_zoom_in))
        val reset = button(0, context.getString(R.string.option_zoom_reset)).apply {
            minWidth = dp(context, 80)
            minimumWidth = dp(context, 80)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            // The selected segment's colors, as Ad blocking's selected level shows, without being a toggle.
            val selected = intArrayOf(android.R.attr.state_checked, android.R.attr.state_enabled)
            backgroundTintList?.let { backgroundTintList = ColorStateList.valueOf(it.getColorForState(selected, it.defaultColor)) }
            setTextColor(textColors.getColorForState(selected, textColors.defaultColor))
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
        // A plain row, not a MaterialButtonGroup: the group widens a pressed button and squeezes the
        // one beside it, which clipped the percentage. The ends are round, the inner corners 8 dp.
        val round = RelativeCornerSize(0.5f)
        val inner = AbsoluteCornerSize(dp(context, 8).toFloat())
        val start = if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) inner to round else round to inner
        fun shape(left: CornerSize, right: CornerSize) = ShapeAppearanceModel.builder()
            .setTopLeftCornerSize(left).setBottomLeftCornerSize(left)
            .setTopRightCornerSize(right).setBottomRightCornerSize(right)
            .build()
        zoomOut.shapeAppearanceModel = shape(start.first, start.second)
        reset.shapeAppearanceModel = shape(inner, inner)
        zoomIn.shapeAppearanceModel = shape(start.second, start.first)
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(zoomOut, reset, zoomIn).forEachIndexed { index, button ->
                addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (index > 0) marginStart = dp(context, 2)
                })
            }
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 56)
            updatePadding(left = dp(context, insetDp), right = dp(context, insetDp), top = dp(context, 8), bottom = dp(context, 8))
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, TEXT_GAP_DP) })
            addView(group)
        }
    }

    /**
     * A switch row: the whole row toggles, a target of at least 56 dp, and accessibility services hear
     * one switch named by its title, with its state (accessibility skill).
     */
    private fun row(context: Context, option: OptionSwitch, insetDp: Int): View {
        val switch = MaterialSwitch(context).apply {
            isChecked = option.checked
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = text(context, option.title, com.google.android.material.R.attr.textAppearanceBodyLarge)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 56)
            updatePadding(left = dp(context, insetDp), right = dp(context, insetDp), top = dp(context, 8), bottom = dp(context, 8))
            isFocusable = true
            background = selectableBackground(context)
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(context, TEXT_GAP_DP) })
            addView(switch)
            contentDescription = option.title
            setOnClickListener {
                switch.isChecked = !switch.isChecked
                option.onChange(switch.isChecked)
                sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED)
            }
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = android.widget.Switch::class.java.name
                    info.isCheckable = true
                    info.setChecked(
                        if (switch.isChecked) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE,
                    )
                }
            })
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
