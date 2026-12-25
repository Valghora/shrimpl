package com.valghora.shrimpl.webapp

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.shape.MaterialShapeDrawable
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SettingsBackup
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Backing up and restoring the app's settings (docs/TEMPLATE_SPEC.md T5.14): what a backup holds, what
 * Import, Rebuild and Undo do, which files are turned down, the steps, their one height and their slide, and the
 * messages (T3.5). The test stands in for the app around App options and for the system's file picker.
 */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val prefs get() = SessionPrefs(context)
    private val appId get() = WebApp.profile.appId

    private inner class TestApp : AppBackups.App, AppOptions.App {
        val opened = mutableListOf<Pair<String, Bundle>>()
        val named = mutableListOf<String>()
        var picks = 0
        var message: AppMessage? = null
        var step: BackupStep? = null
        override var shrimplInstalled = true
        override val pullsToRefresh = true
        override val options = AppOption.entries.toList()
        override val siteLayout = UaMode.MOBILE
        override val zoom = 100
        override val backups by lazy { AppBackups(context, prefs, this) }

        override fun pickNewFile(name: String) {
            named += name
        }

        override fun pickFile() {
            picks++
        }

        override fun change(changes: LiveChanges) = WebApp.takeLiveSettings(LiveSettings.of(changes.applyTo(WebApp.profile)))

        override fun openShrimpl(method: String, extras: Bundle) {
            opened += method to extras
        }

        override fun tell(message: AppMessage) {
            this.message = message
        }

        override fun ask(step: BackupStep) {
            this.step = step
        }

        override fun refresh() = Unit
        override fun zoomBy(direction: Int) = Unit
    }

    private val app = TestApp()

    @Before
    fun forget() {
        context.deleteSharedPreferences("${appId}_session")
    }

    @After
    fun restore() {
        device.executeShellCommand("wm size reset")
        device.executeShellCommand("wm density reset")
        forget()
    }

    private fun string(id: Int) = context.getString(id)

    // ----- What a backup holds and what a restore does -----

    @Test
    fun aBackupHoldsTheLiveSettingsAndWhatWaits() = withProfile(WebApp.profile.copy(darkMode = DarkMode.DARK)) {
        prefs.waiting = RebuildChanges(name = "Another name")
        app.backups.saveThisApp()
        assertTrue("the file's name", app.named.single().startsWith("${WebApp.profile.name} settings "))
        val file = ByteArrayOutputStream()
        assertTrue(app.backups.saving().write { file })
        val saved = (SettingsBackup.read(file.toString()) as SettingsBackup.Result.Read).of(appId)
        assertEquals(DarkMode.DARK, saved?.live?.darkMode)
        assertEquals("Another name", saved?.rebuild?.name)
    }

    @Test
    fun aFileThatCantBeWrittenSaysSo() {
        assertFalse(app.backups.saving().write { throw IOException("full") })
        app.backups.saved(false)
        assertEquals(string(R.string.backup_not_saved), app.message?.text)
        assertEquals(MessageTone.ERROR, app.message?.tone)
        app.backups.saved(true)
        assertNull("a backup that worked asks for a tap", app.message?.action)
    }

    @Test
    fun importAppliesTheLiveSettingsAndUndoTakesItBack() = withProfile(WebApp.profile.copy(darkMode = DarkMode.LIGHT)) {
        prefs.waiting = RebuildChanges(name = "Waited before")
        val before = WebApp.profile
        val live = LiveChanges(darkMode = DarkMode.DARK, adBlocking = AdBlocking.entries.first { it != before.adBlocking })
        app.backups.restore(AppBackup(appId, live, RebuildChanges(allowCamera = !before.allowCamera)), rebuild = false)
        assertEquals(DarkMode.DARK, WebApp.profile.darkMode)
        assertEquals("the backup doesn't replace what waited", RebuildChanges(allowCamera = !before.allowCamera), prefs.waiting)
        assertTrue("Shrimpl was asked to rebuild", app.opened.isEmpty())

        // Changes made while the message shows aren't the restore's, so they stay.
        val newer = AdBlocking.entries.first { it != before.adBlocking && it != live.adBlocking }
        app.change(LiveChanges(adBlocking = newer))
        prefs.waiting = prefs.waiting.copy(stayConnected = !before.stayConnected)
        requireNotNull(app.message) { "nothing said it was restored" }.onAction()
        assertEquals(before.copy(adBlocking = newer), WebApp.profile)
        assertEquals(RebuildChanges(name = "Waited before", stayConnected = !before.stayConnected), prefs.waiting)
    }

    @Test
    fun rebuildAsksShrimplOnlyWhenSomethingNeedsIt() = withProfile(WebApp.profile) {
        app.backups.restore(AppBackup(appId, LiveChanges(darkMode = DarkMode.DARK)), rebuild = true)
        assertTrue("Shrimpl was asked for a live setting", app.opened.isEmpty())
        assertEquals(string(R.string.backup_restored), app.message?.text)

        val changes = RebuildChanges(allowCamera = !WebApp.profile.allowCamera)
        app.backups.restore(AppBackup(appId, rebuild = changes), rebuild = true)
        val (method, extras) = app.opened.single()
        assertEquals(AppOptionsSync.METHOD_REBUILD, method)
        assertEquals(changes, RebuildChanges.decode(extras.getString(AppOptionsSync.KEY_CHANGES)))
    }

    @Test
    fun aFileIsTurnedDownWithWhatIsWrong() {
        fun errorOf(result: SettingsBackup.Result?): String? {
            app.backups.opened(result)
            return (app.step as BackupStep.Restore).error
        }
        assertEquals(string(R.string.backup_unreadable), errorOf(AppBackups.read { throw IOException("gone") }))
        assertEquals(string(R.string.backup_not_a_backup), errorOf(AppBackups.read { "not one".byteInputStream() }))
        assertEquals(string(R.string.backup_too_new), errorOf(SettingsBackup.Result.TooNew))
        assertEquals(string(R.string.backup_other_app), errorOf(SettingsBackup.Result.Read(listOf(AppBackup("another")))))

        val backup = AppBackup(appId, LiveChanges(darkMode = DarkMode.DARK))
        app.backups.opened(AppBackups.read { SettingsBackup.write(listOf(backup)).byteInputStream() })
        assertEquals(BackupStep.Choose(backup), app.step)
    }

    // ----- The steps and messages on screen -----

    /** Shows App options in a window [width] by [height] dp, runs [block], and closes it. */
    private fun withOptions(width: Int, height: Int, block: (ActivityScenario<MainActivity>, AppOptionsPanel) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            answerPermissionPrompt("^allow$", 5_000)
            device.executeShellCommand("wm density 160")
            device.executeShellCommand("wm size ${width}x$height")
            awaitUntil("the window to be $width by $height dp") {
                var size = 0 to 0
                scenario.onActivity { size = it.window.decorView.width to it.window.decorView.height }
                size == width to height
            }
            lateinit var panel: AppOptionsPanel
            scenario.onActivity { panel = AppOptionsPanel(it, AppOptions(it, prefs, app)) {}.also { options -> options.show() } }
            try {
                block(scenario, panel)
            } finally {
                scenario.onActivity { panel.dismiss() }
            }
        }
    }

    private fun click(name: Int) {
        requireNotNull(device.wait(Until.findObject(optionRow(string(name)).clickable(true)), 10_000)) { "${string(name)} isn't on screen" }.click()
        device.waitForIdle()
    }

    /** The page of the step titled [title], if it shows. Call it on the main thread. */
    private fun page(title: String): View? = shown { ViewCompat.getAccessibilityPaneTitle(it)?.toString() == title }

    /** The height of the step titled [title], from its title to the end of the tallest step. */
    private fun heightOf(title: String): Int {
        var height = 0
        awaitUntil("the $title step") {
            instrumentation.runOnMainSync { height = page(title)?.let { (it.parent as View).height } ?: 0 }
            height > 0
        }
        return height
    }

    /** What shows in the topmost window and [matches], if anything does. Call it on the main thread. */
    private fun shown(matches: (View) -> Boolean): View? {
        fun View.find(): View? =
            if (isShown && matches(this)) this else (this as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).find() } }
        return WindowInspector.getGlobalWindowViews().last().find()
    }

    /** Walks the steps from Back up or restore to a restore, all of one height, and checks what each choice does. */
    private fun assertSteps(scenario: ActivityScenario<MainActivity>, panel: AppOptionsPanel) {
        click(R.string.backup_title)
        val height = heightOf(string(R.string.backup_title))
        click(R.string.backup_save)
        assertEquals("Backup's height", height, heightOf(string(R.string.backup_save)))
        scenario.onActivity {
            val back = requireNotNull(shown { it.contentDescription == string(R.string.action_back) }) { "no back arrow" }
            assertTrue("the back arrow's button is cut off at ${back.left}", back.left >= 0)
            // Shrimpl's sheets and popups are a shade away from Material's dialogs and sheets.
            val color = MaterialColors.getColor(back, com.google.android.material.R.attr.colorSurfaceContainer)
            assertEquals("the step's color", color, (requireNotNull(page(string(R.string.backup_save))).background as ColorDrawable).color)
        }
        click(R.string.backup_multiple_apps)
        awaitUntil("Shrimpl to be asked", 10_000) { app.opened.isNotEmpty() }
        val (method, extras) = app.opened.single()
        assertEquals(AppOptionsSync.METHOD_BACKUP, method)
        assertFalse(extras.getBoolean(AppOptionsSync.KEY_RESTORE))
        assertFalse(extras.getBoolean(AppOptionsSync.KEY_SHRIMPL))

        click(R.string.backup_title)
        click(R.string.backup_restore)
        assertEquals("Restore's height", height, heightOf(string(R.string.backup_restore)))
        // Back goes a step back rather than closing it.
        device.pressBack()
        heightOf(string(R.string.backup_title))
        click(R.string.backup_restore)
        click(R.string.backup_shrimpl)
        awaitUntil("Shrimpl to be asked about its own", 10_000) { app.opened.size == 2 }
        assertTrue(app.opened.last().second.run { getBoolean(AppOptionsSync.KEY_RESTORE) && getBoolean(AppOptionsSync.KEY_SHRIMPL) })

        click(R.string.backup_title)
        click(R.string.backup_restore)
        click(R.string.backup_this_app)
        awaitUntil("a file to be asked for", 10_000) { app.picks == 1 }

        scenario.onActivity { panel.askBackup(BackupStep.Choose(AppBackup(appId, LiveChanges(darkMode = WebApp.profile.darkMode)))) }
        assertEquals("the choice's height", height, heightOf(context.getString(R.string.backup_restore_named, WebApp.profile.name)))
        requireNotNull(device.findObject(By.text(string(R.string.action_cancel)))) { "no Cancel" }.click()
        assertTrue("Cancel didn't close it", device.wait(Until.gone(By.text(string(R.string.action_cancel))), 5_000))
        assertNull("Cancel restored something", app.message)
        scenario.onActivity { panel.askBackup(BackupStep.Choose(AppBackup(appId, LiveChanges(darkMode = WebApp.profile.darkMode)))) }
        click(R.string.backup_import)
        awaitUntil("the restore", 10_000) { app.message?.text == string(R.string.backup_restored) }
    }

    @Test
    fun aPhonesSheetHasOneHeightAtEveryStep() = withOptions(411, 891, ::assertSteps)

    @Test
    fun aLargeWindowsPopupHasOneHeightAtEveryStep() = withOptions(1280, 1000, ::assertSteps)

    /** Material's dialogs are a shade higher than Shrimpl's popups, whose steps would show as a box in one. */
    @Test
    fun aPopupIsTheColorOfItsSteps() = withOptions(1280, 1000) { scenario, _ ->
        click(R.string.backup_title)
        heightOf(string(R.string.backup_title))
        scenario.onActivity {
            val step = requireNotNull(page(string(R.string.backup_title))) { "no step" }.background as ColorDrawable
            val popup = (WindowInspector.getGlobalWindowViews().last().background as InsetDrawable).drawable as MaterialShapeDrawable
            assertEquals(step.color, popup.fillColor?.defaultColor)
        }
    }

    /** How many pixels the step [title] is from where it rests, to the right; null while it doesn't show. */
    private fun away(title: Int): Float? {
        var away: Float? = null
        instrumentation.runOnMainSync { away = page(string(title))?.translationX }
        return away
    }

    /** Where Cancel is on the screen. */
    private fun cancelAt(): List<Int> {
        val at = IntArray(2)
        instrumentation.runOnMainSync { requireNotNull(shown { (it as? MaterialButton)?.text?.toString() == string(R.string.action_cancel) }) { "no Cancel" }.getLocationOnScreen(at) }
        return at.toList()
    }

    /** Where Cancel stays: the window's first frames can come before the navigation bar's inset, which lifts it. */
    private fun cancelAtRest(): List<Int> {
        var at = cancelAt()
        var since = SystemClock.uptimeMillis()
        awaitUntil("Cancel to come to rest", 5_000) {
            val now = cancelAt()
            if (now != at) {
                at = now
                since = SystemClock.uptimeMillis()
            }
            SystemClock.uptimeMillis() - since > 500
        }
        return at
    }

    private fun assertStepsSlide(width: Int, height: Int) = withOptions(width, height) { _, _ ->
        click(R.string.backup_title)
        heightOf(string(R.string.backup_title))
        val cancel = cancelAtRest()
        withAnimatorScale(10) {
            // UiDevice waits for the window to be still, so the clicks here are the views' own.
            instrumentation.runOnMainSync { requireNotNull(shown { it.isClickable && it.contentDescription == string(R.string.backup_save) }).performClick() }
            awaitUntil("Backup on its way in", 3_000) { away(R.string.backup_save)?.let { it > 20f } == true }
            val under = requireNotNull(away(R.string.backup_title)) { "the first step is gone" }
            assertTrue("the first step doesn't drift toward the start: $under", under < 0f && under > -width / 4f)
            assertEquals("Cancel moved", cancel, cancelAt())
            awaitUntil("Backup to arrive", 10_000) { away(R.string.backup_save) == 0f && away(R.string.backup_title) == null }

            fun gesture(move: OnBackPressedDispatcher.() -> Unit) = instrumentation.runOnMainSync {
                requireNotNull(WindowInspector.getGlobalWindowViews().last().findViewTreeOnBackPressedDispatcherOwner()).onBackPressedDispatcher.move()
            }
            fun event(progress: Float) = BackEventCompat(0f, 0f, progress, BackEventCompat.EDGE_LEFT)
            gesture {
                dispatchOnBackStarted(event(0f))
                dispatchOnBackProgressed(event(0.3f))
            }
            val held = requireNotNull(away(R.string.backup_save))
            assertTrue("the back gesture doesn't move the step: $held", held > 20f)
            gesture { dispatchOnBackCancelled() }
            awaitUntil("the step to return", 10_000) { away(R.string.backup_save) == 0f && away(R.string.backup_title) == null }
            gesture {
                dispatchOnBackStarted(event(0f))
                dispatchOnBackProgressed(event(0.3f))
                onBackPressed()
            }
            awaitUntil("the first step to be back", 10_000) { away(R.string.backup_title) == 0f && away(R.string.backup_save) == null }
        }
    }

    /** docs/SHRIMPL_SPEC.md R1.3: in a window too short for them the rows scroll and fade out over Cancel. */
    @Test
    fun aShortWindowsRowsScrollOverCancelWhichStays() = withOptions(800, 360) { _, _ ->
        click(R.string.backup_title)
        click(R.string.backup_save)
        heightOf(string(R.string.backup_save))
        val cancel = cancelAtRest()
        instrumentation.runOnMainSync {
            val scroll = shown { it is FadingScroll } as FadingScroll
            assertTrue("nothing to scroll to", scroll.canScrollVertically(1))
            assertTrue("no fade", scroll.isVerticalFadingEdgeEnabled && scroll.verticalFadingEdgeLength > 0)
            scroll.scrollTo(0, scroll.getChildAt(0).height)
            assertFalse("not at its end", scroll.canScrollVertically(1))
        }
        assertEquals("Cancel moved", cancel, cancelAt())
        requireNotNull(device.findObject(By.text(string(R.string.action_cancel)))) { "no Cancel" }.click()
        assertTrue("Cancel didn't close it", device.wait(Until.gone(By.text(string(R.string.action_cancel))), 5_000))
    }

    @Test
    fun aSheetsStepsSlideWhileCancelStays() = assertStepsSlide(411, 891)

    @Test
    fun aPopupsStepsSlideWhileCancelStays() = assertStepsSlide(1280, 1000)

    @Test
    fun withoutShrimplWhatItDoesIsOffAndSaysWhy() {
        app.shrimplInstalled = false
        withOptions(411, 891) { scenario, panel ->
            scenario.onActivity { panel.askBackup(BackupStep.Backup) }
            for (name in listOf(R.string.backup_multiple_apps, R.string.backup_shrimpl)) {
                val row = requireNotNull(device.wait(Until.findObject(optionRow(string(name))), 10_000)) { "no ${string(name)}" }
                assertFalse("${string(name)} can be selected", row.isEnabled)
                assertTrue("it doesn't say why", row.contentDescription.contains(string(R.string.rebuild_needs_shrimpl)))
            }
            scenario.onActivity { panel.askBackup(BackupStep.Choose(AppBackup(appId))) }
            assertFalse("Rebuild can be selected", requireNotNull(device.wait(Until.findObject(optionRow(string(R.string.backup_rebuild))), 10_000)).isEnabled)
            assertTrue("Import can't be", requireNotNull(device.findObject(optionRow(string(R.string.backup_import)))).isEnabled)
        }
    }

    @Test
    fun aMessageThatStaysGoesWithDismissAndOthersGoByThemselves() = withOptions(411, 891) { scenario, panel ->
        var acted = 0
        scenario.onActivity { panel.tell(AppMessage("Stays", MessageTone.SUCCESS, stays = true) { acted++ }) }
        assertTrue("no message", awaitText("Stays"))
        scenario.onActivity {
            val dismiss = shown { (it as? MaterialButton)?.text?.toString() == string(R.string.action_dismiss) } as MaterialButton
            val hovered = requireNotNull(dismiss.rippleColor).getColorForState(intArrayOf(android.R.attr.state_hovered), 0)
            assertEquals("a pointer over Dismiss shows in its text's color", dismiss.currentTextColor, ColorUtils.setAlphaComponent(hovered, 255))
            assertTrue("a pointer over Dismiss shows nothing", Color.alpha(hovered) > 0)
        }
        Thread.sleep(12_000)
        assertTrue("it went by itself", device.hasObject(By.text("Stays")))
        tapText(string(R.string.action_dismiss))
        assertTrue("Dismiss didn't close it", device.wait(Until.gone(By.text("Stays")), 5_000))
        assertEquals(1, acted)
        scenario.onActivity { panel.tell(AppMessage("Goes", MessageTone.INFO)) }
        assertTrue("no second message", awaitText("Goes"))
        assertTrue("it stayed", device.wait(Until.gone(By.text("Goes")), 15_000))
    }

    @Test
    fun whichRestoreTheAppTookIsKept() {
        assertNull(prefs.restored)
        prefs.restored = 42L
        assertEquals(42L, prefs.restored)
    }
}
