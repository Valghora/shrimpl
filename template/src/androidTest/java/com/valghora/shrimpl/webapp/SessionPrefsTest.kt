package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The App options panel's choices give way to the live settings (T5.9): clearing them forgets all four,
 * and the context menu choice older builds' panel made, and leaves the rest of the session (zoom,
 * learned desktop mode) alone. The hidden elements (T5.10) go only when Shrimpl's answer carried them.
 */
@RunWith(AndroidJUnit4::class)
class SessionPrefsTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file get() = "${WebApp.profile.appId}_session"

    @Before
    @After
    fun forget() {
        context.deleteSharedPreferences(file)
    }

    @Test
    fun clearingThePanelChoicesForgetsThemAllAndKeepsTheRest() {
        val prefs = SessionPrefs(context)
        context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().putBoolean(OLD_LINK_MENU, false).commit()
        prefs.userChoice = UaMode.DESKTOP
        prefs.adBlockingChoice = AdBlocking.ADS
        prefs.darkModeChoice = DarkMode.DARK
        prefs.appBannersChoice = true
        prefs.pullToRefreshChoice = false
        prefs.hiddenElementsChoice = listOf(HiddenElement("#banner", "Banner"))
        prefs.learnedDesktop = true
        prefs.save(120)

        prefs.clearPanelChoices(hiddenElements = true)

        assertNull(prefs.userChoice)
        assertFalse(context.getSharedPreferences(file, Context.MODE_PRIVATE).contains(OLD_LINK_MENU))
        assertNull(prefs.adBlockingChoice)
        assertNull(prefs.darkModeChoice)
        assertNull(prefs.appBannersChoice)
        assertNull(prefs.pullToRefreshChoice)
        assertNull(prefs.hiddenElementsChoice)
        assertTrue(prefs.learnedDesktop)
        assertEquals(120, prefs.load())
    }

    @Test
    fun anAnswerWithoutHiddenElementsKeepsTheAppsOwn() {
        val prefs = SessionPrefs(context)
        val hidden = listOf(HiddenElement("#banner", "Banner"), HiddenElement("div.promo > a", "Promo"))
        prefs.hiddenElementsChoice = hidden
        prefs.adBlockingChoice = AdBlocking.ADS

        prefs.clearPanelChoices(hiddenElements = false)

        assertNull(prefs.adBlockingChoice)
        assertEquals(hidden, prefs.hiddenElementsChoice)
    }

    @Test
    fun anEmptyListIsAChoiceToo() {
        val prefs = SessionPrefs(context)
        assertNull(prefs.hiddenElementsChoice)
        prefs.hiddenElementsChoice = emptyList()
        assertEquals(emptyList<HiddenElement>(), prefs.hiddenElementsChoice)
        prefs.hiddenElementsChoice = null
        assertNull(prefs.hiddenElementsChoice)
    }

    @Test
    fun clearingWithNothingChosenWritesNothing() {
        val prefs = SessionPrefs(context)
        prefs.clearPanelChoices(hiddenElements = true)
        val changed = mutableListOf<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> changed += key }
        val shared = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        // On the main thread, SharedPreferences tells its listeners at once rather than posting to it.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            shared.registerOnSharedPreferenceChangeListener(listener)
            prefs.clearPanelChoices(hiddenElements = true)
            shared.unregisterOnSharedPreferenceChangeListener(listener)
        }

        assertEquals(emptyList<String?>(), changed)
    }

    private companion object {
        /** The key under which older builds kept the panel's context menu choice. */
        const val OLD_LINK_MENU = "link_menu"
    }
}
