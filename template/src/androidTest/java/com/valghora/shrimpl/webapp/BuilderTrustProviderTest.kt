package com.valghora.shrimpl.webapp

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.runtime.AppOptionsSender
import java.security.MessageDigest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/TEMPLATE_SPEC.md T5.9 on a real package manager: an app declaring Shrimpl's App options action
 * (the test APK's [RogueOptionsProvider]) is visible to the web app, yet the web app uses it only when
 * it is the builder named in the APK, signed with that builder's certificate.
 */
@RunWith(AndroidJUnit4::class)
class BuilderTrustProviderTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val testPackage = instrumentation.context.packageName
    private val rogue = "com.valghora.shrimpl.template.test.rogue"
    private val sender = AppOptionsSender(WebApp.session)

    @After
    fun stopSender() = sender.shutdown()

    /** The test APK's signing certificate as BuilderIdentity writes it. */
    private fun testSigner(): String {
        val info = target.packageManager.getPackageInfo(
            testPackage,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
        val cert = requireNotNull(info.signingInfo?.apkContentsSigners?.firstOrNull()) { "the test APK has no signer" }
        return MessageDigest.getInstance("SHA-256").digest(cert.toByteArray()).joinToString(":") { "%02X".format(it) }
    }

    @Test
    fun theOtherProviderIsVisibleToTheApp() {
        val authorities = target.packageManager
            .queryIntentContentProviders(Intent(AppOptionsSync.ACTION), PackageManager.ResolveInfoFlags.of(0))
            .mapNotNull { it.providerInfo?.authority }
        assertTrue("the test's provider isn't visible, so the checks below would prove nothing", rogue in authorities)
    }

    @Test
    fun withoutABuilderNoProviderIsUsed() {
        assertEquals(emptyList<String>(), sender.builderAuthorities(null))
    }

    @Test
    fun anotherPackageIsNotUsed() {
        val shrimpl = BuilderIdentity("com.valghora.shrimpl", testSigner())
        assertTrue(rogue !in sender.builderAuthorities(shrimpl))
    }

    @Test
    fun theBuildersPackageWithAnotherCertificateIsNotUsed() {
        val otherKey = BuilderIdentity(testPackage, (0 until 32).joinToString(":") { "AB" })
        assertEquals(emptyList<String>(), sender.builderAuthorities(otherKey))
    }

    @Test
    fun theBuilderSignedWithItsCertificateIsUsed() {
        assertEquals(listOf(rogue), sender.builderAuthorities(BuilderIdentity(testPackage, testSigner())))
    }
}
