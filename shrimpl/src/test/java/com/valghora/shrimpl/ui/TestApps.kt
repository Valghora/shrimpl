package com.valghora.shrimpl.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.KeyEvent
import android.view.Window
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.NoPacing
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplApp
import com.valghora.shrimpl.apkbuilder.ApkBuilder
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.core.build.SigningKeys
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Two saved web apps for screen tests: Example is installed, Squoosh isn't. Tests run without a
 * signing key unless they [sign] (Robolectric has no Android Keystore), so both count as signed with another key
 * (R11.7): Example offers Fix; Squoosh, not installed, is shown as just not installed.
 */
internal object TestApps {
    val app: ShrimplApp get() = RuntimeEnvironment.getApplication() as ShrimplApp

    /** The APK builder of [app]'s container. */
    val builder: ApkBuilder get() = (app.container.backends.included as ApkBackend).builder

    val example = record("Example")
    val squoosh = record("Squoosh")

    private fun record(name: String): WebAppRecord {
        val id = name.lowercase()
        val profile = Profile(name = name, appId = id, startUrl = "https://$id.example/", internalDomains = listOf("$id.example"), iconBackground = "#3367D6")
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(name.first()))
        return WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "AA:BB", now = 0L)
    }

    /** Saves [count] more apps, none installed, so the list is long enough to scroll. */
    fun saveMany(count: Int) {
        runBlocking { repeat(count) { app.container.store.save(record("Filler${'a' + it}"), emptyMap()) } }
    }

    /** Saves both apps and fakes Example's install. */
    fun save() {
        runBlocking {
            app.container.store.save(example, emptyMap())
            app.container.store.save(squoosh, emptyMap())
        }
        install(example)
    }

    /** Gives Shrimpl a signing key, and [records] the same one, so they can be updated rather than only fixed (R5.1, R11.7). */
    fun sign(vararg records: WebAppRecord) {
        withKey { }
        runBlocking { records.forEach { record -> app.container.store.update(record.appId) { it.copy(signerFingerprint = key.fingerprint) } } }
    }

    /** Runs [block], which builds for real, without waiting for the pace of builds or for a signing key: making one takes seconds. */
    fun <T> withKey(block: () -> T): T = FakeKeystore.use {
        builder.keys.replace(key)
        NoPacing.on = true
        try {
            block()
        } finally {
            NoPacing.on = false
        }
    }

    /** All tests share it, as making one takes a moment. */
    private val key by lazy { SigningKeys.generate() }

    /** Fakes the install of [record]'s build [number], signed with Shrimpl's key once it has the one of [sign]. */
    fun installBuild(record: WebAppRecord, number: Int) = install(record, number, SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(key.certificate.encoded))) })

    /** Fakes the install of [record]. */
    fun install(record: WebAppRecord, number: Int = 0, signer: SigningInfo? = null) {
        val installed = PackageInfo().apply {
            packageName = record.packageName
            longVersionCode = number.toLong()
            signingInfo = signer
            applicationInfo = ApplicationInfo().apply { packageName = record.packageName }
        }
        shadowOf(app.packageManager).installPackage(installed)
        // Robolectric needs an icon registered for an installed package; Shrimpl reads it for the row.
        shadowOf(app.packageManager).setApplicationIcon(record.packageName, ColorDrawable(Color.BLUE))
    }

    /** Makes every later save of [record] fail as with full storage: a folder is where its file is written first. */
    fun failWrites(record: WebAppRecord) {
        check(File(app.filesDir, "webapps/${record.appId}/record.json.new").mkdirs())
    }

    /**
     * Presses [key] in [window], or sends it [events], as a keyboard does: Android offers a key nothing took to the
     * listeners for unhandled ones only when the window's input announced it, which `dispatchKeyEvent` alone doesn't.
     */
    fun press(window: Window, key: Int) = press(window, KeyEvent(KeyEvent.ACTION_DOWN, key), KeyEvent(KeyEvent.ACTION_UP, key))

    fun press(window: Window, vararg events: KeyEvent) {
        val unhandled = ReflectionHelpers.getField<Any>(window.decorView.parent, "mUnhandledKeyManager")
        for (event in events) {
            val taken = ReflectionHelpers.callInstanceMethod<Boolean>(unhandled, "preViewDispatch", ClassParameter.from(KeyEvent::class.java, event))
            if (!taken) window.decorView.dispatchKeyEvent(event)
        }
    }

    fun string(id: Int, vararg args: Any): String = app.getString(id, *args)

    /** Selects the category [title] on an open edit page (R2.3), and waits for its page. */
    fun ComposeTestRule.openCategory(title: Int) {
        onNode(hasText(string(title)) and hasClickAction()).performScrollTo().performClick()
        waitForIdle()
    }

    /**
     * Home reads the installed apps and the signing key off the main thread; waits until Example
     * shows as installed (its Fix button) before a test checks anything.
     */
    fun ComposeTestRule.awaitHome() = waitUntil(LOAD_TIMEOUT_MS) {
        onAllNodes(hasContentDescription(string(R.string.action_fix_app, "Example"))).fetchSemanticsNodes().isNotEmpty()
    }

    /**
     * Waits until Home shows Example as installed, in rows or tiles: its state is Fix required (R11.7). The signing
     * key is read after the list shows, and its notice moves every row and tile, so a test that measures the layout
     * waits for it, then for idle.
     */
    fun ComposeTestRule.awaitInstalledState() {
        waitUntil(LOAD_TIMEOUT_MS) { onAllNodes(hasStateDescription(string(R.string.status_fix_required))).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }

    private const val LOAD_TIMEOUT_MS = 5_000L
}
