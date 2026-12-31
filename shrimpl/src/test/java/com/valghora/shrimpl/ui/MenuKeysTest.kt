package com.valghora.shrimpl.ui

import android.content.res.Configuration
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.PopupWindow
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.descendants
import com.valghora.shrimpl.core.profile.WidgetColors
import com.valghora.shrimpl.runtime.ContextMenuPopup
import com.valghora.shrimpl.runtime.R
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer

/** docs/TEMPLATE_SPEC.md T5.5: submenus with the keyboard and the pointer, and a window that changes size under a menu. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w600dp-h500dp-mdpi")
class MenuKeysTest {
    private val activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.SiteTheme) }.setup().get()
    private lateinit var popup: PopupWindow

    private fun item(name: String) = ContextMenuPopup.Item(null, name) {}

    private val tools = ContextMenuPopup.Submenu(
        null, "Tools",
        listOf(ContextMenuPopup.Buttons(WidgetColors.THEME, listOf("Back", "Forward").map { ContextMenuPopup.Button(R.drawable.site_ic_back, it, enabled = true) {} }), item("Print"), item("Reload")),
    )

    @After
    fun tearDown() = activity.finish()

    private fun show() {
        popup = ContextMenuPopup.show(activity.window.decorView, 40f, 60f, listOf(item("One"), tools, item("Two")))
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

    private val board get() = WindowInspector.getGlobalWindowViews().last() as ViewGroup

    /** As the window hands on [keys]: what the menu leaves to it moves the focus. */
    private fun press(vararg keys: Int) = keys.forEach { key ->
        val moves = mapOf(KeyEvent.KEYCODE_DPAD_LEFT to View.FOCUS_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT to View.FOCUS_RIGHT)[key]
        val used = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { KeyEvent(it, key) }.map { board.dispatchKeyEventPreIme(it) || board.dispatchKeyEvent(it) }
        if (moves != null && !used.first()) board.findFocus()?.focusSearch(moves)?.requestFocus()
        idle()
    }

    private fun name(view: View?): String? = view?.contentDescription?.toString() ?: (view as? ViewGroup)?.descendants?.filterIsInstance<TextView>()?.firstOrNull()?.text?.toString()

    private val focused get() = name(board.findFocus())

    private fun row(text: String): View? = board.descendants.firstOrNull { it.isClickable && it.isFocusable && name(it) == text }

    private fun focusOn(text: String) = checkNotNull(row(text)) { "no $text" }.requestFocus()

    private fun hover(text: String) {
        val over = MotionEvent.obtain(0, 0, MotionEvent.ACTION_HOVER_ENTER, 5f, 5f, 0).apply { source = InputDevice.SOURCE_MOUSE }
        checkNotNull(row(text)).dispatchGenericMotionEvent(over)
        idle()
    }

    @Test
    fun rightAndEnterOpenASubmenuBesideItsMenuAndGoIntoIt() {
        show()
        assertEquals("One", focused)
        listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_ENTER).forEach { key ->
            focusOn("Tools")
            press(key)
            assertEquals("Back", focused)
            assertTrue("the menu stays", row("One") != null)
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals("Forward", focused)
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("between a widget's buttons", "Back", focused)
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("Tools", focused)
            assertEquals(null, row("Print"))
        }
    }

    /** The widget over it is no neighbor of an item. */
    @Test
    fun leftClosesASubmenuFromAnyOfItsItems() {
        show()
        focusOn("Tools")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        focusOn("Reload")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Tools", focused)
        assertEquals(null, row("Print"))
    }

    @Test
    fun escClosesTheSubmenuFirst() {
        show()
        focusOn("Tools")
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_ESCAPE)
        assertEquals("Tools", focused)
        assertTrue(popup.isShowing)
    }

    /** Where a submenu has no room beside its menu it takes its place, and the focus goes there and back. */
    @Test
    @Config(qualifiers = "w200dp-h500dp-mdpi")
    fun inTheMenusPlaceTheFocusGoesAlong() {
        show()
        focusOn("Tools")
        press(KeyEvent.KEYCODE_ENTER)
        assertEquals(null, row("One"))
        assertEquals("${activity.getString(R.string.site_menu_back)}, Tools", focused)
        focusOn("Reload")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Tools", focused)
    }

    @Test
    @Config(qualifiers = "w200dp-h500dp-mdpi")
    fun theArrowOverASubmenuGoesBackToItsMenu() {
        show()
        checkNotNull(row("Tools")).performClick()
        idle()
        checkNotNull(row("${activity.getString(R.string.site_menu_back)}, Tools")).performClick()
        idle()
        assertTrue(row("One") != null)
        assertEquals(null, row("Print"))
    }

    /** One that closes still shows for a moment, and nothing in it can be reached. */
    @Test
    fun aSubmenuOpenedAgainWhileItClosesIsThereOnce() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        show()
        focusOn("Tools")
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        board.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
        assertFalse("the one that closes takes the focus", checkNotNull(row("Print")).requestFocus())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("Back", focused)
        assertEquals(1, board.descendants.count { it.isClickable && it.isFocusable && name(it) == "Print" })
    }

    @Test
    fun pointingAtAnotherItemClosesTheSubmenu() {
        show()
        hover("Tools")
        assertTrue(row("Print") != null)
        hover("Two")
        assertEquals(null, row("Print"))
    }

    @Test
    fun aWindowOfAnotherSizeClosesTheMenu() {
        show()
        board.dispatchConfigurationChanged(Configuration(activity.resources.configuration).apply { screenWidthDp = 400 })
        assertFalse(popup.isShowing)
    }
}
