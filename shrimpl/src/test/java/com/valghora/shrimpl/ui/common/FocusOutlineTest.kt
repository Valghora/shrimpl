package com.valghora.shrimpl.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.update.Changelog
import com.valghora.shrimpl.data.ThemeSetting
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.theme.ShrimplTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The outline of a scrolling area that has the keyboard focus (docs/SHRIMPL_SPEC.md R1.3): from the first key on, 10 dp in
 * from the sides of what the area is in, and with the 3:1 contrast that WCAG 1.4.11 asks for in both themes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w420dp-h500dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class FocusOutlineTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<ComponentActivity>

    /** By touch the area takes no focus, and a window that is open keeps its mode. */
    @Before
    fun launch() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
    }

    @After
    fun close() = scenario.close()

    private fun show(theme: ThemeSetting = ThemeSetting.DARK, content: @Composable () -> Unit) {
        scenario.onActivity { it.setContent { ShrimplTheme(theme) { Box(Modifier.fillMaxSize().background(sheetColor())) { content() } } } }
        compose.waitForIdle()
    }

    /** The topmost window as it is drawn, a pixel for each dp. */
    private fun drawn(): Bitmap {
        compose.waitForIdle()
        return compose.runOnUiThread {
            val view = WindowInspector.getGlobalWindowViews().last()
            createBitmap(view.width, view.height).also { view.draw(Canvas(it)) }
        }
    }

    /** The window before and after the first key in the area. */
    private fun pressed(): Pair<Bitmap, Bitmap> {
        val area = compose.onNode(hasScrollAction())
        area.requestFocus()
        val before = drawn()
        area.performKeyInput { pressKey(Key.DirectionDown) }
        return before to drawn()
    }

    /** That a line of 2 dp is at [x], [y] now, whose middle is between two pixels, and wasn't before; [out] is where it stands out from. */
    private fun assertLine(name: String, shots: Pair<Bitmap, Bitmap>, x: Int, y: Int, out: Pair<Int, Int>) {
        val (before, after) = shots
        val contrast = ColorUtils.calculateContrast(after[x, y], after[out.first, out.second])
        assertTrue("$name has a contrast of $contrast", contrast >= 3)
        assertTrue("$name is there before a key", ColorUtils.calculateContrast(before[x, y], before[out.first, out.second]) < 1.5)
    }

    @Composable
    private fun Lines() = repeat(30) { Text("Line $it", Modifier.fillMaxWidth().height(40.dp)) }

    private fun assertAPopupsOutline(theme: ThemeSetting) {
        show(theme) { FadingColumn(sheetColor(), Modifier.padding(top = 60.dp, bottom = 80.dp), padding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 16.dp)) { Lines() } }
        val shots = pressed()
        assertLine("the start", shots, 10, 250, 5 to 250)
        assertLine("the end", shots, 409, 250, 415 to 250)
        assertLine("the top, 4 dp over the text", shots, 210, 54, 210 to 50)
        assertLine("the bottom, over the buttons", shots, 210, 419, 210 to 425)
    }

    @Test
    fun aPopupsAreaHasIt() = assertAPopupsOutline(ThemeSetting.DARK)

    @Test
    fun aPopupsAreaHasItInLightToo() = assertAPopupsOutline(ThemeSetting.LIGHT)

    /** A dialog's text is 24 dp in already. */
    @Test
    fun aDialogsAreaHasItAroundTheText() {
        show { Column(Modifier.padding(horizontal = 24.dp, vertical = 60.dp)) { DialogBody { Lines() } } }
        val shots = pressed()
        assertLine("the start", shots, 10, 250, 5 to 250)
        assertLine("the bottom, under the text", shots, 210, 445, 210 to 450)
    }

    /** A sheet's page goes on under its buttons, where nothing of it shows; the outline goes over the fade and ends at them. */
    @Test
    fun inASheetItEndsAtTheButtons() {
        val notes = Changelog.Release("1.0.0", listOf(Changelog.Section("New", List(30) { "Something new, number $it." })))
        show { ChangelogSheet(listOf(notes), "1.0.0") {} }
        val shots = pressed()
        val button = compose.onNode(hasText(string(R.string.action_done)) and hasClickAction()).getUnclippedBoundsInRoot()
        // The button's touch target is 4 dp taller than the button on both sides.
        val end = button.top.value.toInt() - 4
        assertLine("the start", shots, 10, end - 100, 5 to end - 100)
        assertLine("the bottom", shots, 100, end - 1, 100 to end + 2)
        val under = (30..300 step 2).map { shots.second[it, button.top.value.toInt() + 20] }.distinct()
        assertEquals("something shows beside the button", 1, under.size)
    }

    @Test
    fun anEmptyPagesTextHasItToo() {
        show { CenteredEmptyState(buttons = 72.dp) { Column { Lines() } } }
        val shots = pressed()
        assertLine("the start", shots, 10, 250, 5 to 250)
        assertLine("the top", shots, 210, 4, 210 to 1)
        assertLine("the bottom", shots, 210, 500 - 72 - 5, 210 to 500 - 72 - 1)
    }
}
