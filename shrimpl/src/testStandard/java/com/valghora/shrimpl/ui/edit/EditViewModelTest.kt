package com.valghora.shrimpl.ui.edit

import android.os.Looper
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.FakeInstaller
import com.valghora.shrimpl.build.startFix
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.BuildState
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.sign
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Saving and building from the edit page (R11.10, R2.3), without the page. Builds play back through the test tags (R13.2). */
@RunWith(RobolectricTestRunner::class)
class EditViewModelTest {
    private val container get() = TestApps.app.container
    private val model by lazy { EditViewModel(container, TestApps.example.appId) }

    @Before
    fun setUp() = TestApps.save()

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: $what" }
            // A build that plays back waits on the main thread's clock, which stands still by itself.
            shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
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

    /** R11.12: the page shows what a restore left for the next build, which only a build or setting it back takes away. */
    @Test
    fun restoredChangesShowOnThePageAndWaitUntilTheyAreBuiltOrSetBack() {
        TestApps.sign(TestApps.example)
        val waiting = RebuildChanges(allowCamera = true)
        runBlocking { container.store.update(TestApps.example.appId) { it.copy(waiting = waiting) } }
        fun record() = requireNotNull(container.store.get(TestApps.example.appId))
        assertEquals(true, model.draft.value?.form?.allowCamera)
        model.refresh()
        await("the app to be found") { model.installed.value == true }
        assertEquals("nothing is changed yet", false, model.dirty.value)

        saveDarkMode()
        await("the save") { record().profile.darkMode == DarkMode.DARK && !model.dirty.value }
        assertEquals(waiting, record().waiting)
        assertEquals(false, record().profile.allowCamera)

        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(allowMicrophone = true)))
        assertEquals(EditViewModel.SaveKind.REBUILD, model.saveKind())
        model.update(draft.copy(form = draft.form.copy(allowCamera = false)))
        assertEquals("the app has it off already", EditViewModel.SaveKind.LIVE, model.saveKind())
        model.saveLive()
        await("the save") { record().waiting == null && !model.dirty.value }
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

    private fun tagged(tag: String) {
        runBlocking { container.store.update(TestApps.example.appId) { it.copy(profile = it.profile.copy(name = "$tag Example")) } }
    }

    private fun turnCameraOn() {
        val draft = requireNotNull(model.draft.value)
        model.update(draft.copy(form = draft.form.copy(allowCamera = true)))
        await("Save to be offered") { model.dirty.value }
    }

    /** R2.3: Rebuild in the page's menu builds the saved settings, so what isn't saved stays on the page to save. */
    @Test
    fun rebuildKeepsTheChangesThatArentSaved() {
        tagged("update")
        turnCameraOn()
        model.rebuild()
        await("the rebuild") { model.build.state.value is BuildState.Done }
        assertEquals(true, model.draft.value?.form?.allowCamera)
        assertEquals("Save is still offered", true, model.dirty.value)
    }

    @Test
    fun aSaveThatIsBuiltLeavesNothingToSave() {
        tagged("update")
        turnCameraOn()
        model.save()
        await("the build") { model.build.state.value is BuildState.Done }
        await("nothing to be left to save") { !model.dirty.value }
    }

    /** R2.4: Try again after a Save that failed builds the page's changes over the settings the app has by then. */
    @Test
    fun tryAgainAfterASaveKeepsWhatTheAppChangedSince() {
        tagged("fail")
        turnCameraOn()
        model.save()
        await("the failure") { model.build.state.value is BuildState.Failed }
        tagged("fail again")
        await("the page to show the new name") { model.draft.value?.form?.name == "fail again Example" }
        model.build.retry()
        await("the second build") { model.build.state.value is BuildState.Running }
        await("its name") { (model.build.state.value as? BuildState.Running)?.name == "fail again Example" }
        await("the second failure") { model.build.state.value is BuildState.Failed }
        assertEquals("the change is still there to save", true, model.draft.value?.form?.allowCamera)
    }

    /** R11.7: once Fix has uninstalled the app there is nothing left to fix, also when it couldn't be built again. */
    @Test
    fun anAppThatFixLeftUninstalledIsntOfferedFixAgain() {
        model.refresh()
        await("the app to need Fix") { model.installed.value == true && model.otherKey.value }
        FakeKeystore.use {
            model.build.startFix(listOf(BuildOrder.again(TestApps.example)), FakeInstaller { InstallResult.Failure("no") })
            await("the failure") { model.build.state.value is BuildState.Failed }
        }
        await("the page to know that it is gone") { model.installed.value == false && !model.otherKey.value }
    }
}
