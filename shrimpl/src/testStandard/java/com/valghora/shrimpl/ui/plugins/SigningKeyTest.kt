package com.valghora.shrimpl.ui.plugins

import android.net.Uri
import android.os.Looper
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.apkbuilder.KeySettings
import com.valghora.shrimpl.apkbuilder.R
import com.valghora.shrimpl.apkbuilder.SigningKeyStore
import com.valghora.shrimpl.core.backend.shortFingerprint
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.core.build.SigningKeys
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.plugin.SettingKind
import com.valghora.shrimpl.plugins.IncludedRows
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.builder
import com.valghora.shrimpl.ui.common.AppState
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.home.HomeViewModel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** What the APK Builder's page says of saving and restoring the signing key (docs/SHRIMPL_SPEC.md R5.2): a fixed sentence for each. */
@RunWith(RobolectricTestRunner::class)
class SigningKeyTest {
    private val app get() = TestApps.app
    private val file = Uri.parse("content://documents/key")
    private val builder by lazy { app.container.includedPlugins.single() }
    private val messages = MessageState()
    private val model by lazy { PluginPageViewModel("apk-builder", IncludedRows(app, builder.settings), { "APK Builder" }, messages) }

    private fun password(text: String = "correct horse") = text.toCharArray()

    /** What [act] makes Settings say, and in which tone. */
    private fun said(act: PluginPageViewModel.() -> Unit): Pair<Tone, String> {
        messages.current?.let(messages::dismiss)
        model.act()
        val deadline = System.currentTimeMillis() + 10_000
        while (messages.current == null) {
            check(System.currentTimeMillis() < deadline) { "nothing is said" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return requireNotNull(messages.current).let { it.tone to it.text(app.resources) }
    }

    /** The page in another process, which reads the key again. */
    private fun nextPage() = PluginPageViewModel(
        "apk-builder", IncludedRows(app, KeySettings(app, SigningKeyStore(app), hasApps = { false }, hasCopy = { true }, onCopied = {}, onReplaced = {})), { "APK Builder" }, messages,
    )

    private fun reads(bytes: ByteArray) = shadowOf(app.contentResolver).registerInputStreamSupplier(file) { ByteArrayInputStream(bytes) }

    private fun backup(): ByteArray {
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        assertEquals(Tone.SUCCESS to string(R.string.signing_saved), said { save(KeySettings.EXPORT, file, password()) })
        assertFalse("saving asks for a tap", requireNotNull(messages.current).stays)
        return written.toByteArray()
    }

    /**
     * R5.1: every app is signed with this key, so it stays in the files, and its password under the keystore entry,
     * where every version of Shrimpl looks for them.
     */
    @Test
    fun theKeyStaysWhereEarlierVersionsKeepIt() = FakeKeystore.use {
        val fingerprint = app.container.backends.builder!!.signerForBuild()
        val dir = File(app.noBackupFilesDir, "signing")
        assertEquals(setOf("shrimpl.p12", "shrimpl.p12.password"), dir.list().orEmpty().toSet())
        assertEquals(listOf("shrimpl-signing-key-password"), KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.aliases().toList())
        assertEquals("read again", fingerprint, AppContainer(app).keyFingerprint(BackendRef.APK_BUILDER))
    }

    /** R11.7: beside the list, the page can import the key that the apps have, and Fix would uninstall them for nothing. */
    @Test
    fun theListKnowsARestoredKeyAtOnce() = FakeKeystore.use {
        reads(backup())
        val ofTheApps = requireNotNull(app.container.keyFingerprint(BackendRef.APK_BUILDER))
        TestApps.install(TestApps.example)
        runBlocking { app.container.store.save(TestApps.example.copy(signerFingerprint = ofTheApps), emptyMap()) }
        TestApps.builder.keys.replace(SigningKeys.generate())
        val home = HomeViewModel(app.container).also { it.refresh() }
        fun await(what: String, done: () -> Boolean) {
            val deadline = System.currentTimeMillis() + 10_000
            while (!done()) {
                check(System.currentTimeMillis() < deadline) { "$what: ${home.apps.value.states}" }
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10)
            }
        }
        await("another key") { home.apps.value.states["example"] == AppState.FIX }
        model.open(KeySettings.IMPORT, file, password())
        await("the question") { model.asking.value != null }
        val asked = { requireNotNull(model.asking.value).question.text }
        assertEquals(string(R.string.restore_replace_text), asked())
        // Another key without a copy would be lost, and the question says so.
        model.answer(yes = false)
        app.container.settings.setKeyBackedUp(false)
        model.open(KeySettings.IMPORT, file, password())
        await("the question") { model.asking.value != null }
        assertEquals("${string(R.string.restore_replace_text)}\n\n${string(R.string.restore_replace_no_copy)}", asked())
        said { answer(yes = true) }
        await("its own key") { home.apps.value.states["example"] == AppState.UPDATE }
    }

    /** R5.4: before there is a key there is nothing to export, and then its fingerprint shows, short to read and whole to copy. */
    @Test
    fun theKeyShowsOnceThereIsOne() = FakeKeystore.use {
        fun rows() = runBlocking { builder.settings.list() }.associateBy { it.key }
        assertEquals(string(R.string.signing_none) to false, rows().let { it.getValue(KeySettings.KEY).detail to it.getValue(KeySettings.EXPORT).enabled })
        val fingerprint = app.container.backends.builder!!.signerForBuild()
        val key = rows().getValue(KeySettings.KEY)
        assertEquals(shortFingerprint(fingerprint) to fingerprint, key.detail to (key.kind as SettingKind.Note).copy)
        assertTrue(rows().getValue(KeySettings.EXPORT).enabled)
    }

    @Test
    fun aBackupIsSavedKnownAndRestored() = FakeKeystore.use {
        val backup = backup()
        reads(backup)
        assertEquals(Tone.INFO to string(R.string.signing_same), said { open(KeySettings.IMPORT, file, password()) })
        TestApps.builder.keys.replace(SigningKeys.generate())
        assertEquals(Tone.SUCCESS to string(R.string.signing_restored), said { open(KeySettings.IMPORT, file, password()) })
    }

    /** R5.2: an import that fails halfway, as with full storage or when the process ends, leaves a key that the next process can read. */
    @Test
    fun anImportThatIsCutShortLosesNoKey() = FakeKeystore.use {
        val backup = backup()
        val copied = SigningKeyStore(app).getOrCreate().fingerprint
        reads(backup)
        for (blocked in listOf("shrimpl.p12.new", "shrimpl.p12.next", "shrimpl.p12.password.new", "shrimpl.p12.password.next")) {
            val before = SigningKeys.generate().also(SigningKeyStore(app)::replace).fingerprint
            // Nothing can be written over a folder that holds something.
            val folder = File(app.noBackupFilesDir, "signing/$blocked").apply { resolve("in the way").mkdirs() }
            val said = said { nextPage().open(KeySettings.IMPORT, file, password()) }
            folder.deleteRecursively()
            assertTrue("$said", said.second in listOf(string(R.string.signing_restored), string(R.string.signing_not_saved)))
            assertEquals(blocked, if (said.first == Tone.SUCCESS) copied else before, SigningKeyStore(app).current()?.fingerprint)
        }
    }

    /** R5.2: a copy is the way out for a key that can't be read, once the user agrees. */
    @Test
    fun aKeyThatCantBeReadIsReplacedAfterAQuestion() = FakeKeystore.use {
        reads(backup())
        val copied = SigningKeyStore(app).getOrCreate().fingerprint
        File(app.noBackupFilesDir, "signing/shrimpl.p12.password").writeText("damaged")
        val page = nextPage()
        messages.current?.let(messages::dismiss)
        page.open(KeySettings.IMPORT, file, password())
        val deadline = System.currentTimeMillis() + 10_000
        while (page.asking.value == null) {
            check(messages.current == null && System.currentTimeMillis() < deadline) { "${messages.current?.text(app.resources)}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertThrows(SigningKeyException::class.java) { SigningKeyStore(app).current() }
        assertEquals(Tone.SUCCESS to string(R.string.signing_restored), said { page.answer(yes = true) })
        assertEquals(copied, SigningKeyStore(app).current()?.fingerprint)
    }

    @Test
    fun whatGoesWrongIsAFixedSentence() = FakeKeystore.use {
        val backup = backup()
        reads(backup)
        val notOpened = Tone.ERROR to string(R.string.signing_not_opened)
        assertEquals("a wrong password", notOpened, said { open(KeySettings.IMPORT, file, password("wrong horse")) })
        reads(ByteArray(64))
        assertEquals("another file", notOpened, said { open(KeySettings.IMPORT, file, password()) })
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) {
            object : InputStream() {
                override fun read(): Int = throw IOException("EIO")
            }
        }
        assertEquals("a file that fails", Tone.ERROR to string(R.string.signing_file_unreadable), said { open(KeySettings.IMPORT, file, password()) })
        shadowOf(app.contentResolver).registerOutputStream(file, object : OutputStream() {
            override fun write(byte: Int) = throw IOException("ENOSPC")
        })
        assertEquals("no room", Tone.ERROR to string(R.string.signing_not_saved), said { save(KeySettings.EXPORT, file, password()) })
        assertTrue("it goes by itself", requireNotNull(messages.current).stays)
    }
}
