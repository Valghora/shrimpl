package com.valghora.shrimpl.ui.settings

import android.net.Uri
import android.os.Looper
import com.valghora.shrimpl.R
import com.valghora.shrimpl.core.build.SigningKeys
import com.valghora.shrimpl.data.FakeKeystore
import com.valghora.shrimpl.ui.TestApps
import com.valghora.shrimpl.ui.TestApps.string
import com.valghora.shrimpl.ui.common.Tone
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** What Settings says of saving and restoring the signing key (docs/SHRIMPL_SPEC.md R5.2): a fixed sentence for each. */
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    private val app get() = TestApps.app
    private val file = Uri.parse("content://documents/key")
    private val model by lazy { SettingsViewModel(app.container) }

    private fun password(text: String = "correct horse") = text.toCharArray()

    /** What [act] makes Settings say, and in which tone. */
    private fun said(act: SettingsViewModel.() -> Unit): Pair<Tone, String> {
        model.messages.current?.let(model.messages::dismiss)
        model.act()
        val deadline = System.currentTimeMillis() + 10_000
        while (model.messages.current == null) {
            check(System.currentTimeMillis() < deadline) { "nothing is said" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        return requireNotNull(model.messages.current).let { it.tone to it.text(app.resources) }
    }

    private fun reads(bytes: ByteArray) = shadowOf(app.contentResolver).registerInputStreamSupplier(file) { ByteArrayInputStream(bytes) }

    private fun backup(): ByteArray {
        val written = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(file, written)
        assertEquals(Tone.SUCCESS to string(R.string.signing_saved), said { export(app.contentResolver, file, password()) })
        assertFalse("saving asks for a tap", requireNotNull(model.messages.current).stays)
        return written.toByteArray()
    }

    @Test
    fun aBackupIsSavedKnownAndRestored() = FakeKeystore.use {
        val backup = backup()
        reads(backup)
        assertEquals(Tone.INFO to string(R.string.signing_same), said { restore(app.contentResolver, file, password()) })
        app.container.keys.replace(SigningKeys.generate())
        assertEquals(Tone.SUCCESS to string(R.string.signing_restored), said { restore(app.contentResolver, file, password()) })
    }

    @Test
    fun whatGoesWrongIsAFixedSentence() = FakeKeystore.use {
        val backup = backup()
        reads(backup)
        val notOpened = Tone.ERROR to string(R.string.signing_not_opened)
        assertEquals("a wrong password", notOpened, said { restore(app.contentResolver, file, password("wrong horse")) })
        reads(ByteArray(64))
        assertEquals("another file", notOpened, said { restore(app.contentResolver, file, password()) })
        shadowOf(app.contentResolver).registerInputStreamSupplier(file) {
            object : InputStream() {
                override fun read(): Int = throw IOException("EIO")
            }
        }
        assertEquals("a file that fails", Tone.ERROR to string(R.string.backup_unreadable), said { restore(app.contentResolver, file, password()) })
        shadowOf(app.contentResolver).registerOutputStream(file, object : OutputStream() {
            override fun write(byte: Int) = throw IOException("ENOSPC")
        })
        assertEquals("no room", Tone.ERROR to string(R.string.signing_not_saved), said { export(app.contentResolver, file, password()) })
        assertTrue("it goes by itself", requireNotNull(model.messages.current).stays)
    }
}
