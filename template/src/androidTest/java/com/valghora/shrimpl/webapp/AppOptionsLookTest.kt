package com.valghora.shrimpl.webapp

import android.app.Dialog
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDragHandleView
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.shape.MaterialShapeDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The App options panel (docs/TEMPLATE_SPEC.md T5.8): the sheet or dialog on surfaceContainer, and
 * switches that show a check or a cross. As a sheet it opens at full height under a drag handle.
 */
@RunWith(AndroidJUnit4::class)
class AppOptionsLookTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun thePanelSitsOnTheSurfaceAndItsSwitchesShowAnIcon() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var panel: Dialog? = null
            scenario.onActivity { activity ->
                val section = OptionSection("Page", R.drawable.ic_section_page, listOf(OptionSwitch("Switch", true) {}))
                panel = AppOptionsPanel.show(activity, listOf(section))
            }
            instrumentation.waitForIdleSync()
            scenario.onActivity { activity ->
                val dialog = requireNotNull(panel)
                val surface = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurface, 0)
                val container = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceContainer, 0)
                val background = if (dialog is BottomSheetDialog) {
                    dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)!!.background
                } else {
                    (dialog.window!!.decorView.background as InsetDrawable).drawable
                }
                val fill = (background as? MaterialShapeDrawable)?.fillColor?.defaultColor
                // The message names every color involved, so a failure in CI says what the panel used.
                assertEquals(
                    "the panel's background: ${background?.javaClass?.simpleName} filled ${hex(fill)}, tinted " +
                        "${background?.let { hex(dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.backgroundTintList?.defaultColor) }}; " +
                        "surface ${hex(surface)}, surfaceContainer ${hex(container)}",
                    container, fill,
                )
                if (dialog is BottomSheetDialog) {
                    // T5.8: full height with no half-open stop, under a drag handle.
                    assertEquals(BottomSheetBehavior.STATE_EXPANDED, dialog.behavior.state)
                    assertTrue("the sheet can stop half open", dialog.behavior.skipCollapsed)
                    dialog.window!!.decorView.find(BottomSheetDragHandleView::class.java)
                } else {
                    // T5.8: a dialog is 560 dp wide at most, not a share of a wide window.
                    val insets = android.graphics.Rect().also { dialog.window!!.decorView.background?.getPadding(it) }
                    val shown = dialog.window!!.decorView.width - insets.left - insets.right
                    assertTrue("the dialog is $shown px wide", shown <= (560 * activity.resources.displayMetrics.density).toInt() + 1)
                }
                val switch = dialog.window!!.decorView.find(MaterialSwitch::class.java)
                assertNotNull("the switch shows no icon", switch.thumbIconDrawable)
                dialog.dismiss()
            }
        }
    }

    private fun hex(color: Int?) = color?.let { "#%08X".format(it) }

    private fun <T : View> View.find(type: Class<T>): T {
        if (type.isInstance(this)) return type.cast(this)!!
        if (this is ViewGroup) {
            for (index in 0 until childCount) {
                runCatching { return getChildAt(index).find(type) }
            }
        }
        throw NoSuchElementException("no ${type.simpleName}")
    }
}
