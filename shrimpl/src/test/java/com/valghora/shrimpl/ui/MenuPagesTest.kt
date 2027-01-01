package com.valghora.shrimpl.ui

import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.descendants
import com.valghora.shrimpl.core.MenuAction
import com.valghora.shrimpl.core.MenuPress
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.profile.MenuEntry
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.profile.PressMenu
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.runtime.AppOptions
import com.valghora.shrimpl.runtime.AppOptionsPanel
import com.valghora.shrimpl.runtime.R
import com.valghora.shrimpl.runtime.label
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer

/** docs/TEMPLATE_SPEC.md T5.13: the Menu page of App options while Shrimpl changes the menu, or the window its size, under it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-mdpi")
class MenuPagesTest {
    private val activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.SiteTheme) }.setup().get()
    private var layout = arranged(MenuEntry.submenu("Tools", listOf(MenuEntry(MenuAction.PRINT))))
    private var closed = false

    private val panel = AppOptionsPanel(
        activity,
        AppOptions(
            activity,
            object : AppOptions.App {
                override val profile: Profile get() = TestApps.squoosh.profile.copy(menu = layout)
                override val offersSiteLayout = true
                override val siteLayout = UaMode.MOBILE
                override val zoom = 100
                override val pullsToRefresh = true
                override val shrimplInstalled = true
                override fun zoomBy(direction: Int) = Unit
                override fun change(changes: LiveChanges) {
                    changes.menu?.let { layout = it }
                }
                override fun openShrimpl() = Unit
            },
        ),
    ) { closed = true }

    /** The menu of a link with [first] over what else it has. */
    private fun arranged(first: MenuEntry) = MenuLayout().with(MenuPress.LINK, PressMenu(listOf(first, MenuEntry(MenuAction.COPY_LINK), MenuEntry(MenuAction.APP_OPTIONS))))

    private val lines get() = layout[MenuPress.LINK].entries

    @Before
    fun openTheMenu() {
        panel.show()
        select(R.string.site_menu)
        select(R.string.site_menu_press_link)
    }

    @After
    fun tearDown() = activity.finish()

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

    private val views get() = (WindowInspector.getGlobalWindowViews().last() as ViewGroup).descendants

    private fun shows(text: String) = views.any { it.isShown && (it as? TextView)?.text?.toString() == text }

    private fun find(text: String) = checkNotNull(views.firstOrNull { it.isShown && ((it as? TextView)?.text?.toString() == text || it.contentDescription?.toString() == text) }) { "no $text" }

    private fun select(text: String) {
        generateSequence(find(text)) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()
        idle()
    }

    private fun select(@StringRes text: Int) = select(activity.getString(text))

    private val field get() = views.filterIsInstance<EditText>().firstOrNull()

    /** What Shrimpl's answer does with the page open. */
    private fun answer(now: MenuLayout) {
        layout = now
        panel.refresh()
        idle()
    }

    private fun resize(width: Int) {
        RuntimeEnvironment.setQualifiers("+w${width}dp")
        check(activity.resources.configuration.screenWidthDp == width)
        panel.onConfigurationChanged()
        idle()
    }

    private fun rename() {
        select("Tools")
        select(R.string.site_menu_rename_submenu)
    }

    /** In the sheet and in the popup: the arrow leads to Quick Settings, which are as tall as they were. */
    @Test
    fun menuAndHiddenGoBackToQuickSettings() {
        fun height() = generateSequence(find(activity.getString(R.string.site_app_options))) { it.parent as? View }.first { it.javaClass.simpleName == "Content" }.height
        listOf(411, 1000).forEach { width ->
            resize(width)
            select(R.string.site_menu_back)
            val opened = height()
            listOf(R.string.site_hidden_elements, R.string.site_menu).forEach { page ->
                select(page)
                assertFalse(shows(activity.getString(R.string.site_app_options)))
                select(R.string.site_menu_back)
                assertEquals("at $width", opened, height())
            }
            assertFalse(closed)
            select(R.string.site_menu)
        }
    }

    /** How tall the sheet is in each frame once [act] ran. */
    private fun heights(act: () -> Unit): List<Int> {
        val content = generateSequence(find(activity.getString(R.string.site_menu_press_link))) { it.parent as? View }.first { it.javaClass.simpleName == "Content" }
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        act()
        return List(40) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)).let { content.height } }
    }

    /** T5.13: a taller menu makes the sheet grow into its height, where it used to jump to it. */
    @Test
    fun theSheetGrowsSmoothlyIntoATallerMenu() {
        select(R.string.site_menu_press_empty)
        answer(MenuLayout().with(MenuPress.LINK, PressMenu(MenuLayout.itemsFor(MenuPress.LINK).map(::MenuEntry))))
        val before = heights {}.last()
        val frames = heights { find(activity.getString(R.string.site_menu_press_link)).performClick() }
        assertTrue("the sheet didn't grow: $before to ${frames.last()}", frames.last() > before)
        assertEquals("it went back and forth", frames.sorted(), frames)
        val steps = (listOf(before) + frames).zipWithNext { one, next -> next - one }
        assertTrue("it jumped: $steps", steps.max() < (frames.last() - before) / 2)
    }

    @Test
    fun aSubmenuThatWentTakesItsNamesQuestionWithIt() {
        rename()
        answer(MenuLayout())
        assertEquals(null, field)
        assertTrue(shows(activity.getString(R.string.site_menu_press_empty)))
        assertEquals(MenuLayout(), layout)
    }

    @Test
    fun anotherSubmenuInItsPlaceIsNotShownAsIt() {
        select("Tools")
        assertTrue(shows(activity.getString(MenuAction.PRINT.label)))
        answer(arranged(MenuEntry.submenu("Other", listOf(MenuEntry(MenuAction.RELOAD)))))
        assertTrue("back to the menu", shows("Other") && shows(activity.getString(R.string.site_menu_press_empty)))
    }

    /** The new form covers the question, so it is asked again over it. */
    @Test
    fun aNameIsAskedOnWithWhatWasTypedWhenTheWindowTakesAnotherForm() {
        rename()
        checkNotNull(field).setText("Too")
        resize(1000)
        assertEquals("Too", field?.text?.toString())
        select(R.string.site_action_okay)
        assertEquals("Too", lines.first().name)
        assertTrue("the submenu's page", shows("Too") && shows(activity.getString(MenuAction.PRINT.label)))
    }

    @Test
    fun closingClosesTheQuestionToo() {
        rename()
        panel.dismiss()
        idle()
        assertTrue(closed)
        assertEquals("only the activity is left", 1, WindowInspector.getGlobalWindowViews().size)
    }

    /** An item only another version or a missing plugin has is told, and can be moved and taken out. */
    @Test
    fun anUnavailableItemHasALine() {
        answer(MenuLayout().with(MenuPress.LINK, PressMenu(listOf(MenuEntry(MenuAction.COPY_LINK), MenuEntry("qr/show"), MenuEntry(MenuAction.APP_OPTIONS)))))
        val name = activity.getString(R.string.site_menu_unavailable)
        assertEquals("in red", 0xFF8C1D18.toInt(), (find(name) as TextView).currentTextColor)
        select(activity.getString(R.string.site_menu_move_named, name))
        select(R.string.site_menu_move_up)
        assertEquals("qr/show", lines.first().id)
        select(activity.getString(R.string.site_menu_remove_named, name))
        assertEquals(listOf(MenuAction.COPY_LINK, MenuAction.APP_OPTIONS), lines.map { it.action })
    }

    /** The drag ends where the row was last, and the new page has that order. */
    @Test
    fun aDragThatTheWindowsNewFormEndsIsKept() {
        // A drag goes on from frame to frame, which would else follow each other without time passing.
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        ShadowChoreographer.setPaused(true)
        val handle = find(activity.getString(R.string.site_menu_move_named, activity.getString(MenuAction.COPY_LINK.label)))
        val rows = generateSequence(handle) { it.parent as? View }.first { it.javaClass.simpleName == "MenuRows" } as ViewGroup
        val row = generateSequence(handle) { it.parent as? View }.first { it.parent === rows }
        val origin = IntArray(2).also(rows::getLocationOnScreen)
        val x = handle.left + handle.width / 2f
        val y = row.top + row.height / 2f
        fun touch(action: Int, y: Float) {
            val event = MotionEvent.obtain(0, 0, action, x, y + origin[1], 0).apply { offsetLocation(0f, -origin[1].toFloat()) }
            rows.dispatchTouchEvent(event)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        }
        touch(MotionEvent.ACTION_DOWN, y)
        touch(MotionEvent.ACTION_MOVE, y - 30)
        touch(MotionEvent.ACTION_MOVE, y - 200)
        resize(1000)
        assertEquals("the move is lost", MenuAction.COPY_LINK, lines.first().action)
        val shown = views.filter { it.isShown }.mapNotNull { it.contentDescription?.toString() }.filter { it.startsWith(activity.getString(R.string.site_menu_move_named, "")) }.toList()
        assertEquals("the new page has the old order", activity.getString(R.string.site_menu_move_named, activity.getString(MenuAction.COPY_LINK.label)), shown.first())
    }
}
