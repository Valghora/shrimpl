package com.valghora.shrimpl.webapp

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.HiddenElement
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.runtime.SessionPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What App options changed (docs/TEMPLATE_SPEC.md T5.8) is kept as it was made and forgotten as a
 * whole, apart from the rest of the session (zoom, learned desktop mode).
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
    fun forgettingWhatWasChosenKeepsTheRest() {
        val prefs = SessionPrefs(context)
        val choices = LiveChanges(adBlocking = AdBlocking.ADS, darkMode = DarkMode.DARK, hiddenElements = listOf(HiddenElement("#banner", "Banner")))
        prefs.liveChoices = choices
        prefs.userChoice = UaMode.DESKTOP
        prefs.learnedDesktop = true
        prefs.save(120)
        assertEquals(choices.copy(userAgentMode = UaMode.DESKTOP), SessionPrefs(context).liveChoices)

        prefs.liveChoices = LiveChanges()

        assertNull(prefs.userChoice)
        assertTrue(prefs.learnedDesktop)
        assertEquals(120, prefs.load())
    }

    @Test
    fun anEmptyListIsAChoiceToo() {
        val prefs = SessionPrefs(context)
        assertNull(prefs.liveChoices.hiddenElements)
        prefs.liveChoices = LiveChanges(hiddenElements = emptyList())
        assertEquals(emptyList<HiddenElement>(), prefs.liveChoices.hiddenElements)
    }

    @Test
    fun forgettingNothingWritesNothing() {
        val prefs = SessionPrefs(context)
        val changed = mutableListOf<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> changed += key }
        val shared = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        // On the main thread, SharedPreferences tells its listeners at once rather than posting to it.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            shared.registerOnSharedPreferenceChangeListener(listener)
            prefs.liveChoices = LiveChanges()
            shared.unregisterOnSharedPreferenceChangeListener(listener)
        }

        assertEquals(emptyList<String?>(), changed)
    }
}
