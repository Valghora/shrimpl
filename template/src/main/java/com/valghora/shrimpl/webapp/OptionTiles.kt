package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import androidx.annotation.AttrRes
import androidx.annotation.DrawableRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import com.google.android.material.button.MaterialButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.valghora.shrimpl.core.DesktopSessionController
import com.valghora.shrimpl.core.OptionsLayout
import com.valghora.shrimpl.webapp.OptionRows.color
import com.valghora.shrimpl.webapp.OptionRows.dp
import com.valghora.shrimpl.webapp.OptionRows.text
import kotlin.math.ceil

/**
 * One tile of App options (docs/TEMPLATE_SPEC.md T5.8) as it is now. A tile shows the newest one it is given, so after
 * any change the settings are read again and each tile follows.
 */
sealed interface PanelOption {
    val title: String

    /** Decoration: the title says what the tile is. */
    @get:DrawableRes
    val icon: Int
}

/** A tile that turns something on or off. */
class OptionSwitch(override val title: String, override val icon: Int, val checked: Boolean, val onChange: (Boolean) -> Unit) : PanelOption

/** A choice from a menu: [labels] name the values, and [onChange] gets the new index. */
class OptionMenu(override val title: String, override val icon: Int, val labels: List<String>, val selected: Int, val onChange: (Int) -> Unit) : PanelOption

/** A choice of [labels] that selecting the tile steps through, the first after the last; [onChange] gets the new index. */
class OptionCycle(override val title: String, override val icon: Int, val labels: List<String>, val selected: Int, val onChange: (Int) -> Unit) : PanelOption

/** The page zoom (T5.7), now [zoom] percent; [change] zooms out (-1), resets (0) or zooms in (1). */
class OptionZoom(override val title: String, override val icon: Int, val zoom: Int, val change: (Int) -> Unit) : PanelOption

/** A tile that opens another page. */
class OptionLink(override val title: String, override val icon: Int, val onSelect: () -> Unit) : PanelOption

/** The tiles of App options (docs/TEMPLATE_SPEC.md T5.8). Built in code, like the rest of the template's UI (T3.1). */
internal object OptionTiles {
    /** Between tiles, and the round of their corners. */
    private const val GAP_DP = 8
    private const val RADIUS_DP = 20

    /** The least height of a tile, and what is around and between its contents. */
    private const val HEIGHT_DP = 72
    private const val SIDE_DP = 16
    private const val EDGE_DP = 12
    private const val ICON_GAP_DP = 12

    /** How much larger than usual text may be before a title that takes two lines puts the tiles in one column. */
    private const val LARGE_TEXT = 1.3f

    /**
     * The tiles for what [read] returns, which is always the same settings, so [OptionRows.Group.refresh] gives each tile
     * its newest option. [onChanged] runs after a change.
     */
    fun group(context: Context, read: () -> List<PanelOption>, onChanged: () -> Unit): OptionRows.Group {
        val tiles = read().map { option ->
            when (option) {
                is OptionSwitch -> switchTile(context, option, onChanged)
                is OptionMenu -> menuTile(context, option, onChanged)
                is OptionCycle -> cycleTile(context, option, onChanged)
                is OptionZoom -> zoomTile(context, option, onChanged)
                is OptionLink -> linkTile(context, option)
            }
        }
        val grid = Grid(context).apply { tiles.forEach { addView(it.view) } }
        return OptionRows.Group(grid) { read().zip(tiles).forEach { (option, tile) -> tile.show(option) } }
    }

    /**
     * The tiles in rows: two beside each other, and a wide one, or one left over, in a row of its own. In a window too
     * short for a dialog two wide ones share the first row where both fit, so that nothing has to scroll. Text too large
     * for two columns gets one. Of its padding it keeps the bottom, the only one it is given.
     */
    private class Grid(context: Context) : ViewGroup(context) {
        private val gap = dp(context, GAP_DP)

        /** The rows as last measured. */
        private var rows: List<List<Tile>> = emptyList()

