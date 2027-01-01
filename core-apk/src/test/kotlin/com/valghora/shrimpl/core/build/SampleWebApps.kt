package com.valghora.shrimpl.core.build

import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileCodec
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Builds sample web apps for trying on a device, only when SHRIMPL_SAMPLES_OUT names a directory:
 *
 *     SHRIMPL_SAMPLES_OUT=/tmp/samples ./gradlew :core-apk:test --tests '*SampleWebApps*'
 *
 * Both are signed with one key, made for the run, as Shrimpl will do.
 */
class SampleWebApps {
    @Test
    fun buildSamples() {
        val out = System.getenv("SHRIMPL_SAMPLES_OUT")?.let(::File)
        assumeTrue("set SHRIMPL_SAMPLES_OUT to build sample web apps", out != null)
        out!!.mkdirs()
        val example = ProfileCodec.decodeStrict(javaClass.getResource("/profiles/example.json")!!.readText())
        val github = Profile(
            name = "GitHub",
            appId = "github",
            startUrl = "https://github.com/",
            internalDomains = listOf("github.com", "githubusercontent.com", "githubassets.com"),
            iconBackground = "#181717",
            headerColor = "#0D1117",
        )
        for (profile in listOf(example, github)) {
            val built = WebAppBuilder.build(TemplateFixture.apk, File(out, "${profile.appId}.apk"), WebAppSpec(profile, 1), TemplateFixture.key)
            println("${built.apk}: ${built.packageName} ${built.versionName} signer ${built.signerFingerprint}")
        }
    }
}
