package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.IInterface
import android.os.ParcelFileDescriptor
import android.os.Process
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBinder
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The two sides of the connection with a small plugin between them, as its author would write one (docs/SHRIMPL_SPEC.md R17.3 to R17.6). */
@RunWith(RobolectricTestRunner::class)
class PluginServiceTest {
    private val app = RuntimeEnvironment.getApplication()

    /** What the plugin under test does with its work and its settings. */
    companion object {
        var work: suspend (SiteJob) -> Unit = {}
        var saved: Pair<String, String>? = null
        val known = Caller("com.example.shrimpl", PluginManifest.sha256(byteArrayOf(1, 2, 3)))
    }

    class TestPlugin : PluginService() {
        override val callers = listOf(known)
        override val maker = object : AppMaker {
            override suspend fun info() = MakerInfo(setOf(SiteSetting.CAMERA), version = 4, signer = SIGNER, keyCopied = false, localNetwork = false, asks = true)
            override suspend fun work(job: SiteJob) = Companion.work(job)
        }
        override val settings = object : PluginSettings {
            private val section = Section("Group", SectionIcon.KEY)

            override suspend fun list() = listOf(
                PluginSetting("s", "Switch", SettingKind.Switch(on = true), detail = "Line\none", section = section),
                PluginSetting("c", "Choice", SettingKind.Choice("b", listOf("a" to "A", "b" to "B")), section = section, enabled = false),
                PluginSetting("n", "Note", SettingKind.Note(copy = "whole", copyLabel = "Copy all")),
                PluginSetting("b", "Button", SettingKind.Button("Clear", Question("Clear it?", "It goes\n\nFor good", "Clear"))),
                PluginSetting("w", "Export", SettingKind.SaveFile("key.p12", "application/x-pkcs12", Password("Password", "Type it", 8))),
                PluginSetting("r", "Import", SettingKind.OpenFile(listOf("text/plain"), Password("Password", "Type it", action = "Import"))),
                PluginSetting("i", "No copy", SettingKind.Card("Export", "w")),
                PluginSetting("p", "Page", SettingKind.Page(question(this@TestPlugin))),
            )

            override suspend fun set(key: String, value: String) = if (value == "bad") SettingResult.Failed("No") else SettingResult.Done().also { saved = key to value }
            override suspend fun press(key: String) = when (key) {
                "yes" -> SettingResult.Nothing("Nothing to do")
                "todo" -> TODO()
                else -> error("broken")
            }
            override suspend fun save(key: String, file: OutputStream, password: CharArray?) =
                SettingResult.Done("Saved", toDo = true).also { file.write("$key ${password?.concatToString()}".toByteArray()) }
            override suspend fun open(key: String, file: InputStream, password: CharArray?) =
                SettingResult.Ask(Question("Replace it?", file.readBytes().decodeToString() + password?.concatToString(), "Replace"), "yes")
        }
    }

    private val service = Robolectric.setupService(TestPlugin::class.java)
    private val shrimpl = PluginClient(service.connection(), 5.seconds)

    @After
    fun tearDown() {
        Jobs.endProcess()
        work = {}
        saved = null
    }