        private fun arrange(half: Int): List<List<Tile>> {
            val tiles = children.filterIsInstance<Tile>().toList()
            val window = resources.configuration
            val (wide, small) = tiles.partition { it.wide }
            if (window.fontScale > LARGE_TEXT && small.any { !it.fitsOnALine(half) }) return tiles.map { listOf(it) }
            if (window.screenHeightDp < OptionsLayout.DIALOG_MIN_HEIGHT_DP && wide.size == 2 && wide.all { it.fitsOnALine(half) }) return listOf(wide) + small.chunked(2)
            return buildList {
                tiles.forEach { tile ->
                    val row = lastOrNull()
                    if (tile.wide || row == null || row.size == 2 || row.single().wide) add(listOf(tile)) else set(lastIndex, row + tile)
                }
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val half = (width - gap) / 2
            rows = arrange(half)
            var height = -gap
            rows.forEach { row ->
                val across = MeasureSpec.makeMeasureSpec(if (row.size == 2) half else width, MeasureSpec.EXACTLY)
                row.forEach { it.measure(across, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)) }
                val tallest = row.maxOf { it.measuredHeight }
                row.filter { it.measuredHeight < tallest }.forEach { it.measure(across, MeasureSpec.makeMeasureSpec(tallest, MeasureSpec.EXACTLY)) }
                height += gap + tallest
            }
            setMeasuredDimension(width, maxOf(height, 0) + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            var top = 0
            rows.forEach { row ->
                row.forEachIndexed { index, tile ->
                    val atStart = index == 0
                    val left = if (atStart == (layoutDirection == LAYOUT_DIRECTION_LTR)) 0 else width - tile.measuredWidth
                    tile.layout(left, top, left + tile.measuredWidth, top + tile.measuredHeight)
                }
                top += row.maxOf { it.measuredHeight } + gap
            }
        }
    }

