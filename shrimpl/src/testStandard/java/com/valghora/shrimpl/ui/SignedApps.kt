package com.valghora.shrimpl.ui

import android.content.pm.Signature
import android.content.pm.SigningInfo
import com.valghora.shrimpl.NoPacing
import com.valghora.shrimpl.apkbuilder.ApkBuilder
import com.valghora.shrimpl.backend.ApkBackend
import com.valghora.shrimpl.core.build.SigningKeys
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.data.FakeKeystore
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf

// What tests do with the APK builder and its signing key, which only the standard build has (docs/SHRIMPL_SPEC.md R12.8).

/** The APK builder of [app]'s container. */
internal val TestApps.builder: ApkBuilder get() = (app.container.backends.builder as ApkBackend).builder

/** Gives Shrimpl a signing key, and [records] the same one, so they can be updated rather than only fixed (R5.1, R11.7). */
internal fun TestApps.sign(vararg records: WebAppRecord) {
    withKey { }
    runBlocking { records.forEach { record -> app.container.store.update(record.appId) { it.copy(signerFingerprint = key.fingerprint) } } }
}

/** Runs [block], which builds for real, without waiting for the pace of builds or for a signing key: making one takes seconds. */
internal fun <T> TestApps.withKey(block: () -> T): T = FakeKeystore.use {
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
internal fun TestApps.installBuild(record: WebAppRecord, number: Int) = install(record, number, signedWithKey())

/** What Android says of an app signed with the key of [sign]. */
internal fun TestApps.signedWithKey() = SigningInfo().also { shadowOf(it).setSignatures(arrayOf(Signature(key.certificate.encoded))) }
