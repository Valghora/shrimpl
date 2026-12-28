package com.valghora.shrimpl.ui

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.SigningInfo
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.KeyEvent
import android.view.Window
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.valghora.shrimpl.R
import com.valghora.shrimpl.ShrimplApp
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.core.records.WebAppRecord
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Two saved web apps for screen tests: Example is installed, Squoosh isn't. Tests run without a
 * signing key unless they `sign` (the standard build's `SignedApps.kt`; Robolectric has no Android Keystore), so both count as signed with another key
 * (R11.7): Example offers Fix; Squoosh, not installed, is shown as just not installed.
 */
internal object TestApps {
    val app: ShrimplApp get() = RuntimeEnvironment.getApplication() as ShrimplApp

    val example = record("Example")
    val squoosh = record("Squoosh")

    private fun record(name: String): WebAppRecord {
        val id = name.lowercase()
        val profile = Profile(name = name, appId = id, startUrl = "https://$id.example/", internalDomains = listOf("$id.example"), iconBackground = "#3367D6")
        val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter(name.first()))
        return WebAppRecord.create(profile, icons, templateVersion = 1, signerFingerprint = "AA:BB", now = 0L, backend = BackendRef.APK_BUILDER)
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

    /** [record] as an app in a window of Shrimpl's (R16), whose data isn't there yet. */
    fun window(record: WebAppRecord): WebAppRecord = record.inWindow(record.profile, record.iconOptions, key = "key-${record.appId}", now = 0L)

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

    /**
     * Fakes the install of build [number] of an app with [profile], whose APK says what a recovery reads (R11.6), by the Shrimpl [builder]
     * (R11.14) from the [template] at the time [now], signed by [signer]. [icons] is what its icons.json holds.
     */
    fun installApk(
        profile: Profile, number: Int, builder: String? = null, now: Long = 0L, signer: SigningInfo? = null, template: String = "1.3.4", icons: String? = null,
    ) {
        val record = record(profile.name).copy(profile = profile)
        install(record, number, signer)
        val apk = File(app.cacheDir, "${profile.appId}.apk")
        ZipOutputStream(apk.outputStream()).use {
            it.putNextEntry(ZipEntry(WebAppApk.Paths.PROFILE))
            it.write(ProfileCodec.encode(profile).toByteArray())
            if (icons != null) {
                it.putNextEntry(ZipEntry(EmbeddedRecord.ICONS))
                it.write(icons.toByteArray())
            }
            if (builder != null) {
                it.putNextEntry(ZipEntry(BuilderIdentity.ASSET))
                it.write(BuilderIdentity.encode(BuilderIdentity(builder, "AA:BB")))
            }
        }
        val installed = shadowOf(app.packageManager).getInternalMutablePackageInfo(record.packageName)
        installed.versionName = "$template.$number"
        installed.lastUpdateTime = now
        requireNotNull(installed.applicationInfo).sourceDir = apk.path
    }

    /** Makes every later save of [record] fail as with full storage: a folder is where its file is written first. */
    fun failWrites(record: WebAppRecord) {
        check(File(app.filesDir, "webapps/${record.appId}/record.json.new").mkdirs())
    }

    /** Makes every removal of a web app fail as with full storage (R16.6): a file is where the folder of the removed ones' keys would be. */
    fun failRemovals() {
        check(File(app.noBackupFilesDir.apply { mkdirs() }, "removed-sites").createNewFile())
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
     * Home reads the installed apps and the signing key off the main thread; waits until Example shows as installed
     * before a test checks anything: with its Fix button, or in a build without the APK builder, which has no key to
     * compare (R12.8), as soon as it is in the list.
     */
    fun ComposeTestRule.awaitHome() = awaitExample(hasContentDescription(string(R.string.action_fix_app, "Example")))

    /**
     * Waits until Home shows Example as installed, in rows or tiles: its state is Fix required (R11.7). The signing
     * key is read after the list shows, and its notice moves every row and tile, so a test that measures the layout
     * waits for it, then for idle.
     */
    fun ComposeTestRule.awaitInstalledState() {
        awaitExample(hasStateDescription(string(R.string.status_fix_required)))
        waitForIdle()
    }

    private fun ComposeTestRule.awaitExample(fix: SemanticsMatcher) {
        val installed = if (app.container.backends.builder != null) fix else hasText("Example")
        waitUntil(LOAD_TIMEOUT_MS) { onAllNodes(installed).fetchSemanticsNodes().isNotEmpty() }
    }

    private const val LOAD_TIMEOUT_MS = 5_000L
}
