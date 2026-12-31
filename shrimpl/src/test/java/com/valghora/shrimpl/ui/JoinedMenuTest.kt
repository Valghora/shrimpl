package com.valghora.shrimpl.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.valghora.shrimpl.runtime.ContextMenuPopup
import com.valghora.shrimpl.runtime.OptionRows
import com.valghora.shrimpl.runtime.R
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/** docs/TEMPLATE_SPEC.md T5.5: a submenu beside its menu is a part of it, with nothing to see where they meet. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w600dp-h500dp-mdpi")
class JoinedMenuTest {
    private fun item(name: String) = ContextMenuPopup.Item(null, name) {}

    /** Opens the submenu of a menu at [x] with the pointer, and checks what is drawn around where they meet. With [longer], the submenu ends under the menu. */
    private fun assertJoined(x: Float, longer: Boolean = false) {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.SiteTheme) }.setup().get()
        val tools = ContextMenuPopup.Submenu(null, "Tools", listOf("Print", "Reload").plus(if (longer) listOf("Find", "Save") else emptyList()).map(::item))
        ContextMenuPopup.show(activity.window.decorView, x, 60f, listOf(item("One"), tools) + if (longer) emptyList() else listOf(item("Two"), item("Three")))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val board = WindowInspector.getGlobalWindowViews().last() as ViewGroup
        val row = generateSequence(find(board, "Tools")) { it.parent as? View }.first { it.hasOnClickListeners() }
        val over = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_ENTER, 5f, 5f, 0).apply { source = InputDevice.SOURCE_MOUSE }
        row.dispatchGenericMotionEvent(over)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val menu = card(find(board, "One"))
        val side = card(find(board, "Print"))
        val meet = if (side[0] > menu[0]) side[0] else menu[0]
        assertEquals("they don't touch", meet, if (side[0] > menu[0]) menu[0] + menu[2] else side[0] + side[2])

        val drawn = Bitmap.createBitmap(board.width, board.height, Bitmap.Config.ARGB_8888)
        board.draw(Canvas(drawn))
        val fill = OptionRows.color(activity, com.google.android.material.R.attr.colorSurfaceContainer)
        // The highlights are 6 from both sides.
        val across = (side[1] + 16 until minOf(side[1] + side[3], menu[1] + menu[3]) - 16).flatMap { y -> (meet - 5 until meet + 5).map { drawn.getPixel(it, y) } }.toSet()
        assertEquals("something shows where they meet", setOf(fill), across)
        val out = if (side[0] > menu[0]) 1 else -1
        val beside = if (out == 1) meet else meet - 1
        assertEquals("no round corner over the submenu", fill, drawn.getPixel(beside, side[1] - 2))
        assertEquals("more than a corner over the submenu", Color.TRANSPARENT, drawn.getPixel(beside + 12 * out, side[1] - 12))
        // Under the shorter of the two the corner is on the other's side.
        val (under, into) = if (longer) menu[1] + menu[3] to -out else side[1] + side[3] to out
        val corner = if (longer) meet - (if (out == 1) 1 else 0) else beside
        assertEquals("no round corner under the shorter one", fill, drawn.getPixel(corner, under + 1))
        assertEquals("more than a corner under the shorter one", Color.TRANSPARENT, drawn.getPixel(corner + 12 * into, under + 11))
        activity.finish()
    }

    /** One that ends under its menu took the menu's round corner with it, which came back at once in the last frame. */
    @Test
    fun theMenusCornerComesBackAsASubmenuCloses() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.SiteTheme) }.setup().get()
        ContextMenuPopup.show(activity.window.decorView, 40f, 60f, listOf(item("One"), ContextMenuPopup.Submenu(null, "Tools", listOf("Print", "Reload", "Find", "Save").map(::item))))
        fun wait(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        wait(1_000)
        val board = WindowInspector.getGlobalWindowViews().last() as ViewGroup
        fun hover(name: String) = generateSequence(find(board, name)) { it.parent as? View }.first { it.hasOnClickListeners() }
            .dispatchGenericMotionEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_ENTER, 5f, 5f, 0).apply { source = InputDevice.SOURCE_MOUSE })
        hover("Tools")
        wait(1_000)
        val menu = card(find(board, "One"))
        val (right, bottom) = menu[0] + menu[2] to menu[1] + menu[3]
        // What is drawn around the menu's corner, frame by frame.
        fun corner(): List<Boolean> {
            val drawn = Bitmap.createBitmap(board.width, board.height, Bitmap.Config.ARGB_8888)
            board.draw(Canvas(drawn))
            return (bottom - 20 until bottom + 40).flatMap { y -> (right - 20 until right + 4).map { x -> Color.alpha(drawn.getPixel(x, y)) > 127 } }
        }
        hover("One")
        val frames = List(30) { wait(16).let { corner() } }
        val jumps = frames.zipWithNext { one, next -> one.indices.count { one[it] != next[it] } }
        assertTrue("it never closed", jumps.any { it > 0 })
        assertTrue("the last step is a jump: $jumps", jumps.last { it > 0 } < 40)
        activity.finish()
    }

    private fun find(within: ViewGroup, text: String): View =
        requireNotNull(ArrayList<View>().also { within.findViewsWithText(it, text, View.FIND_VIEWS_WITH_TEXT) }.firstOrNull { it is TextView }) { "no $text" }

    /** Where the menu that [view] is in is, and its size. */
    private fun card(view: View): List<Int> {
        val card = generateSequence(view) { it.parent as? View }.first { it is android.widget.ScrollView }
        return IntArray(2).also(card::getLocationInWindow).toList() + card.width + card.height
    }

    @Test
    fun aSubmenuAfterItsMenuIsPartOfIt() = assertJoined(40f)

    @Test
    fun aSubmenuThatEndsUnderItsMenuIsPartOfIt() = assertJoined(40f, longer = true)

    /** At the window's end, where there is room only before it. */
    @Test
    fun aSubmenuBeforeItsMenuIsPartOfIt() = assertJoined(590f)
}
