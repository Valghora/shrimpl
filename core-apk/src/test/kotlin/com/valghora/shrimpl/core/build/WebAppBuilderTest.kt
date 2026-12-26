package com.valghora.shrimpl.core.build

import com.android.apksig.ApkVerifier
import com.valghora.shrimpl.core.Versions
import com.valghora.shrimpl.core.apk.ResourceTable
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.icons.IconSet
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import com.valghora.shrimpl.core.profile.WindowSize
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.IconRecord
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/SHRIMPL_SPEC.md R8.5: builds real web apps from the real template. */
class WebAppBuilderTest {
    private val tmp: File = Files.createTempDirectory("webapp").toFile()
    private val template = TemplateFixture.apk
    private val key = TemplateFixture.key

    private val profile = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
        headerColor = "#FFFFFF",
        enableMultiWindow = true,
        defaultWindowDp = WindowSize(1000, 700),
        minWindowDp = WindowSize(360, 480),
    )
    private val icons = IconSet(
        background = byteArrayOf(1),
        foreground = byteArrayOf(2, 2),
        monochrome = byteArrayOf(3, 3, 3),
        notification = byteArrayOf(4, 4, 4, 4),
    )

    @After
    fun tearDown() {
        tmp.deleteRecursively()
    }

    private fun build(spec: WebAppSpec = WebAppSpec(profile, buildNumber = 7, icons = icons), name: String = "app.apk") =
        WebAppBuilder.build(template, File(tmp, name), spec, key)

    /** The one file of [name] in [apk], as its resource table names it (R7.4). */
    private fun iconFile(apk: File, name: String): String = ZipFile(apk).use { WebAppApk.iconFiles(it).getValue(name).single() }

    /**
     * R7.4: the template's release build shortens its resource paths, and its resource table still
     * names each icon's file, which the APK has.
     */
    @Test
    fun templateNamesItsIconFilesInItsResourceTable() {
        ZipFile(template).use { zip ->
            WebAppApk.Paths.REQUIRED.forEach { assertTrue("$it missing from the template", zip.getEntry(it) != null) }
            val files = WebAppApk.iconFiles(zip)
            assertEquals(WebAppApk.Icons.ALL, files.keys)
            files.values.flatten().forEach { path ->
                assertTrue("$path missing from the template", zip.getEntry(path) != null)
                assertFalse("$path is a full resource path: the release build no longer shortens them", path.startsWith("res/drawable"))
            }
        }
        assertEquals(TemplateFixture.version, WebAppBuilder.templateVersion(template))
    }

    /** R8.1: the bundled template carries no signature, so Shrimpl's build is the same on every machine. */
    @Test
    fun templateIsUnsigned() {
        assertTrue(ApkVerifier.Builder(template).build().verify().signerCertificates.isEmpty())
        ZipFile(template).use { zip ->
            val v1 = Regex("""META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))""")
            val signatures = zip.entries().asSequence().map { it.name }.filter(v1::matches).toList()
            assertEquals(emptyList<String>(), signatures)
        }
    }

    @Test
    fun buildsSignedRenamedWebApp() {
        val stages = mutableListOf<WebAppBuilder.Stage>()
        val built = WebAppBuilder.build(template, File(tmp, "app.apk"), WebAppSpec(profile, 7, icons), key, onStage = { stages += it })
        assertEquals(WebAppBuilder.Stage.entries, stages)
        assertEquals("com.valghora.shrimpl.app.example", built.packageName)
        assertEquals(7, built.versionCode)
        assertEquals(Versions.webAppVersionName(TemplateFixture.version, 7), built.versionName)
        assertEquals(key.fingerprint, built.signerFingerprint)

        val result = ApkVerifier.Builder(built.apk).build().verify()
        assertTrue("${result.errors}", result.isVerified)
        assertEquals(key.certificate, result.signerCertificates.single())

        val info = ManifestPatcher.read(TemplateFixture.entry(built.apk, WebAppApk.Paths.MANIFEST))
        assertEquals("Example", info.literalLabel)
        assertEquals(Versions.webAppVersionName(TemplateFixture.version, 7), info.versionName)
        assertEquals(WindowLayout(1000, 700, 360, 480), info.window)
        assertEquals(LaunchMode.SINGLE_INSTANCE_PER_TASK.value, info.launchMode)
        assertEquals(true, info.multiInstance)
    }

    @Test
    fun replacesProfileAndIcons() {
        val apk = build().apk
        assertEquals(profile, ProfileCodec.decode(TemplateFixture.entry(apk, WebAppApk.Paths.PROFILE).decodeToString()))
        assertArrayEquals(icons.background, TemplateFixture.entry(apk, iconFile(apk, WebAppApk.Icons.BACKGROUND)))
        assertArrayEquals(icons.foreground, TemplateFixture.entry(apk, iconFile(apk, WebAppApk.Icons.FOREGROUND)))
        assertArrayEquals(icons.monochrome, TemplateFixture.entry(apk, iconFile(apk, WebAppApk.Icons.MONOCHROME)))
        assertArrayEquals(icons.notification, TemplateFixture.entry(apk, iconFile(apk, WebAppApk.Icons.NOTIFICATION)))
    }

    @Test
    fun keepsTemplateIconsWhenNoneGiven() {
        val apk = build(WebAppSpec(profile, 1)).apk
        assertArrayEquals(
            TemplateFixture.entry(template, iconFile(template, WebAppApk.Icons.FOREGROUND)),
            TemplateFixture.entry(apk, iconFile(apk, WebAppApk.Icons.FOREGROUND)),
        )
    }

    /** R0.4: the core test that checks every web app it builds for native code. */
    @Test
    fun webAppsHaveNoNativeCode() {
        // R0: generated web apps are dex and resources only, so they run natively on every ARM and
        // x86 device with no translation layer.
        ZipFile(build().apk).use { built ->
            val native = built.entries().asSequence().map { it.name }.filter { it.startsWith("lib/") || it.endsWith(".so") }.toList()
            assertEquals(emptyList<String>(), native)
        }
    }

    @Test
    fun keepsEveryOtherEntryAndItsCompression() {
        val apk = build().apk
        ZipFile(template).use { original ->
            ZipFile(apk).use { built ->
                assertEquals(original.size(), built.size())
                assertEquals(ZipEntry.STORED, built.getEntry("resources.arsc").method)
                assertArrayEquals(
                    original.getInputStream(original.getEntry("classes.dex")).readBytes(),
                    built.getInputStream(built.getEntry("classes.dex")).readBytes(),
                )
            }
        }
    }

    @Test
    fun keepsLocationWhenAllowed() {
        val apk = build(WebAppSpec(profile.copy(allowLocation = true), 1)).apk
        val info = ManifestPatcher.read(TemplateFixture.entry(apk, WebAppApk.Paths.MANIFEST))
        assertTrue(info.permissions.containsAll(listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION")))
        assertTrue("android.hardware.location.gps" in info.features)
    }

    @Test
    fun removesDisabledCapabilities() {
        val apk = build(WebAppSpec(profile.copy(allowNotifications = false, enableMultiWindow = false), 1)).apk
        val info = ManifestPatcher.read(TemplateFixture.entry(apk, WebAppApk.Paths.MANIFEST))
        assertEquals(
            listOf(
                "android.permission.INTERNET",
                // T4.2: in every app, since only the site's address decides whether it is needed.
                "android.permission.ACCESS_LOCAL_NETWORK",
                "com.valghora.shrimpl.app.example.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ),
            info.permissions,
        )
        assertEquals(listOf("android.hardware.type.pc", "android.hardware.touchscreen"), info.features)
        assertEquals(LaunchMode.SINGLE_TASK.value, info.launchMode)
        assertEquals(false, info.multiInstance)
    }

    @Test
    fun keepsEnabledCapabilities() {
        val apk = build(WebAppSpec(profile.copy(allowMicrophone = true, allowCamera = true), 1)).apk
        val info = ManifestPatcher.read(TemplateFixture.entry(apk, WebAppApk.Paths.MANIFEST))
        assertTrue(info.permissions.containsAll(listOf("android.permission.RECORD_AUDIO", "android.permission.CAMERA", "android.permission.POST_NOTIFICATIONS")))
        assertTrue(info.features.containsAll(listOf("android.hardware.microphone", "android.hardware.camera")))
    }

    /** docs/TEMPLATE_SPEC.md T4.6: the label is in every web app, unchanged by the patcher, and opens nothing. */
    @Test
    fun aWebAppCarriesTheLabelShrimplFindsItBy() {
        val tree = TemplateFixture.aapt2("dump", "xmltree", "--file", WebAppApk.Paths.MANIFEST, build().apk.path) ?: return
        val filters = tree.split("E: intent-filter").drop(1).map { it.substringBefore("E: layout") }
        val label = filters.single { "\"com.valghora.shrimpl.action.WEB_APP\"" in it }
        assertFalse("no category, so no implicit intent opens the app through it", "E: category" in label)
    }

    @Test
    fun aapt2BadgingShowsTheWebApp() {
        val apk = build().apk
        val badging = TemplateFixture.aapt2("dump", "badging", apk.path) ?: return
        assertTrue(badging, badging.contains("package: name='com.valghora.shrimpl.app.example' versionCode='7' versionName='${Versions.webAppVersionName(TemplateFixture.version, 7)}'"))
        assertTrue(badging, badging.contains("application-label:'Example'"))
        assertFalse(badging, badging.contains("android.permission.CAMERA"))
        // R7.4: the launcher icon is the adaptive icon, at whatever short path the release build gave it.
        val launcher = ZipFile(apk).use { zip ->
            val arsc = zip.getInputStream(zip.getEntry(WebAppApk.Paths.RESOURCES)).use { it.readBytes() }
            ResourceTable.files(arsc, "mipmap", setOf("ic_launcher")).getValue("ic_launcher").single()
        }
        assertTrue(badging, badging.contains("icon='$launcher'"))
    }

    @Test
    fun rejectsInvalidSpecs() {
        assertThrows(BuildException::class.java) { build(WebAppSpec(profile.copy(startUrl = "http://example.com"), 1)) }
        assertThrows(BuildException::class.java) { build(WebAppSpec(profile, 0)) }
    }

    @Test
    fun rejectsSomethingOtherThanTheTemplate() {
        val other = File(tmp, "other.apk")
        WebAppBuilder.build(template, other, WebAppSpec(profile, 1), key)
        val e = assertThrows(BuildException::class.java) { WebAppBuilder.build(other, File(tmp, "x.apk"), WebAppSpec(profile, 2), key) }
        assertTrue(e.message!!, e.message!!.contains("Not the Shrimpl template"))
    }

    @Test
    fun cancellationStopsAndCleansUp() {
        val out = File(tmp, "cancelled.apk")
        assertThrows(BuildCancelledException::class.java) {
            WebAppBuilder.build(template, out, WebAppSpec(profile, 1), key, isCancelled = { true })
        }
        assertFalse(out.exists())
        assertTrue("no leftover files", tmp.listFiles()!!.isEmpty())
    }

    @Test
    fun removalsFollowProfile() {
        val (permissions, features) = WebAppBuilder.removals(profile.copy(allowMicrophone = true))
        assertFalse("android.permission.RECORD_AUDIO" in permissions)
        assertTrue("android.permission.CAMERA" in permissions)
        assertFalse("android.permission.POST_NOTIFICATIONS" in permissions)
        assertTrue("android.hardware.camera" in features)
    }

    @Test
    fun stayConnectedKeepsItsServicePermissionsOnlyWhenOn() {
        val fgs = "android.permission.FOREGROUND_SERVICE"
        val special = "android.permission.FOREGROUND_SERVICE_SPECIAL_USE"
        val mic = "android.permission.FOREGROUND_SERVICE_MICROPHONE"
        val camera = "android.permission.FOREGROUND_SERVICE_CAMERA"
        val off = WebAppBuilder.removals(profile.copy(allowMicrophone = true, allowCamera = true)).first
        assertTrue(off.containsAll(listOf(fgs, special, mic, camera)))
        val on = WebAppBuilder.removals(profile.copy(stayConnected = true, allowMicrophone = true)).first
        assertFalse(fgs in on)
        assertFalse(special in on)
        assertFalse("the microphone type with the microphone", mic in on)
        assertTrue("no camera type without the camera", camera in on)
    }

    /** R11.6: what the builder makes is what Shrimpl can list again after a reinstall. */
    @Test
    fun aBuiltAppCanBeListedAgain() {
        val options = IconOptions(IconOptions.Option.WEBSITE, website = IconRecord.image(maskable = false, origin = "web manifest icon", file = IconOptions.WEBSITE_IMAGE))
        val image = byteArrayOf(9, 8, 7)
        val built = build(WebAppSpec(profile, 3, extras = EmbeddedRecord.entries(options) { image }))
        val installed = EmbeddedRecord.Installed(built.packageName, built.versionCode.toLong(), built.versionName, built.signerFingerprint, 100, 200)
        val recovered = ZipFile(built.apk).use { EmbeddedRecord.recover(it, installed) { _, _ -> error("not needed") } }
        assertEquals(profile, recovered.record.profile)
        assertEquals(options, recovered.record.icons)
        assertEquals(3 to TemplateFixture.version, recovered.record.buildNumber to recovered.record.templateVersion)
        assertArrayEquals(image, recovered.images.getValue(IconOptions.WEBSITE_IMAGE))
    }

    @Test
    fun aTemplateWithoutItsIconsIsRefused() {
        fun without(name: String): File = File(tmp, "without.apk").also { out ->
            ZipFile(template).use { zip ->
                ZipOutputStream(out.outputStream()).use { copy ->
                    zip.entries().asSequence().filter { it.name != name }.forEach { entry ->
                        copy.putNextEntry(ZipEntry(entry.name))
                        zip.getInputStream(entry).use { it.copyTo(copy) }
                        copy.closeEntry()
                    }
                }
            }
        }
        val icon = iconFile(template, WebAppApk.Icons.FOREGROUND)
        listOf(icon to "icon", WebAppApk.Paths.RESOURCES to "missing").forEach { (path, why) ->
            val e = assertThrows(path, BuildException::class.java) { WebAppBuilder.build(without(path), File(tmp, "x.apk"), WebAppSpec(profile, 1, icons), key) }
            assertTrue("${e.message}", e.message.orEmpty().contains(why))
        }
    }

    @Test
    fun extrasStayInsideTheShrimplAssets() {
        listOf("assets/other.json", WebAppApk.Paths.PROFILE, "assets/shrimpl/../x").forEach { path ->
            assertThrows(BuildException::class.java) { build(WebAppSpec(profile, 1, extras = mapOf(path to byteArrayOf(1)))) }
        }
    }
}
