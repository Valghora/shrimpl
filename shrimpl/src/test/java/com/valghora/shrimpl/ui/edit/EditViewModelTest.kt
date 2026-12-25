package com.valghora.shrimpl.ui.edit

import android.os.Looper
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Saving live settings from the edit page (R11.10), without the page. */
@RunWith(RobolectricTestRunner::class)
class EditViewModelTest {
    private val container get() = TestApps.app.container
    private val model by lazy { EditViewModel(container, TestApps.example.appId) }

    @Before
    fun setUp() = TestApps.save()

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    /** Turns on Dark mode and saves it. */
    private fun saveDarkMode() {
        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(darkMode = DarkMode.DARK)))
        model.saveLive()
    }

    @Test
    fun aLiveSettingIsSavedToTheRecord() {
        saveDarkMode()
        await("the save") { container.store.get(TestApps.example.appId)?.profile?.darkMode == DarkMode.DARK && !model.dirty.value }
        assertEquals(null, model.messages.current)
    }

    /** With full storage Shrimpl says so and goes on, with the edits still there to save again. */
    @Test
    fun editsThatCantBeWrittenStayOnThePage() {
        TestApps.failWrites(TestApps.example)
        saveDarkMode()
        await("the message") { model.messages.current != null }
        assertEquals(Tone.ERROR, model.messages.current?.tone)
        assertEquals(TestApps.string(R.string.edit_not_saved), model.messages.current?.text?.invoke(TestApps.app.resources))
        await("Save to be offered still") { model.dirty.value }
        assertFalse("saved after all", container.store.get(TestApps.example.appId)?.profile?.darkMode == DarkMode.DARK)
    }
}