    /**
     * An icon, then the title over any value, then any [trailing] control. [wide]: it takes a row of its own, with a
     * larger title.
     */
    private class Tile(context: Context, private val trailing: View? = null, val wide: Boolean = trailing != null) : LinearLayout(context) {
        private val icon = ImageView(context)
        private val title = text(context, "", if (wide) com.google.android.material.R.attr.textAppearanceTitleMedium else com.google.android.material.R.attr.textAppearanceLabelLarge)
        private val value = text(context, "", com.google.android.material.R.attr.textAppearanceBodyMedium)
        private val usual: Typeface = title.typeface
        private val bold = Typeface.create(usual, 700, false)
        private val shape = MaterialShapeDrawable(ShapeAppearanceModel.builder().setAllCornerSizes(dp(context, RADIUS_DP).toFloat()).build())

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, HEIGHT_DP)
            setPadding(dp(context, SIDE_DP), dp(context, EDGE_DP), dp(context, SIDE_DP), dp(context, EDGE_DP))
            background = shape
            // The ripple stays inside the rounded shape.
            clipToOutline = true
            icon.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(icon, LayoutParams(dp(context, 24), dp(context, 24)).apply { marginEnd = dp(context, ICON_GAP_DP) })
            addView(
                LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(title)
                    addView(value)
                },
                LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f),
            )
            trailing?.let { addView(it, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = dp(context, ICON_GAP_DP) }) }
        }

        /** Shows [option] with the value [says], in the colors of what is selected when [on]. */
        fun show(option: PanelOption, says: String = "", on: Boolean = false) {
            icon.setImageResource(option.icon)
            title.text = option.title
            value.text = says
            value.isVisible = says.isNotEmpty()
            val words = tone(if (on) ON else com.google.android.material.R.attr.colorOnSurface)
            title.setTextColor(words)
            title.typeface = if (on) bold else usual
            value.setTextColor(tone(if (on) ON else com.google.android.material.R.attr.colorOnSurfaceVariant))
            icon.imageTintList = ColorStateList.valueOf(tone(if (on) ON else androidx.appcompat.R.attr.colorPrimary))
            shape.fillColor = ColorStateList.valueOf(tone(if (on) com.google.android.material.R.attr.colorPrimaryContainer else com.google.android.material.R.attr.colorSurfaceContainerHigh))
        }

        private fun tone(@AttrRes role: Int) = color(context, role)

        /** Whether every text has room on one line in a tile [width] pixels wide, also in bold. */
        fun fitsOnALine(width: Int): Boolean {
            val control = trailing?.run {
                measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
                measuredWidth + dp(context, ICON_GAP_DP)
            } ?: 0
            val room = width - paddingStart - paddingEnd - dp(context, 24 + ICON_GAP_DP) - control
            return maxOf(widthOf(title, bold), widthOf(value, value.typeface)) <= room
        }

        private fun widthOf(words: TextView, face: Typeface): Int =
            ceil(android.text.TextPaint(words.paint).apply { typeface = face }.measureText(words.text.toString())).toInt()

        private companion object {
            /** What is on the primary container. */
            @AttrRes
            val ON = com.google.android.material.R.attr.colorOnPrimaryContainer
        }
    }

    /** A tile on screen; [show] gives it the setting as it is now. */
    private class Bound(val view: Tile, val show: (PanelOption) -> Unit)

    /**
     * Makes the whole [tile] one control: accessibility services hear one [className] named by the tile's description;
     * [info] adds its state.
     */
    private fun oneControl(tile: Tile, className: String, onClick: () -> Unit, info: (AccessibilityNodeInfoCompat) -> Unit = {}) {
        tile.isFocusable = true
        tile.foreground = OptionRows.selectableBackground(tile.context)
        tile.descendants.forEach { it.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        tile.setOnClickListener { onClick() }
        ViewCompat.setAccessibilityDelegate(tile, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, node: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, node)
                node.className = className
                info(node)
            }
        })
    }

    /** Selecting it turns it on or off. It says "On" or "Off", which accessibility services hear as a switch's state. */
    private fun switchTile(context: Context, first: OptionSwitch, onChanged: () -> Unit): Bound {
        var option = first
        val tile = Tile(context)
        val show = { now: OptionSwitch ->
            option = now
            tile.show(now, context.getString(if (now.checked) R.string.option_on else R.string.option_off), on = now.checked)
            tile.contentDescription = now.title
        }
        show(first)
        oneControl(tile, Switch::class.java.name, {
            option.onChange(!option.checked)
            onChanged()
            tile.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
        }) { info ->
            info.isCheckable = true
            info.setChecked(if (option.checked) AccessibilityNodeInfoCompat.CHECKED_STATE_TRUE else AccessibilityNodeInfoCompat.CHECKED_STATE_FALSE)
        }
        return Bound(tile) { show(it as OptionSwitch) }
    }

    /**
     * Selecting it opens a menu that marks the selected value, and a choice applies at once. Accessibility services hear
     * one drop-down list named by the title and the value.
     */
    private fun menuTile(context: Context, first: OptionMenu, onChanged: () -> Unit): Bound {
        var option = first
        val tile = Tile(context)
        val show = { now: OptionMenu ->
            option = now
            tile.show(now, now.labels[now.selected])
            tile.contentDescription = "${now.title}, ${now.labels[now.selected]}"
        }
        show(first)
        oneControl(tile, Spinner::class.java.name, {
            OptionRows.menu(context, tile, option.labels, option.selected) { index ->
                if (index == option.selected) return@menu
                option.onChange(index)
                onChanged()
            }
        })
        return Bound(tile) { show(it as OptionMenu) }
    }

    /**
     * Selecting it goes to the next value at once. Accessibility services hear one button with the value as its state, and
     * a new value as it changes.
     */
    private fun cycleTile(context: Context, first: OptionCycle, onChanged: () -> Unit): Bound {
        var option = first
        val tile = Tile(context)
        val show = { now: OptionCycle ->
            option = now
            tile.show(now, now.labels[now.selected])
            tile.contentDescription = now.title
            tile.stateDescription = now.labels[now.selected]
        }
        show(first)
        oneControl(tile, Button::class.java.name, {
            option.onChange((option.selected + 1) % option.labels.size)
            onChanged()
        })
        return Bound(tile) { show(it as OptionCycle) }
    }

    /** One button that opens another page, with a chevron at its end. */
    private fun linkTile(context: Context, first: OptionLink): Bound {
        var option = first
        val chevron = ImageView(context).apply {
            setImageResource(R.drawable.ic_chevron_right)
            imageTintList = ColorStateList.valueOf(color(context, com.google.android.material.R.attr.colorOnSurface))
        }
        val tile = Tile(context, chevron)
        val show = { now: OptionLink ->
            option = now
            tile.show(now)
            tile.contentDescription = now.title
        }
        show(first)
        oneControl(tile, Button::class.java.name, { option.onSelect() })
        return Bound(tile) { show(it as OptionLink) }
    }

    /**
     * The title, then zoom out, the zoom in percent and zoom in, each a 48 dp target (accessibility skill): two tonal
     * round buttons with the percentage between them. Tapping the percentage resets the zoom to 100 %; each has a tooltip
     * and is heard by what it does, and the percentage is a polite live region, so a change is heard. A button that can't
     * change the zoom further is disabled.
     */
    private fun zoomTile(context: Context, first: OptionZoom, onChanged: () -> Unit): Bound {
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
            background = OptionRows.selectableBackground(context)
            tooltipText = context.getString(R.string.option_zoom_reset)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Button::class.java.name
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
        // The tile is no control: its title and its buttons are heard on their own.
        val tile = Tile(context, controls).apply { updatePaddingRelative(end = dp(context, GAP_DP)) }
        val show = { now: OptionZoom ->
            option = now
            tile.show(now)
            val percent = context.getString(R.string.option_zoom_percent, now.zoom)
            // Set only when it changes: setting a live region's text is heard.
            if (reset.text.toString() != percent) reset.text = percent
            reset.contentDescription = "${now.title} $percent, ${context.getString(R.string.option_zoom_reset)}"
            zoomOut.isEnabled = now.zoom > DesktopSessionController.ZOOM_LEVELS.first()
            zoomIn.isEnabled = now.zoom < DesktopSessionController.ZOOM_LEVELS.last()
        }
        show(first)
        listOf(zoomOut to -1, reset to 0, zoomIn to 1).forEach { (view, direction) ->
            view.setOnClickListener {
                option.change(direction)
                onChanged()
            }
        }
        return Bound(tile) { show(it as OptionZoom) }
    }
}
