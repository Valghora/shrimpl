package com.valghora.shrimpl.build

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.data.SigningKeyStore
import com.valghora.shrimpl.data.TemplateProvider
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.icons.IconRenderer
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.core.MinDuration
import com.valghora.shrimpl.core.build.BuildCancelledException
import com.valghora.shrimpl.core.build.BuildException
import com.valghora.shrimpl.core.build.WebAppBuilder
import com.valghora.shrimpl.core.build.WebAppSpec
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.resolvedIconForeground
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppRecord
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * What to build: settings, icon options, images that are new or changed (by file name), and the
 * existing record; for a new app, the [siteColors] discovery found (R3.3), which the record keeps.
 */
class BuildRequest(
    val profile: Profile,
    val icons: IconOptions,
    val newImages: Map<String, ByteArray>,
    val existing: WebAppRecord?,
    val siteColors: SiteColors? = null,
)

/**
 * How a build ended (R3.4): installed and saved, waiting for "Install unknown apps", cancelled, or failed.
 */
sealed interface BuildOutcome {
    data class Installed(val record: WebAppRecord) : BuildOutcome

    data object NeedsUnknownSources : BuildOutcome

    /** The user cancelled the install in the system installer (R6.5); nothing was saved. */
    data object Cancelled : BuildOutcome

    /** [otherKey]: the installed copy is signed with another key, so Android refused the update (R3.4). */
    data class Failed(val message: String, val installMethodUnavailable: Boolean = false, val otherKey: Boolean = false) : BuildOutcome
}

/**
 * Makes and installs a web app (docs/SHRIMPL_SPEC.md R8, R6): renders the icon, builds and signs from
 * the template, installs, and only then saves the record, so a failed install never uses up a build
 * number (R11.3). It runs off the main thread, can be cancelled before the install, and reports each
 * stage (R8.6).
 */
class WebAppFactory(
    private val context: Context,
    private val store: WebAppStore,
    private val keys: SigningKeyStore,
    private val template: TemplateProvider,
) {
    enum class Stage { RENDERING_ICON, BUILDING, SIGNING, VERIFYING, INSTALLING }

    /**
     * This Shrimpl's package and signing certificate (T5.9), as the app's [BuilderIdentity] entry, so the
     * app takes live settings and filter lists from no other provider. Without a certificate (never
     * on a real device) the entry is left out, and the app takes them from nobody.
     */
    private fun builderIdentity(): Map<String, ByteArray> {
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
        val signer = InstalledApps.signerFingerprint(info).ifEmpty { return emptyMap() }
        return mapOf(BuilderIdentity.ASSET to BuilderIdentity.encode(BuilderIdentity(context.packageName, signer)))
    }

    /**
     * Builds [request] and installs it with [installer], reporting each stage. The record is
     * saved only after the install succeeds (R11.3); the built APK is deleted either way.
     */
    suspend fun build(request: BuildRequest, installer: Installer, onStage: (Stage) -> Unit): BuildOutcome {
        val stages = StagePacer(onStage)
        val profile = request.profile
        val buildNumber = request.existing?.nextBuildNumber ?: WebAppRecord.FIRST_BUILD
        val output = File(context.cacheDir, "builds/${profile.appId}-$buildNumber.apk")
        try {
            stages.next(Stage.RENDERING_ICON)
            val icons = withContext(Dispatchers.Default) {
                val source = request.icons.icon.toSource { file -> request.newImages[file] ?: store.image(profile.appId, file) }
                IconRenderer.render(source, profile.iconBackground.toColorInt(), profile.resolvedIconForeground.toColorInt(), IconOptions.letterFor(profile.name))
            }

            stages.next(Stage.BUILDING)
            val active = coroutineContext
            val built = withContext(Dispatchers.IO) {
                output.parentFile?.mkdirs()
                val key = keys.getOrCreate()
                // R11.6: the icon options travel with the app, so a reinstalled Shrimpl can list it again.
                val embedded = EmbeddedRecord.entries(request.icons) { file -> request.newImages[file] ?: store.image(profile.appId, file) } +
                    builderIdentity()
                WebAppBuilder.build(
                    template = template.file(),
                    output = output,
                    spec = WebAppSpec(profile, buildNumber, icons, extras = embedded),
                    key = key,
                    onStage = { stage ->
                        when (stage) {
                            WebAppBuilder.Stage.PATCHING -> Unit
                            // Reported from the builder's own (IO) thread, so these wait by blocking it.
                            WebAppBuilder.Stage.SIGNING -> stages.nextBlocking(Stage.SIGNING)
                            WebAppBuilder.Stage.VERIFYING -> stages.nextBlocking(Stage.VERIFYING)
                        }
                    },
                    isCancelled = { !active.isActive },
                )
            }

            stages.next(Stage.INSTALLING)
            return when (val result = installer.install(built.apk)) {
                InstallResult.Success -> {
                    val now = System.currentTimeMillis()
                    val before = request.existing
                    val record = if (before == null) {
                        WebAppRecord.create(profile, request.icons, template.version, built.signerFingerprint, now, request.siteColors)
                            .also { store.save(it, request.newImages) }
                    } else {
                        fun installed(record: WebAppRecord) =
                            record.installed(profile, request.icons, buildNumber, template.version, built.signerFingerprint, now, before.profile)
                        // Removed from the list during the build, it is installed all the same, so it is listed again.
                        store.update(before.appId, request.newImages, ::installed) ?: installed(before).also { store.save(it, request.newImages) }
                    }
                    BuildOutcome.Installed(record)
                }
                InstallResult.NeedsUnknownSources -> BuildOutcome.NeedsUnknownSources
                InstallResult.Cancelled -> BuildOutcome.Cancelled
                is InstallResult.Failure -> BuildOutcome.Failed(result.message, result.methodUnavailable, result.otherKey)
            }
        } catch (e: BuildCancelledException) {
            throw kotlinx.coroutines.CancellationException(e.message)
        } catch (e: BuildException) {
            return BuildOutcome.Failed(e.message ?: "The build failed")
        } catch (e: IconException) {
            return BuildOutcome.Failed(e.message ?: "The icon could not be drawn")
        } catch (e: java.io.IOException) {
            return BuildOutcome.Failed(e.message ?: "Reading or writing failed")
        } catch (e: java.security.GeneralSecurityException) {
            return BuildOutcome.Failed("Signing failed: ${e.message}")
        } catch (e: com.valghora.shrimpl.core.build.SigningKeyException) {
            return BuildOutcome.Failed(e.message ?: "The signing key is unusable")
        } finally {
            output.delete()
        }
    }
}

/**
 * Shows each build stage for at least [MIN_STAGE_MS] before the next (R3.4, [MinDuration]). Stages come
 * from the build's coroutine ([next]) and from the builder's own thread ([nextBlocking]), one at a time.
 */
private class StagePacer(private val onStage: (WebAppFactory.Stage) -> Unit) {
    private val pacer = MinDuration(MIN_STAGE_MS, SystemClock::elapsedRealtime)

    suspend fun next(stage: WebAppFactory.Stage) {
        delay(pacer.remaining())
        show(stage)
    }

    fun nextBlocking(stage: WebAppFactory.Stage) {
        Thread.sleep(pacer.remaining())
        show(stage)
    }

    private fun show(stage: WebAppFactory.Stage) {
        pacer.shown()
        onStage(stage)
    }

    private companion object {
        const val MIN_STAGE_MS = 500L
    }
}
