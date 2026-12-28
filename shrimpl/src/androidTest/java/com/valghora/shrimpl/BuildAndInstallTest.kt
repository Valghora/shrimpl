package com.valghora.shrimpl

import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.BuildState
import java.security.MessageDigest
import java.util.regex.Pattern
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole point of Shrimpl, on a real Android system (docs/SHRIMPL_SPEC.md R6, R8, R11): build a web
 * app from the bundled template, sign it with Shrimpl's key, install it through the system installer
 * (the test taps Install, as a user does), find it signed and recorded, launch it, and see the site.
 * Until now only the product owner could check this, by hand.
 */
@RunWith(AndroidJUnit4::class)
class BuildAndInstallTest {
    // Shrimpl stays in front, as it is when a user builds an app: the installer's screen opens over it.
    @get:Rule
    val compose = createAndroidComposeRule<ShrimplActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val container get() = (context.applicationContext as ShrimplApp).container

    private val profile = Profile(
        name = "CI Example",
        appId = "ciexample",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
    )
    private val packageName = WebAppApk.packageNameFor(profile.appId)

    @After
    fun cleanUp() {
        robot.stopAll()
        // A confirmation nobody answered would otherwise block the next test's install.
        container.builder.session.run { questions.value.forEach(::cancel) }
        device.executeShellCommand("pm uninstall $packageName")
        runBlocking { container.store.delete(profile.appId) }
        // The reminder to back up the key (R5.3) stays until it is answered, and would open over the next tests' screens.
        container.settings.setBackupAnswered()
    }

    private val robot = InstallRobot(device)

    private fun acceptInstallDialog() = robot.acceptSystemDialogs()

    private fun fingerprintOf(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certificate).joinToString(":") { "%02X".format(it) }

    /** The emulator reaches the internet: without it the failure would read as a bug in the web app. */
    private fun assertInternet() {
        val code = runCatching {
            (java.net.URL("https://example.com/").openConnection() as java.net.HttpURLConnection).run {
                connectTimeout = 15_000
                readTimeout = 15_000
                responseCode
            }
        }
        assertTrue("the emulator can't reach https://example.com/: $code", code.getOrNull() == 200)
    }

