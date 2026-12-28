package com.valghora.shrimpl.core.records

import com.valghora.shrimpl.core.apk.TemplateApk
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * docs/SHRIMPL_SPEC.md R11.6: a web app's APK carries enough to list it again after a reinstall. The APKs here are the
 * template with the entries a builder replaces and adds; `:core-apk` tests that its builder makes them so.
 */
class EmbeddedRecordTest {
    private val tmp: File = Files.createTempDirectory("embedded").toFile()

    private val profile = Profile(
        name = "Example",
        appId = "example",
        startUrl = "https://example.com/",
        internalDomains = listOf("example.com"),
        iconBackground = "#3367D6",
        headerColor = "#FFFFFF",
    )
    private val installed = EmbeddedRecord.Installed(
        packageName = "com.valghora.shrimpl.app.example",
        versionCode = 3,
        versionName = "7.3",
        signerFingerprint = "AA:BB",
        firstInstalled = 100,
        lastUpdated = 200,
    )
    private val website = byteArrayOf(9, 8, 7)
    private val custom = byteArrayOf(1, 2)
    private val options = IconOptions(
        IconOptions.Option.CUSTOM,
        brand = IconRecord.glyph("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\"><path d=\"M0 0h24v24H0z\"/></svg>".toByteArray(), "simple-icons 'x'"),
        website = IconRecord.image(maskable = false, origin = "web manifest icon", file = IconOptions.WEBSITE_IMAGE),
        custom = IconRecord.image(maskable = true, origin = "Photos", file = IconOptions.CUSTOM_IMAGE),
    )

    @After
    fun tearDown() {
        tmp.deleteRecursively()
    }

