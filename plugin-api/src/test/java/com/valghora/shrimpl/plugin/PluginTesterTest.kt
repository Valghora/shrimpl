package com.valghora.shrimpl.plugin

import android.util.Xml
import com.android.apksig.ApkSigner
import com.android.apksig.KeyConfig
import com.valghora.shrimpl.core.build.SigningKeys
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParserException
import java.io.File
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** What an author learns from the first test (docs/SHRIMPL_SPEC.md R17.2, R17.3). The app looked at is the one these tests run in. */
@RunWith(RobolectricTestRunner::class)
class PluginTesterTest {
    class Plugin : PluginService() {
        var signer: String? = MakerInfo.signerOf(KEY.certificate)
        override val maker = object : AppMaker {
            override suspend fun info() = MakerInfo(emptySet(), version = 1, signer, keyCopied = true, localNetwork = true, asks = true)

            override suspend fun work(job: SiteJob) = Unit
        }
    }

    private val service = Robolectric.setupService(Plugin::class.java)
    private val tester = PluginTester(service)
    private val apk = Properties().apply { load(requireNotNull(ClassLoader.getSystemResourceAsStream("com/android/tools/test_config.properties"))) }
        .getProperty("android_resource_apk").let(::File)

    /** Another app than this one, whose manifest says [to] in place of [from], which is as long, with [files] for the site. */
    private fun app(from: String = "none", to: String = "none", files: List<String> = listOf("icons.json")): File = signed(unsigned(from, to, files))

    private fun unsigned(from: String, to: String, files: List<String>) = File.createTempFile("made", ".apk", service.cacheDir).also { made ->
        ZipFile(apk).use { zip ->
            ZipOutputStream(made.outputStream()).use { out ->
                // A letter for each byte, whether the manifest has its texts in UTF-8 or in UTF-16.
                val letters = Charsets.ISO_8859_1
                val manifest = listOf(Charsets.UTF_8, Charsets.UTF_16LE).fold(zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes().toString(letters)) { all, charset ->
                    fun String.written() = toByteArray(charset).toString(letters)
                    all.replace(service.packageName.written(), MADE.written()).replace(from.written(), to.written())
                }.toByteArray(letters)
                (files.associate { "assets/shrimpl/$it" to byteArrayOf(1) } + mapOf("AndroidManifest.xml" to manifest)).forEach { (name, content) ->
                    out.putNextEntry(ZipEntry(name))
                    out.write(content)
                }
            }
        }
    }

    private fun signed(apk: File) = File.createTempFile("signed", ".apk", service.cacheDir).also {
        val signer = ApkSigner.SignerConfig.Builder("test", KeyConfig.Jca(KEY.privateKey), listOf(KEY.certificate)).build()
        ApkSigner.Builder(listOf(signer)).setInputApk(apk).setOutputApk(it).setV1SigningEnabled(false).build().sign()
    }

    private fun why(apk: File, version: Int = 0, packageName: String = MADE): String {
        val site = Site("s", SiteAction.MAKE, "", "", SiteSettings.of("{}"), SiteApp(packageName, version), null, mapOf("icons.json" to byteArrayOf()))
        return try {
            runBlocking { tester.checkApp(apk, site) }.let { "" }
        } catch (e: IllegalStateException) {
            e.message.orEmpty()
        }
    }

    /** Without the label the app works with one Shrimpl and is missing in the other, which nobody would find out by themselves. */
    @Test
    fun anAppSaysWhatItLacks() {
        assertEquals("", why(app()))
        val cases = mapOf(
            "WEB_APP" to why(app("shrimpl.action.WEB_APP", "shrimpl.action.WEB_APX")),
            "LAUNCHER" to why(app("category.LAUNCHER", "category.LAUNCHEX")),
            "org.example" to why(app(), packageName = "org.example"),
            "version code" to why(app(), version = 5),
            "icons.json" to why(app(files = emptyList())),
            "the signer the plugin names" to app().let { service.signer = "ab".repeat(32); why(it).also { service.signer = MakerInfo.signerOf(KEY.certificate) } },
            "certificates []" to why(unsigned("none", "none", listOf("icons.json"))),
            "names no signer" to app().let { service.signer = null; why(it) },
        )
        cases.forEach { (what, said) -> assertTrue("$what: $said", what in said) }
    }

    /** A typo in the XML would otherwise count as another value, or as an ability of a later version. */
    @Test
    fun aWrongXmlSaysWhatIsWrong() {
        fun read(xml: String) = PluginManifest.parse(Xml.newPullParser().apply { setInput(xml.reader()) })
        fun ability(attributes: String) = "<shrimpl-plugin api=\"1\"><ability $attributes/></shrimpl-plugin>"
        assertEquals(1 to listOf(Offered("a", 1, needed = true), Offered("b", 2, needed = false)), read("<shrimpl-plugin api=\"1\"><ability name=\"a\"/><ability name=\"b\" version=\"2\" needed=\"false\"/></shrimpl-plugin>"))
        val cases = mapOf(
            "version=\"one\"" to ability("name=\"a\" version=\"one\""),
            "needed=\"no\"" to ability("name=\"a\" needed=\"no\""),
            "without a name" to ability("nane=\"a\""),
            "api=\"x\"" to "<shrimpl-plugin api=\"x\"/>",
        )
        // One written for a later connection can have another form there; it is too new, and not broken.
        assertEquals(2 to emptyList<Offered>(), read("<shrimpl-plugin api=\"2\"><ability key=\"a\" version=\"1.5\"/></shrimpl-plugin>"))
        cases.forEach { (what, xml) ->
            val said = assertThrows(what, XmlPullParserException::class.java) { read(xml) }.message.orEmpty()
            assertTrue("$what: $said", what in said)
        }
    }

    private companion object {
        val KEY = SigningKeys.generate()

        /** As long as the package of these tests. */
        const val MADE = "com.valghora.shrimpl.plugin.made"
    }
}
