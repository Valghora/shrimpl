package com.valghora.shrimpl.ui.backup

import android.content.pm.ShortcutManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.valghora.shrimpl.BothStores
import com.valghora.shrimpl.NeedsBuilder
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.BackendKey
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.backend.Wording
import com.valghora.shrimpl.core.records.AppBackup
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.RebuildChanges
import com.valghora.shrimpl.core.records.SettingsBackup
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.home.signedWithOtherKey
import com.valghora.shrimpl.ui.sign
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The backup page's state without the page (docs/SHRIMPL_SPEC.md R11.12): writes that fail, answers that come late,
 * apps that need Fix, and Shrimpl's process ending.
 */
@RunWith(RobolectricTestRunner::class)
@Category(BothStores::class)
class BackupViewModelTest {
    private val app get() = TestApps.app
    private val file = Uri.parse("content://documents/backup")
    private val saved = SavedStateHandle()
    private val model by lazy { BackupViewModel(app.container, app.contentResolver, saved) }

    /** What [file] holds. */
    private val backup = SettingsBackup.write(
        listOf(TestApps.example, TestApps.squoosh).map { AppBackup(it.appId, LiveChanges(darkMode = DarkMode.DARK), RebuildChanges(allowCamera = true)) },
    ).toByteArray()

    /** Example and Squoosh are both installed, and the file makes both dark and lets both use the camera. */
    @Before
    fun setUp() {
        TestApps.save()
        TestApps.install(TestApps.squoosh)
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) { ByteArrayInputStream(backup) }
    }

    private fun idle(times: Int = 1) = repeat(times) {
        shadowOf(Looper.getMainLooper()).idle()
        Thread.sleep(10)
    }

    private fun await(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out: $what" }
            idle()
        }
    }

    /**
     * A read that is under way from [begun] until [finish]. Left to itself, a read is sometimes done before the page
     * is left, or not started, and then it isn't late.
     */
    private inner class LateRead {
        private val started = CountDownLatch(1)
        private val go = CountDownLatch(1)

        fun <T> read(work: () -> T): T {
            started.countDown()
            check(go.await(5, TimeUnit.SECONDS)) { "the read was never let go" }
            return work()
        }

        fun begun() = assertTrue("the read never started", started.await(5, TimeUnit.SECONDS))

        fun finish() {
            go.countDown()
            idle(times = 50)
        }
    }

    private fun record(id: String) = requireNotNull(app.container.store.get(id))

    private fun messageText() = model.messages.current?.text?.invoke(app.resources)

    /** Goes on from Settings to back up or restore [of]. */
    private fun BackupViewModel.open(restore: Boolean, of: BackupOf) {
        start(appId = null)
        choose(restore)
        chooseWhich(of)
    }

    /** Opens a restore of [apps], or of the file as it is, up to the list, which it returns. */
    private fun openRestore(vararg apps: AppBackup): List<BackupStep.App> {
        if (apps.isNotEmpty()) shadowOf(app.contentResolver).registerInputStreamSupplier(file) { ByteArrayInputStream(SettingsBackup.write(apps.toList()).toByteArray()) }
        model.open(restore = true, BackupOf.APPS)
        model.picked(file)
        await("the list") { model.steps.value.lastOrNull() is BackupStep.Apps }
        return (model.steps.value.last() as BackupStep.Apps).apps
    }

    /** Opens a restore of the file, up to what to do with both apps. */
    private fun restoreBoth() {
        openRestore()
        next()
    }

    /** Goes on from the list to what to do with the apps, which a build without the builder doesn't ask: there it restores them. */
    private fun next() {
        model.next()
        if (app.container.backends.builder != null) await("what to do") { model.steps.value.last() is BackupStep.Restore }
    }

    private fun import() {
        next()
        if (app.container.backends.builder != null) model.restore(rebuild = false)
        await("the message") { model.messages.current != null }
    }

    /** The settings of an app that isn't on this device, which [backend] made. */
    private fun newApp(id: String, backend: BackendRef, host: String = "$id.invalid") =
        AppBackup(id, rebuild = RebuildChanges(name = "New $id", startUrl = "https://$host/", internalDomains = listOf(host)), backend = backend, plugins = mapOf("a" to "b"))

    @Test
    fun aRestoreThatCantBeWrittenStopsAndSaysHowFarItGot() {
        TestApps.failWrites(TestApps.squoosh)
        openRestore()
        import()
        assertEquals(Tone.ERROR, model.messages.current?.tone)
        assertEquals(TestApps.string(R.string.backup_restore_stopped, 1, 2), messageText())
        assertEquals(DarkMode.DARK, record("example").profile.darkMode)
        assertEquals(TestApps.squoosh, record("squoosh"))
    }

    /** An app in a window of Shrimpl's (R16) is listed though nothing is installed, and has its settings at once. */
    @Test
    fun anAppInAWindowIsBackedUpWithItsIconAndRestored() {
        val picture = IconRecord.image(maskable = true, origin = "Photo", file = IconOptions.CUSTOM_IMAGE)
        // The letter is what the list draws: Robolectric can't decode a picture without its native graphics.
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('N'), custom = picture)
        val notes = TestApps.example.copy(profile = TestApps.example.profile.copy(name = "Notes", appId = "notes"), icons = icons)
        runBlocking { app.container.store.save(TestApps.window(notes), mapOf(IconOptions.CUSTOM_IMAGE to byteArrayOf(1, 2))) }
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        model.open(restore = false, BackupOf.APPS)
        await("the list") { model.steps.value.lastOrNull() is BackupStep.Apps }
        model.select(setOf("notes"))
        model.save(file)
        await("the message") { model.messages.current != null }
        val saved = (SettingsBackup.read(written.toString()) as SettingsBackup.Result.Read).apps.single()
        assertEquals(BackendRef.SITE_WINDOW to icons, saved.backend to saved.icon?.icons)
        assertEquals("AQI=", saved.icon?.pictures?.get(IconOptions.CUSTOM_IMAGE))

        model.messages.current?.let(model.messages::dismiss)
        openRestore(saved.copy(rebuild = saved.rebuild.copy(allowCamera = true)))
        import()
        assertTrue(record("notes").profile.allowCamera)
        assertNull("there is nothing to build", record("notes").waiting)
    }

    /** R16.7: a file from anywhere can't have a window open the local network, as the edit page can't. */
    @Test
    fun noWindowOpensTheLocalNetwork() {
        app.container.siteWindowBackend.keepsSitesApart = { true }
        runBlocking { listOf(TestApps.example, TestApps.squoosh).forEach { app.container.store.save(TestApps.window(it), emptyMap()) } }
        fun moved(id: String, host: String) = AppBackup(id, rebuild = RebuildChanges(startUrl = "https://$host/", internalDomains = listOf(host)))
        val listed = openRestore(
            moved("example", "192.168.1.1"),
            moved("squoosh", "elsewhere.invalid"),
            newApp("router", BackendRef.SITE_WINDOW, host = "192.168.1.1"),
        )
        assertEquals(listOf("squoosh" to BackupStep.Move("squoosh.example", "elsewhere.invalid")), listed.map { it.appId to it.move })
    }

    /** An app the file has and this device doesn't is added, as what made it, or in a window where nothing builds. No launcher is asked for a shortcut. */
    @Test
    fun anAppThatIsMissingIsAdded() {
        app.container.siteWindowBackend.keepsSitesApart = { true }
        val builds = app.container.backends.builder != null
        val listed = openRestore(newApp("notes", BackendRef.SITE_WINDOW), newApp("chat", BackendRef.APK_BUILDER), AppBackup("example"), AppBackup("nowhere"))
        assertEquals(listOf("example" to false, "chat" to true, "notes" to true), listed.map { it.appId to it.isNew })
        assertEquals("only the one that was an app of the device's", listOf("chat").filterNot { builds }, listed.filter { it.opensInWindow }.map { it.appId })
        import()
        assertEquals(app.resources.getQuantityString(R.plurals.backup_restored, 3, 3), messageText())
        val (notes, chat) = record("notes") to record("chat")
        assertEquals(BackendRef.SITE_WINDOW to if (builds) BackendRef.APK_BUILDER else BackendRef.SITE_WINDOW, notes.backend to chat.backend)
        assertEquals(listOf(false, builds), listOf(notes, chat).map { it.windowKey == null })
        assertEquals("New notes" to mapOf("a" to "b"), notes.profile.name to notes.plugins)
        assertEquals("a shortcut was asked for", emptyList<Any>(), app.getSystemService(ShortcutManager::class.java).pinnedShortcuts)
    }

    /** One that a plugin made waits for that plugin as the native app it was, and the end says once what is missing. A debug build of it will do. */
    @Test
    fun anAppWaitsForThePluginThatMadeIt() {
        app.container.siteWindowBackend.keepsSitesApart = { true }
        val ref = BackendRef("plugin", "org.example", packageName = "org.example", certificate = "aa")
        val chat = newApp("chat", ref).copy(pluginName = "Builder\u202E")
        val listed = openRestore(chat, newApp("notes", BackendRef.SITE_WINDOW), AppBackup("example"))
        val needs = BackupStep.Needs(ref, "Builder", isInstalled = false, tooNew = false)
        assertEquals(mapOf("example" to null, "chat" to needs, "notes" to null), listed.associate { it.appId to it.needs })
        import()
        assertEquals("${app.resources.getQuantityString(R.plurals.backup_restored, 3, 3)}. ${app.resources.getQuantityString(R.plurals.backup_restored_plugin, 1, 1, "Builder")}", messageText())
        assertTrue(requireNotNull(model.messages.current).stays)
        val its = app.container.backends.of(record("chat"))
        assertEquals(Triple(ref, "Builder" to Away.Why.GONE, true), Triple(its.ref, its.away?.let { it.name to it.why }, its.installsApps))

        // Its name goes into the next backup too, and the app to the plugin once that is there.
        val other = ref.copy(certificate = "bb")
        app.container.backends.plug(listOf(Plugged(other)))
        model.messages.current?.let(model.messages::dismiss)
        val later = openRestore(chat.copy(appId = "mail"))
        assertEquals(listOf(null to false), later.map { it.needs to it.opensInWindow })
        import()
        assertEquals(other, record("mail").backend)
    }

    /** An app that its plugin made and that is still installed is that app, with its sign-ins, whether the plugin is allowed before the restore or after. */
    @Test
    fun anInstalledAppOfAPluginIsntNew() {
        val ref = BackendRef("plugin", "org.example", packageName = "org.example", certificate = "aa")
        TestApps.installApk(TestApps.example.profile.copy(name = "Chat", appId = "chat"), number = 7, signer = signedBy(1, 2, 3))
        val signer = requireNotNull(app.container.recovery.recover("chat")).record.signerFingerprint
        val other = ref.copy(id = "org.other", packageName = "org.other")
        for ((order, before) in listOf("allowed first" to listOf(ref), "allowed later" to emptyList(), "another one is allowed" to listOf(other))) {
            app.container.backends.plug(before.map { Plugged(it, signer.takeIf { _ -> it == ref } ?: "CC") })
            val chat = newApp("chat", ref).copy(pluginName = "Builder")
            assertEquals(order, listOf(false), openRestore(chat).map { it.isNew })
            import()
            if (before.isEmpty()) assertEquals(order, "Builder", app.container.backends.of(record("chat")).away?.name)
            app.container.backends.plug(listOf(Plugged(ref, signer)))
            runBlocking { app.container.recovery.adopt() }
            assertEquals(order, Triple(ref, 7, signer), record("chat").let { Triple(it.backend, it.buildNumber, it.signerFingerprint) })
            assertTrue("$order: its key is the plugin's", record("chat").trusted(signer))
            assertFalse("$order: Fix would remove its sign-ins", signedWithOtherKey(record("chat"), app.container.backends.keys()[ref], installed = signer))
            model.messages.current?.let(model.messages::dismiss)
            runBlocking { app.container.store.delete("chat") }
        }
        val unknown = TestApps.example.copy(signerFingerprint = "")
        assertEquals("what is installed counts where the record says nothing", false to true, SigningKeyCheck.Read(signer).let { signedWithOtherKey(unknown, it, signer) to signedWithOtherKey(unknown, it, "CC") })
    }

    private fun signedBy(vararg certificate: Byte) = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(certificate))) }

    /** R12.8: a plugin that makes apps takes those of the APK builder that this Shrimpl doesn't have, which would be web apps without it. */
    @Test
    fun aPluginTakesTheAppsOfTheMissingBuilder() {
        if (app.container.backends.builder != null) return
        app.container.siteWindowBackend.keepsSitesApart = { true }
        val ref = BackendRef("plugin", "org.example", packageName = "org.example", certificate = "aa")
        app.container.backends.plug(listOf(Plugged(ref)))
        assertEquals(listOf(false), openRestore(newApp("chat", BackendRef.APK_BUILDER)).map { it.opensInWindow })
        import()
        assertEquals(ref, record("chat").backend)
    }

    /** What only a later Shrimpl can have isn't turned into something else. */
    @Test
    fun anAppOfSomethingUnknownIsLeftOut() {
        openRestore(AppBackup("example"), newApp("chat", BackendRef("included", "hologram")))
        import()
        assertEquals("${app.resources.getQuantityString(R.plurals.backup_restored, 1, 1)}. ${app.resources.getQuantityString(R.plurals.backup_unreadable_apps, 1, "New chat")}", messageText())
        assertNull(app.container.store.get("chat"))
    }

    /** A builder that is there, as a plugin that the user has allowed. */
    private inner class Plugged(override val ref: BackendRef, signer: String? = null) : BuildingBackend by app.container.backends.builder(ref) {
        override val away: Away? = null
        override val key = object : BackendKey {
            override val isCopied = true
            override val keptBy: Wording = { "Builder" }

            override fun fingerprint() = signer
        }
    }

    /** R16.4: what this device can't open isn't added, and the message says why. */
    @Test
    fun aWindowIsNotAddedWhereNoneOpens() {
        app.container.siteWindowBackend.keepsSitesApart = { false }
        assertEquals(listOf("example"), openRestore(newApp("notes", BackendRef.SITE_WINDOW), AppBackup("example")).map { it.appId })
        import()
        assertEquals("${app.resources.getQuantityString(R.plurals.backup_restored, 1, 1)}. ${TestApps.string(R.string.web_apps_unsupported)}", messageText())
    }

    /** With no list and nothing to build, only a new address is worth a question. */
    @Test
    fun oneAppAsksWhereThereIsSomethingToAsk() {
        val builds = app.container.backends.builder != null
        fun restore(startUrl: String?) {
            val change = AppBackup("example", LiveChanges(darkMode = DarkMode.DARK), RebuildChanges(startUrl = startUrl, internalDomains = listOf("example.example", "moved.invalid")))
            shadowOf(app.contentResolver).registerInputStreamSupplier(file) { ByteArrayInputStream(SettingsBackup.write(listOf(change)).toByteArray()) }
            model.start(appId = "example")
            model.choose(restore = true)
            model.chooseWhich(BackupOf.THIS_APP)
            model.picked(file)
            await("the end") { model.messages.current != null || model.steps.value.lastOrNull() is BackupStep.Restore }
        }
        restore("https://moved.invalid/")
        val step = model.steps.value.last() as BackupStep.Restore
        assertEquals(builds to BackupStep.Move("example.example", "moved.invalid"), step.builds to step.app?.move)
        restore("https://example.example/start")
        assertEquals(builds, model.steps.value.lastOrNull() is BackupStep.Restore)
        if (!builds) assertEquals(DarkMode.DARK, record("example").profile.darkMode)
    }

    @Test
    fun anAppThatCantBeReadIsLeftOutAndCounted() {
        val text = backup.decodeToString().replaceFirst("\"dark\"", "{}")
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) { ByteArrayInputStream(text.toByteArray()) }
        openRestore()
        import()
        val count = { text: Int -> app.resources.getQuantityString(text, 1, 1) }
        assertEquals("${count(R.plurals.backup_restored)}. ${count(R.plurals.backup_unread)}", messageText())
        assertEquals(DarkMode.LIGHT to DarkMode.DARK, record("example").profile.darkMode to record("squoosh").profile.darkMode)
    }

    /** R11.7: an app signed with another key can only be fixed, so the rebuild leaves it out and says so. */
    @Test
    @Category(NeedsBuilder::class)
    fun appsThatNeedFixAreLeftOutOfTheRebuild() {
        TestApps.sign(TestApps.example)
        restoreBoth()
        model.restore(rebuild = true)
        await("the question") { model.steps.value.last() is BackupStep.Rebuild }
        assertEquals(BackupStep.Rebuild(count = 1, installs = 0, needFix = 1, asks = true), model.steps.value.last())
    }

    /** R11.14: another Shrimpl's app has to be migrated first, which isn't what Fix does. */
    @Test
    @Category(NeedsBuilder::class)
    fun appsOfAnotherShrimplAreLeftOutOfTheRebuild() {
        TestApps.sign(TestApps.example, TestApps.squoosh)
        TestApps.installApk(TestApps.example.profile, number = 1, builder = "com.valghora.shrimpl.play")
        restoreBoth()
        model.restore(rebuild = true)
        await("the question") { model.steps.value.last() is BackupStep.Rebuild }
        assertEquals(BackupStep.Rebuild(count = 1, installs = 0, needFix = 0, asks = true, needMigrate = 1), model.steps.value.last())
    }

    /** R11.12: one that is in the list and not installed can open another site after the restore, too. */
    @Test
    @Category(NeedsBuilder::class)
    fun anAppThatIsntInstalledSaysItsNewAddress() {
        shadowOf(app.packageManager).deletePackage(TestApps.squoosh.packageName)
        val moved = AppBackup("squoosh", rebuild = RebuildChanges(startUrl = "https://moved.invalid/login", internalDomains = listOf("moved.invalid")))
        val apps = openRestore(moved, newApp("notes", BackendRef.APK_BUILDER))
        assertEquals(
            setOf(Triple("squoosh", BackupStep.Move("squoosh.example", "moved.invalid"), "moved.invalid"), Triple("notes", null, "notes.invalid")),
            apps.map { Triple(it.appId, it.move, it.site) }.toSet(),
        )
    }

    /** A new app has to be installed, which Import leaves to My Apps and Rebuild asks about. */
    @Test
    @Category(NeedsBuilder::class)
    fun aRebuildInstallsWhatIsMissing() {
        TestApps.sign(TestApps.example)
        openRestore(AppBackup("example", rebuild = RebuildChanges(allowCamera = true)), newApp("chat", BackendRef.APK_BUILDER), newApp("notes", BackendRef.SITE_WINDOW))
        next()
        model.restore(rebuild = true)
        await("the question") { model.steps.value.last() is BackupStep.Rebuild }
        assertEquals(BackupStep.Rebuild(count = 1, installs = 1, needFix = 0, asks = true), model.steps.value.last())
    }

    /** R11.6: an installed app that isn't in the list, as after Shrimpl's data was cleared, is itself again and not a new one. */
    @Test
    @Category(NeedsBuilder::class)
    fun anInstalledAppThatIsntListedIsRecovered() {
        TestApps.sign(TestApps.example)
        val chat = TestApps.example.profile.copy(name = "Chat", appId = "chat")
        TestApps.installApk(chat, number = 7)
        val listed = openRestore(AppBackup("chat", LiveChanges(darkMode = DarkMode.DARK)))
        assertEquals(listOf("chat" to false), listed.map { it.appId to it.isNew })
        import()
        assertEquals(7 to DarkMode.DARK, record("chat").let { it.buildNumber to it.profile.darkMode })
        assertTrue("its key isn't Shrimpl's", record("chat").unverified)
    }

    @Test
    @Category(NeedsBuilder::class)
    fun withOnlyAppsThatNeedFixTheSettingsAreRestoredAndNothingIsBuilt() {
        TestApps.sign()
        restoreBoth()
        model.restore(rebuild = true)
        await("the message") { model.messages.current != null }
        val restored = app.resources.getQuantityString(R.plurals.backup_restored, 2, 2)
        assertEquals("$restored. ${app.resources.getQuantityString(R.plurals.backup_restored_fix, 2, 2)}", messageText())
        assertNull("a build started", model.build.state.value)
        assertEquals("the change waits", RebuildChanges(allowCamera = true), record("example").waiting)
    }

    /** The step waiting for the apps was left before they were read. */
    @Test
    fun aListThatComesLateDoesntMoveThePage() {
        val late = LateRead()
        val icon = object : ColorDrawable(Color.BLUE) {
            override fun draw(canvas: Canvas) = late.read { super.draw(canvas) }
        }
        shadowOf(app.packageManager).setApplicationIcon(TestApps.example.packageName, icon)
        model.open(restore = false, BackupOf.APPS)
        late.begun()
        model.back()
        late.finish()
        assertEquals(listOf(BackupStep.Start), model.steps.value)
    }

    @Test
    fun aFileThatIsReadLateDoesntTouchThePageOpenedAfter() {
        val late = LateRead()
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) { late.read { ByteArrayInputStream(backup) } }
        model.open(restore = true, BackupOf.SHRIMPL)
        model.picked(file)
        late.begun()
        model.start(appId = null)
        late.finish()
        assertEquals(listOf(BackupStep.Start), model.steps.value)
        assertNull("the file has no Shrimpl settings, but nobody waits for it", model.messages.current)
    }

    @Test
    fun onePickerIsOpenAtATime() = runBlocking {
        fun asked() = runBlocking { withTimeoutOrNull(200) { model.pickNewFile.first() } }
        model.open(restore = false, BackupOf.APPS)
        await("the list") { model.steps.value.lastOrNull() is BackupStep.Apps }
        model.backUp()
        assertNotNull(asked())
        model.backUp()
        assertNull("a second picker", asked())
        model.save(null)
        model.backUp()
        assertNotNull("after the first closed", asked())
        model.cancel()
        model.open(restore = false, BackupOf.SHRIMPL)
        assertNotNull("a page opened anew asks again", asked())
    }

    /** Shrimpl's process ends on the last step: a new one reads the file again and shows the same steps. */
    @Test
    @Category(NeedsBuilder::class)
    fun everyStepComesBackAfterShrimplsProcessEnds() {
        TestApps.sign(TestApps.example, TestApps.squoosh)
        restoreBoth()
        model.select(setOf("squoosh"))
        model.restore(rebuild = true)
        await("the question") { model.steps.value.last() is BackupStep.Rebuild }

        val restored = BackupViewModel(app.container, app.contentResolver, SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
        await("the same steps") { restored.steps.value.isNotEmpty() }
        fun said(steps: List<BackupStep>) = steps.map { if (it is BackupStep.Apps) it.apps.map(BackupStep.App::appId) to it.selected else it }
        assertEquals(said(model.steps.value), said(restored.steps.value))
        assertEquals(BackupStep.Rebuild(count = 1, installs = 0, needFix = 0, asks = true), restored.steps.value.last())
        assertTrue(restored.back())
        await("one step back") { restored.steps.value.last() is BackupStep.Restore }
    }
}
