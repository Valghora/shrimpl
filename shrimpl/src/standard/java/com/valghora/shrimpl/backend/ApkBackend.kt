package com.valghora.shrimpl.backend

import android.content.Context
import android.content.pm.PackageManager
import com.valghora.shrimpl.R
import com.valghora.shrimpl.apkbuilder.ApkBuilder
import com.valghora.shrimpl.apkbuilder.InstallResult
import com.valghora.shrimpl.apkbuilder.Installer
import com.valghora.shrimpl.apkbuilder.SigningKeyStore
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.build.SigningKey
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.data.InstalledApps
import kotlin.coroutines.cancellation.CancellationException

/**
 * The APK builder included in Shrimpl (docs/SHRIMPL_SPEC.md R4.6), installing with the [preferred] method, which is
 * the one chosen in Settings (R6.2). Invariant: outside this package, `store` and the standard build's own source set,
 * nothing in Shrimpl names a class of the builder's; `scripts/check_rules.sh` checks it.
 */
class ApkBackend(private val context: Context, val builder: ApkBuilder, private val preferred: () -> Installer) : BuildingBackend {
    constructor(context: Context, installers: Installers) :
        this(context, ApkBuilder(context, session = installers.session), installers::preferred)

    override val ref = BackendRef.APK_BUILDER
    override val card = BackendCard({ it.getString(R.string.open_as_native) }, { it.getString(R.string.open_as_native_detail) }, R.drawable.ic_section_install)
    override val templateVersion: Int get() = builder.template.version
    override val key: BackendKey = StoredKey(builder.keys)

    override fun asking(workId: String) = builder.asking(workId)

    override fun agreed(workId: String) = builder.agreed(workId)

    override fun showQuestion(workId: String) = builder.showQuestion(workId)

    override fun signerForBuild(): String = builder.keys.getOrCreate().fingerprint

    override suspend fun run(work: BackendWork, observer: WorkObserver) =
        builder.run(work, if (work.systemInstaller) builder.session else preferred(), owner(), observer)

    override fun cancel(workId: String) = builder.cancel(workId)

    override suspend fun remove(packageName: String): RemoveResult {
        val result = try {
            preferred().uninstall(packageName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The caller has no handler: an installer's exception becomes the message, not a crash.
            InstallResult.Failure(e.message ?: e.javaClass.simpleName)
        }
        return when (result) {
            InstallResult.Success -> RemoveResult.Removed
            InstallResult.NeedsUnknownSources, InstallResult.Cancelled -> RemoveResult.Kept
            is InstallResult.Failure -> RemoveResult.Failed(result.message)
        }
    }

    override suspend fun giveUp(app: SavedApp): Boolean = builder.session.giveUp(app.packageName).contains(app.build?.session)

    override suspend fun goOn(workId: String, app: SavedApp): AppResult? {
        val build = app.build ?: return null
        // As it was built: the template and the key can have been replaced since.
        return builder.goOn(workId, build.session ?: return null, AppResult.Installed(build.templateVersion, build.signerFingerprint))
    }

    /**
     * This Shrimpl's package and signing certificate (T5.9), for the apps' [BuilderIdentity] entry, so an app takes live
     * settings and filter lists from no other provider. Null without a certificate, which never happens on a real device.
     */
    private fun owner(): BuilderIdentity? {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
        return InstalledApps.signerFingerprint(info).ifEmpty { null }?.let { BuilderIdentity(context.packageName, it) }
    }
}

/** The builder's [keys] as Shrimpl's settings use them. */
private class StoredKey(private val keys: SigningKeyStore) : BackendKey {
    private class Backup(val key: SigningKey) : KeyBackup {
        override val fingerprint: String get() = key.fingerprint
    }

    override fun fingerprint() = readable { keys.current()?.fingerprint }

    override fun export(password: CharArray) = readable { keys.export(password) }

    override fun read(backup: ByteArray, password: CharArray): KeyBackup = readable { Backup(keys.read(backup, password)) }

    override fun replace(backup: KeyBackup) = keys.replace((backup as Backup).key)

    private fun <T> readable(work: () -> T): T = try {
        work()
    } catch (e: SigningKeyException) {
        throw KeyUnreadableException(e)
    }
}