    private fun site(id: String, action: SiteAction = SiteAction.MAKE) = Site(
        id, action, "Name $id", "https://$id.example/", SiteSettings.of("""{"camera":true,"domains":["a","b"],"microphone":"yes","new":{"x":1}}"""),
        SiteApp("app.$id", 7), SiteIcon(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3), byteArrayOf(4)), mapOf("record/icons.json" to byteArrayOf(5, 6)),
    )

    private suspend fun over(id: String): WorkProgress = withTimeout(5.seconds) {
        generateSequence { }.forEach { _ -> shrimpl.progress(id).let { if (it.over) return@withTimeout it }; delay(5) }
        error("never")
    }

    private fun results(progress: WorkProgress) = progress.sites.associate { it.id to it.result }

    private fun fails(error: PluginError, call: suspend () -> Unit) {
        assertEquals(error, assertThrows(PluginException::class.java) { runBlocking { call() } }.error)
    }

    @Test
    fun theWorkArrivesAsItWasSent() = runBlocking {
        val got = CompletableDeferred<SiteJob>()
        work = { job -> got.complete(job).also { job.sites.forEach { job.ended(it, SiteResult.Done(4)) } } }
        shrimpl.start("w-1", listOf(site("one"), site("two", SiteAction.REPLACE)))
        assertEquals(mapOf("one" to SiteResult.Done(4), "two" to SiteResult.Done(4)), results(over("w-1")))
        assertEquals("the plugin itself, in its own test", app.packageName, got.await().caller)
        val (one, two) = got.await().sites
        assertEquals(listOf(SiteAction.MAKE, SiteAction.REPLACE), listOf(one.action, two.action))
        assertEquals(listOf("Name one", "https://one.example/", "app.one", 7), listOf(one.name, one.address, one.app.packageName, one.app.version))
        assertEquals(listOf(true, listOf("a", "b"), null, null), with(one.settings) { listOf(flag(SiteSetting.CAMERA), texts(SiteSetting.DOMAINS), flag(SiteSetting.MICROPHONE), text(SiteSetting.LAYOUT)) })
        assertArrayEquals(byteArrayOf(3), one.icon?.monochrome)
        assertArrayEquals(byteArrayOf(5, 6), one.files["record/icons.json"])
        val info = requireNotNull(shrimpl.about().maker)
        assertEquals(listOf(setOf(SiteSetting.CAMERA), 4, SIGNER, false, false, false, true), with(info) { listOf(settings, version, signer, keyCopied, keyUnreadable, localNetwork, asks) })
        // R5.3: a plugin that doesn't say it isn't taken to have a copy, or nothing would ever ask for one.
        assertFalse(makerInfo(JSONObject("{\"version\": 1}")).keyCopied)
    }

    @Test
    fun aQuestionShowsWhileItIsAskedAndTheSameWorkStartsOnce() = runBlocking {
        var starts = 0
        val answered = CompletableDeferred<Unit>()
        work = { job ->
            starts++
            job.step(job.sites[0], SiteStep.INSTALLING)
            job.ask(job.sites[0], question(service))
            answered.await()
            job.ask(job.sites[0], null)
            job.ended(job.sites[0], SiteResult.Failed("Refused", otherKey = true))
        }
        shrimpl.start("w-1", listOf(site("one")))
        shrimpl.start("w-1", listOf(site("one")))
        val asking = withTimeout(5.seconds) { generateSequence { }.firstNotNullOf { _ -> runBlocking { delay(5); shrimpl.progress("w-1") }.takeIf { it.questions.isNotEmpty() } } }
        assertEquals(setOf("one"), asking.questions.keys)
        assertEquals(SiteStep.INSTALLING to null, asking.sites[0].let { it.step to it.result })
        shrimpl.acknowledge("w-1")
        assertEquals("running work isn't forgotten", listOf("w-1"), shrimpl.unfinished())
        // The other Shrimpl on the device can have work of the same name, and neither sees nor ends this one.
        val other = Jobs.of(app)
        assertEquals(emptyList<String>(), other.unfinished(known.packageName))
        other.cancel(known.packageName, "w-1")
        fails(PluginError.BAD_REQUEST) { other.progress(known.packageName, "w-1") }
        answered.complete(Unit)
        val end = over("w-1")
        assertEquals(1 to emptyMap<String, PendingIntent>(), starts to end.questions)
        assertEquals(SiteResult.Failed("Refused", otherKey = true), end.sites[0].result)
        shrimpl.acknowledge("w-1")
        assertEquals(emptyList<String>(), shrimpl.unfinished())
    }

    /** What was done before Cancel stays done. */
    @Test
    fun cancelEndsWhatIsntDone() = runBlocking {
        work = { job ->
            job.ended(job.sites[0], SiteResult.Done())
            awaitCancellation()
        }
        shrimpl.start("w-1", listOf(site("one"), site("two")))
        shrimpl.cancel("w-1")
        val end = results(over("w-1"))
        assertEquals(SiteResult.Cancelled, end["two"])
        assertTrue("${end["one"]}", end["one"] == SiteResult.Done() || end["one"] == SiteResult.Cancelled)
    }

    /** The plugin's process ends in the middle, and the next one still knows what was done. */
    @Test
    fun workThatWasInterruptedSaysSo() = runBlocking {
        val first = CompletableDeferred<Unit>()
        work = { job ->
            job.ended(job.sites[0], SiteResult.Done(4))
            first.complete(Unit)
            awaitCancellation()
        }
        shrimpl.start("w-1", listOf(site("one"), site("two")))
        first.await()
        Jobs.endProcess()
        assertEquals(listOf("w-1"), shrimpl.unfinished())
        val end = shrimpl.progress("w-1")
        assertEquals(true to mapOf("one" to SiteResult.Done(4), "two" to SiteResult.Interrupted), end.over to results(end))
        shrimpl.start("w-1", listOf(site("one")))
        assertEquals("it isn't taken up again", SiteResult.Interrupted, results(shrimpl.progress("w-1"))["two"])
    }

    @Test
    fun aPluginThatFailsOrSaysNothingEndsTheWork() = runBlocking {
        work = { error("broken") }
        shrimpl.start("w-1", listOf(site("one")))
        assertTrue((results(over("w-1"))["one"] as SiteResult.Failed).why.contains("broken"))
        work = {}
        shrimpl.start("w-2", listOf(site("one")))
        assertTrue(results(over("w-2"))["one"] is SiteResult.Failed)
    }

    @Test
    fun settingsAreDataBothWays() = runBlocking {
        // Written and read as between two apps. Robolectric can't do that with a file, so the other calls are made directly.
        val apart = object : IBinder by service.connection() {
            override fun queryLocalInterface(descriptor: String): IInterface? = null
        }
        val list = PluginClient(apart).settings()
        assertEquals(PluginSetting("s", "Switch", SettingKind.Switch(on = true), "Line one", Section("Group", SectionIcon.KEY)), list[0])
        assertEquals(service.settings.list().drop(1).dropLast(1), list.drop(1).dropLast(1))
        assertTrue(list.last().kind is SettingKind.Page)
        assertEquals(SettingResult.Done(), shrimpl.set("c", "a"))
        assertEquals("c" to "a", saved)
        assertEquals(SettingResult.Failed("No"), shrimpl.set("c", "bad"))
        assertEquals(SettingResult.Nothing("Nothing to do"), shrimpl.press("yes"))
        fails(PluginError.FAILED) { shrimpl.press("b") }
        val file = File(app.cacheDir, "file")
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY).use {
            assertEquals(SettingResult.Done("Saved", toDo = true), shrimpl.save("w", it, "secret12".toCharArray()))
        }
        assertEquals("w secret12", file.readText())
        val asks = SettingResult.Ask(Question("Replace it?", "w secret12abc", "Replace"), "yes")
        assertEquals(asks, ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { shrimpl.read("r", it, "abc".toCharArray()) })
    }

    /** R17.5: only a Shrimpl the plugin knows, by its package and its certificate, and never by what it says. */
    @Test
    fun nobodyElseCanCall() {
        val signedAs = mutableMapOf(known.packageName to known.certificate, "com.example.other" to known.certificate)
        shadowOf(app.packageManager).setPackagesForUid(12_001, known.packageName)
        shadowOf(app.packageManager).setPackagesForUid(12_002, "com.example.other")
        fun callers(debug: Boolean) = Callers(app.packageName, app.packageManager, listOf(known), debug) { name, certificate -> signedAs[name] == certificate.toHexString() }
        val callers = callers(debug = false)
        assertEquals(listOf(known.packageName, app.packageName), listOf(callers.check(12_001), callers.check(Process.myUid())))
        fails(PluginError.CALLER) { callers.check(12_002) }
        signedAs[known.packageName] = "09"
        fails(PluginError.CALLER) { callers.check(12_001) }
        signedAs[known.packageName] = known.certificate
        shadowOf(app.packageManager).setPackagesForUid(12_003, known.packageName, "com.example.other")
        fails(PluginError.CALLER) { callers.check(12_003) }
        // A debug Shrimpl has the key of whoever built it, so only a plugin that is being tried out answers it.
        shadowOf(app.packageManager).setPackagesForUid(12_004, "com.valghora.shrimpl.play.debug")
        fails(PluginError.CALLER) { callers.check(12_004) }
        callers(debug = true).check(12_004)
        fails(PluginError.CALLER) { callers(debug = true).check(12_002) }
        // The connection asks it for each call.
        ShadowBinder.setCallingUid(12_002)
        try {
            val answer = IShrimplPlugin.Stub.asInterface(service.onBind(null)).call(ABOUT, Message().bundle())
            assertEquals(PluginError.CALLER, assertThrows(PluginException::class.java) { Message.of(answer) }.error)
        } finally {
            ShadowBinder.reset()
        }
    }

    @Test
    fun whatCantBeReadIsAnErrorOfItsOwn() = runBlocking {
        fails(PluginError.BAD_REQUEST) { shrimpl.progress("../../databases/x") }
        fails(PluginError.BAD_REQUEST) { shrimpl.progress("unknown") }
        fails(PluginError.TOO_LARGE) { shrimpl.start("w-1", List(PluginApi.MAX_SITES + 1) { site("s") }) }
        val outside = Site("a", SiteAction.MAKE, "A", "https://a.example/", SiteSettings.of("{}"), SiteApp("app.a", 7), null, mapOf("../x" to byteArrayOf(1)))
        fails(PluginError.BAD_REQUEST) { shrimpl.start("w-1", listOf(outside)) }
        val large = Site("a", SiteAction.MAKE, "A", "https://a.example/", SiteSettings.of("{}"), SiteApp("app.a", 7), null, mapOf("x" to ByteArray(PluginApi.MAX_FILE_BYTES + 1)))
        fails(PluginError.TOO_LARGE) { shrimpl.start("w-1", listOf(large)) }
        assertEquals(emptyList<String>(), shrimpl.unfinished())
    }

    /** An answer of a newer plugin: what this side doesn't know is left out, and a result it doesn't know is for the device to tell. */
    @Test
    fun whatANewerPluginSaysIsReadAsFarAsItGoes() {
        assertEquals(SiteProgress("a", SiteStep.WORKING, SiteResult.Interrupted), siteProgress(JSONObject("""{"id":"a","step":"polishing","result":"parked","extra":[1]}""")))
        val rows = Message(JSONObject("""{"settings":[{"kind":"slider","key":"x","title":"X"},{"kind":"note","key":"n","title":"N","new":1}]}"""))
        assertEquals(listOf(PluginSetting("n", "N", SettingKind.Note())), settings(rows))
        assertEquals("nothing in a text can turn around what is after it", "Note one line", shown("\u202ENote\none\u2067 line "))
        assertEquals(PluginError.FAILED, PluginError.of("something new"))
        val oneWrong = Message(JSONObject("""{"settings":[{"kind":"switch","key":"s","title":"S"},{"kind":"note","key":"n","title":"N"}]}"""))
        assertEquals("only the wrong row is left out", listOf("n"), settings(oneWrong).map { it.key })
    }

    /** R17.4: a plugin that isn't written with this library can throw over the connection or answer with anything. */
    @Test
    fun aPluginThatBreaksTheRulesOnlyFails() {
        fun answering(answer: () -> Bundle) = PluginClient(
            object : IShrimplPlugin.Stub() {
                override fun call(method: String?, args: Bundle?) = answer()
            },
            5.seconds,
        )
        fails(PluginError.FAILED) { answering { error("broken") }.about() }
        val deep = Bundle().apply { putString("json", "{\"sites\":" + "[".repeat(200_000)) }
        fails(PluginError.BAD_REQUEST) { answering { deep }.progress("w-1") }
    }

    /** R17.6: the author meets a mistake in a row in the first test, with the name of the row. */
    @Test
    fun aWrongRowSaysWhichItIs() {
        fun why(vararg rows: PluginSetting) = assertThrows(IllegalArgumentException::class.java) { settingsMessage(rows.toList()) }.message.orEmpty()
        val note = PluginSetting("n", "Note", SettingKind.Note())
        val cases = mapOf(
            "twice" to why(note, note),
            "no title" to why(note.copy(title = " ")),
            "no key" to why(note.copy(key = "")),
            "options" to why(note.copy(kind = SettingKind.Choice("x", listOf("a" to "A")))),
            "selects" to why(note, note.copy(key = "c", kind = SettingKind.Card("Go", "n"))),
            "needs both" to why(note.copy(kind = SettingKind.Card("Go"))),
            "no activity" to why(note.copy(kind = SettingKind.Page(PendingIntent.getService(app, 1, Intent("page").setPackage(app.packageName), PendingIntent.FLAG_IMMUTABLE)))),
            "needs a title" to why(note.copy(kind = SettingKind.Button("Go", Question("", "Text", "Go")))),
            "password needs a title" to why(note.copy(kind = SettingKind.OpenFile(password = Password(" ", "Text")))),
        )
        cases.forEach { (what, said) -> assertTrue("$what: $said", what in said) }
    }

    /** R17.9: a name is what the user judges a plugin by, so it can't be empty to the eye, turn text around or fill the question. */
    @Test
    fun aNameIsShortAndCanBeSeen() {
        assertEquals("org.example", shownName("\u200B\u3164 \u2063", "org.example"))
        assertEquals("a".repeat(PluginApi.MAX_NAME) + "\u2026", shownName("a".repeat(500), "org.example"))
        assertEquals("One two", shownName("One\u2028two\u200F", "org.example"))
        assertEquals("\u0645\u06CC\u200C\u062E", shownName("\u0645\u06CC\u200C\u062E", "org.example"))
    }

    /** R17.3: one key for all apps, in the one way both sides read it. */
    @Test
    fun aCertificateIsNamedInOneWay() {
        listOf("AA:BB", SIGNER.uppercase(), "", "aa").forEach { signer ->
            assertThrows(signer, IllegalArgumentException::class.java) { MakerInfo(emptySet(), version = 1, signer = signer, keyCopied = true, localNetwork = true, asks = true) }
        }
    }

    /** What code that is still to be written throws is an Error and no Exception, as is a lack of memory. */
    @Test
    fun anErrorFailsAsWell() = runBlocking {
        work = { TODO() }
        shrimpl.start("w-1", listOf(site("one")))
        val end = results(over("w-1"))["one"]
        assertTrue("$end", (end as? SiteResult.Failed)?.why.orEmpty().contains("NotImplementedError"))
        fails(PluginError.FAILED) { shrimpl.press("todo") }
    }

    /** With full storage the end of the work still arrives, and doesn't end the plugin's process. */
    @Test
    fun anEndThatCantBeWrittenDownStillCounts() = runBlocking {
        val blocked = CompletableDeferred<Unit>()
        work = {
            // Nothing can be written over a folder that holds something.
            File(app.noBackupFilesDir, "shrimpl-plugin/work").listFiles().orEmpty().forEach { File(it.path + ".new").resolve("x").mkdirs() }
            blocked.complete(Unit)
            error("broken")
        }
        shrimpl.start("w-1", listOf(site("one")))
        blocked.await()
        assertTrue((results(over("w-1"))["one"] as SiteResult.Failed).why.contains("broken"))
    }

    @Test
    fun aPluginThatHangsIsLeftWaiting() {
        val never = CompletableDeferred<Unit>()
        val hanging = object : IShrimplPlugin.Stub() {
            override fun call(method: String?, args: Bundle?) = runBlocking { never.await() }.let { Message().bundle() }
        }
        try {
            fails(PluginError.NO_ANSWER) { PluginClient(hanging, 50.milliseconds).about() }
        } finally {
            never.complete(Unit)
        }
    }
}

private val SIGNER = "0a".repeat(32)

private fun question(service: PluginService): PendingIntent =
    PendingIntent.getActivity(service, 1, Intent("question").setPackage(service.packageName), PendingIntent.FLAG_IMMUTABLE)
