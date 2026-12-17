package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The App options panel's choices give way to the live settings (T5.9): clearing them forgets all five
 * and leaves the rest of the session (zoom, learned desktop mode) alone.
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
    fun clearingThePanelChoicesForgetsAllFiveAndKeepsTheRest() {
        val prefs = SessionPrefs(context)
        prefs.userChoice = UaMode.DESKTOP
        prefs.linkMenuChoice = false
        prefs.adBlockingChoice = AdBlocking.ADS
        prefs.darkModeChoice = DarkMode.DARK
        prefs.appBannersChoice = true
        prefs.learnedDesktop = true
        prefs.save(120)

        prefs.clearPanelChoices()

        assertNull(prefs.userChoice)
        assertNull(prefs.linkMenuChoice)
        assertNull(prefs.adBlockingChoice)
        assertNull(prefs.darkModeChoice)
        assertNull(prefs.appBannersChoice)
        assertTrue(prefs.learnedDesktop)
        assertEquals(120, prefs.load())
    }

    @Test
    fun clearingWithNothingChosenWritesNothing() {
        val prefs = SessionPrefs(context)
        prefs.clearPanelChoices()
        val changed = mutableListOf<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> changed += key }
        val shared = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        // On the main thread, SharedPreferences tells its listeners at once rather than posting to it.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            shared.registerOnSharedPreferenceChangeListener(listener)
            prefs.clearPanelChoices()
            shared.unregisterOnSharedPreferenceChangeListener(listener)
        }

        assertEquals(emptyList<String?>(), changed)
    }
}