    /**
     * Waits for [text] in the web app [pkg]'s own window with nothing over it, tapping Allow when Android
     * asks whether the web app may send notifications: it asks on a fresh launch (docs/TEMPLATE_SPEC.md
     * T7.5), over the page, as it does for a user. The prompt can appear after the page does, so the page
     * only counts once no prompt is showing.
     */
    private fun awaitPageAllowingNotifications(pkg: String, text: String, timeoutMs: Long = 120_000): Boolean {
        val prompt = By.pkg(Pattern.compile(".*permissioncontroller.*"))
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (device.hasObject(By.pkg(pkg).textContains(text)) && !device.hasObject(prompt)) return true
            device.findObject(By.text(Pattern.compile("(?i)^allow$")).clickable(true))?.click()
            Thread.sleep(1_000)
        }
        return false
    }

    /**
     * Rebuilding an installed web app with the same key installs over it (R6.1, R11.4): this is how Update
     * and Update all work. Android asks the user to confirm each update (R2.4), so the test taps Update.
     */
    @Test
    fun anInstalledAppIsUpdatedInPlace() {
        try {
            robot.allowInstalls(context.packageName)
            val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('C'))
            val confirmer = acceptInstallDialog()
            val first = container.build(BuildOrder.create(BuildRequest(profile, icons, emptyMap(), existing = null), backend = BackendRef.APK_BUILDER))
            confirmer.stop()
            assertTrue("the first install ended with $first", first is BuildState.Done)
            val installed = (first as BuildState.Done).record
            fun versionCode() = context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).longVersionCode

            val before = versionCode()
            val updater = acceptInstallDialog()
            val second = container.build(BuildOrder.again(installed))
            updater.stop()
            assertTrue("the update ended with $second", second is BuildState.Done)
            assertTrue("the version code went from $before to ${versionCode()}", versionCode() > before)
            assertEquals(installed.buildNumber + 1, (second as BuildState.Done).record.buildNumber)
        } catch (e: Throwable) {
            Evidence.capture("update-in-place")
            throw e
        }
    }

    /**
     * R11.13: an install whose window was closed while Android asked is given up, and doesn't happen after that. Its
     * question stays open, and trying again shows a new one in its place (R6.5).
     */
    @Test
    fun anInstallLeftWaitingIsGivenUp() {
        try {
            robot.allowInstalls(context.packageName)
            val icons = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('C'))
            val closed = CoroutineScope(Dispatchers.Default + Job())
            val scope = CoroutineScope(Dispatchers.Default + Job())
            val installer = context.packageManager.packageInstaller
            fun left() = installer.mySessions.count { it.appPackageName == packageName }
            try {
                BuildController(container, closed).start(BuildOrder.create(BuildRequest(profile, icons, emptyMap(), existing = null), backend = BackendRef.APK_BUILDER))
                awaitUntil("Android to ask", 120_000) { container.builder.session.questions.value.isNotEmpty() }
                assertEquals("the app's sessions", 1, left())
                closed.cancel()
                awaitUntil("the build to end", 30_000) { container.builder.session.questions.value.isEmpty() }
                assertEquals("nobody has agreed to it", emptySet<Int>(), runBlocking { container.builder.session.giveUp(packageName) })
                assertEquals("sessions left", 0, left())
                assertEquals(null, container.installedBuild(packageName))
                assertEquals(null, container.store.get(profile.appId))

                val build = BuildController(container, scope)
                build.start(BuildOrder.create(BuildRequest(profile, icons, emptyMap(), existing = null), backend = BackendRef.APK_BUILDER))
                awaitUntil("Android to ask again", 120_000) { container.builder.session.questions.value.isNotEmpty() }
                // Answered only once the new question had time to open: a tap on the old one would close that first.
                SystemClock.sleep(3_000)
                val confirmer = acceptInstallDialog()
                awaitUntil("the second try to end", 60_000) { build.state.value !is BuildState.Running }
                confirmer.stop()
                assertTrue("the second try ended with ${build.state.value}", build.state.value is BuildState.Done)
            } finally {
                closed.cancel()
                scope.cancel()
            }
        } catch (e: Throwable) {
            Evidence.capture("given-up")
            throw e
        }
    }

    @Test
    fun shrimplBuildsInstallsAndLaunchesAWebApp() {
        try {
            assertInternet()
            // A user allows "Install unknown apps" for Shrimpl once in system settings; the test does it directly.
            robot.allowInstalls(context.packageName)
            val request = BuildRequest(profile, IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.letter('C')), emptyMap(), existing = null)
            val confirmer = acceptInstallDialog()
            val outcome = container.build(BuildOrder.create(request, backend = BackendRef.APK_BUILDER))
            confirmer.stop()

            assertTrue("the build ended with $outcome", outcome is BuildState.Done)
            val record = (outcome as BuildState.Done).record
            assertEquals(packageName, record.packageName)
            assertNotNull("the record was saved", container.store.get(profile.appId))

            // Installed, and signed with Shrimpl's key (R5): the signer is the one the record names.
            val info = context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
            val signer = fingerprintOf(requireNotNull(info.signingInfo).apkContentsSigners.single().toByteArray())
            assertEquals(requireNotNull(container.builder.keys.current()).fingerprint, signer)
            assertEquals(signer, record.signerFingerprint)

            // It launches and loads its site (R7, T3): the page's heading is on screen.
            val launch = requireNotNull(context.packageManager.getLaunchIntentForPackage(packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            // Android's notification prompt (T7.5) may be over the web app first, so the page is awaited with it.
            assertTrue("the web app never showed Example Domain", awaitPageAllowingNotifications(packageName, "Example Domain"))
            assertTrue("the page isn't the web app's", device.hasObject(By.pkg(packageName)))
        } catch (e: Throwable) {
            Evidence.capture("build-and-install")
            throw e
        }
    }
}