    /** The template as an app's APK: its profile, and [extras] beside it. */
    private fun build(extras: Map<String, ByteArray>): File {
        val out = File(tmp, "app.apk")
        val entries = mapOf(WebAppApk.Paths.PROFILE to ProfileCodec.encode(profile).toByteArray()) + extras
        ZipFile(TemplateApk.file).use { template ->
            ZipOutputStream(out.outputStream()).use { zip ->
                fun add(name: String, data: ByteArray) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data)
                    zip.closeEntry()
                }
                template.entries().asSequence().filter { it.name !in entries }.forEach { entry -> add(entry.name, template.getInputStream(entry).use { it.readBytes() }) }
                entries.forEach(::add)
            }
        }
        return out
    }

    private val images = mapOf(IconOptions.WEBSITE_IMAGE to website, IconOptions.CUSTOM_IMAGE to custom)

    @Test
    fun recoversTheTemplateVersionFromNewerVersionNames() {
        val apk = build(EmbeddedRecord.entries(options, images::getValue))
        fun templateOf(versionName: String) =
            ZipFile(apk).use { EmbeddedRecord.recover(it, installed.copy(versionName = versionName)) { _, _ -> error("not needed") } }.record.templateVersion
        assertEquals("R11.8: template 1.2.3, build 3", 123, templateOf("1.2.3.3"))
        assertEquals("R11.8: a major.minor template, 1.4", 104, templateOf("1.4.3"))
    }

    @Test
    fun recoversProfileIconsAndImages() {
        val apk = build(EmbeddedRecord.entries(options, images::getValue))
        val recovered = ZipFile(apk).use { EmbeddedRecord.recover(it, installed) { _, _ -> error("not needed") } }
        val record = recovered.record
        assertEquals(profile, record.profile)
        assertEquals(options, record.icons)
        assertEquals(options.icon, record.icon)
        assertEquals(3, record.buildNumber)
        assertEquals("a name from before R11.8 (template 7, build 3)", 7, record.templateVersion)
        assertEquals("AA:BB", record.signerFingerprint)
        assertEquals(100L, record.createdAt)
        assertEquals(200L, record.updatedAt)
        assertArrayEquals(website, recovered.images.getValue(IconOptions.WEBSITE_IMAGE))
        assertArrayEquals(custom, recovered.images.getValue(IconOptions.CUSTOM_IMAGE))
    }

    @Test
    fun olderAppsComeBackWithTheirDrawnIcon() {
        val apk = build(emptyMap())
        val drawn = byteArrayOf(5, 5)
        var layers: Pair<Int, Int>? = null
        val recovered = ZipFile(apk).use { zip ->
            EmbeddedRecord.recover(zip, installed) { background, foreground ->
                layers = background.size to foreground.size
                drawn
            }
        }
        val drawnLayers = checkNotNull(layers) { "the icon layers weren't drawn" }
        assertEquals(true, drawnLayers.first > 0 && drawnLayers.second > 0)
        val icons = recovered.record.iconOptions
        assertEquals(IconOptions.Option.CUSTOM, icons.selected)
        assertEquals(EmbeddedRecord.DRAWN_ORIGIN, icons.custom?.origin)
        assertEquals(IconRecord.Kind.LETTER, icons.website.kind)
        assertArrayEquals(drawn, recovered.images.getValue(IconOptions.CUSTOM_IMAGE))

        val undrawable = ZipFile(apk).use { zip -> EmbeddedRecord.recover(zip, installed) { _, _ -> null } }
        assertEquals(IconOptions.Option.WEBSITE, undrawable.record.iconOptions.selected)
        assertNull(undrawable.record.iconOptions.custom)
        assertEquals(emptyMap<String, ByteArray>(), undrawable.images)
    }

    @Test
    fun rejectsMismatchesAndBadVersions() {
        val apk = build(emptyMap())
        ZipFile(apk).use { zip ->
            assertThrows(EmbeddedRecord.RecoveryException::class.java) {
                EmbeddedRecord.recover(zip, installed.copy(packageName = "com.valghora.shrimpl.app.other")) { _, _ -> null }
            }
            assertThrows(EmbeddedRecord.RecoveryException::class.java) {
                EmbeddedRecord.recover(zip, installed.copy(versionName = "x")) { _, _ -> null }
            }
            assertThrows(EmbeddedRecord.RecoveryException::class.java) {
                EmbeddedRecord.recover(zip, installed.copy(versionCode = 0)) { _, _ -> null }
            }
        }
        // The template itself has no record for this package, and a corrupt icons.json is reported.
        val corrupt = build(mapOf(EmbeddedRecord.ICONS to "{".toByteArray()))
        ZipFile(corrupt).use { zip ->
            assertThrows(EmbeddedRecord.RecoveryException::class.java) { EmbeddedRecord.recover(zip, installed) { _, _ -> null } }
        }
        val missingImage = build(EmbeddedRecord.entries(options, images::getValue).filterKeys { !it.endsWith(IconOptions.CUSTOM_IMAGE) })
        ZipFile(missingImage).use { zip ->
            assertThrows(EmbeddedRecord.RecoveryException::class.java) { EmbeddedRecord.recover(zip, installed) { _, _ -> null } }
        }
    }

    /** Which Shrimpl an app belongs to, where two are installed. */
    @Test
    fun tellsWhichShrimplBuiltAnApp() {
        val play = BuilderIdentity("com.valghora.shrimpl.play", "AA")
        fun builder(extras: Map<String, ByteArray>) = ZipFile(build(extras)).use(EmbeddedRecord::builder)
        assertEquals(play, builder(mapOf(BuilderIdentity.ASSET to BuilderIdentity.encode(play))))
        assertNull(builder(emptyMap()))
        assertNull(builder(mapOf(BuilderIdentity.ASSET to "{}".toByteArray())))
    }

    @Test
    fun anOversizedEntryIsRejected() {
        val huge = ByteArray(EmbeddedRecord.MAX_ENTRY_BYTES + 1)
        val apk = build(EmbeddedRecord.entries(options, mapOf(IconOptions.WEBSITE_IMAGE to website, IconOptions.CUSTOM_IMAGE to huge)::getValue))
        ZipFile(apk).use { zip ->
            assertThrows(EmbeddedRecord.RecoveryException::class.java) { EmbeddedRecord.recover(zip, installed) { _, _ -> null } }
        }
    }
}
