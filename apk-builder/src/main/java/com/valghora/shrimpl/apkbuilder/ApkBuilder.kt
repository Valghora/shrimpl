package com.valghora.shrimpl.apkbuilder

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import com.valghora.shrimpl.core.MinDuration
import com.valghora.shrimpl.core.backend.AppContents
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.build.BuildCancelledException
import com.valghora.shrimpl.core.build.BuildException
import com.valghora.shrimpl.core.build.SigningKeyException
import com.valghora.shrimpl.core.build.WebAppBuilder
import com.valghora.shrimpl.core.build.WebAppSpec
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.records.BuilderIdentity
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Makes and installs web apps (docs/SHRIMPL_SPEC.md R8, R6) for the Shrimpl that asks: builds and signs each from the
 * template and installs it. It keeps no record of them, which is Shrimpl's to do. It knows nothing of Shrimpl's screens
 * or settings, so a plugin app can hold it as well (R4.6).
 */
class ApkBuilder(
    private val context: Context,
    val keys: SigningKeyStore = SigningKeyStore(context),
    val template: TemplateProvider = TemplateProvider(context),
    val session: SessionInstaller = SessionInstaller(context),
) {
    /** The work whose install or uninstall was cancelled while Android was asked: it stops there, whatever came of it. */
    private val stopping: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * Does [work] with [installer], telling [observer] how it goes. A failure doesn't stop the rest; an install or
     * uninstall turned down does, and so does a missing permission. Cancelling the coroutine stops a build before its
     * install, and abandons an install that waits. [owner] is the Shrimpl the apps belong to (T5.9); without
     * one (never on a real device) they take live settings from nobody.
     */
    suspend fun run(work: BackendWork, installer: Installer, owner: BuilderIdentity?, observer: WorkObserver) {
        try {
            for (i in work.apps.indices) {
                val result = one(work, i, installer, owner, observer) ?: continue
                currentCoroutineContext().ensureActive()
                observer.ended(i, result)
                if (result == AppResult.Cancelled || result == AppResult.NeedsPermission || work.id in stopping) return
            }
        } finally {
            stopping -= work.id
        }
    }

    /** Uninstalls the app at [i] if it has to go first (R11.7), and builds it; null when it is left out. */
    private suspend fun one(work: BackendWork, i: Int, installer: Installer, owner: BuilderIdentity?, observer: WorkObserver): AppResult? = try {
        val app = work.apps[i]
        observer.next(i)?.let { contents ->
            val removeFirst = app.removeFirst && !hasOurKey(app.packageName)
            val removed = if (removeFirst) remove(app.packageName, installer, work.id) else InstallResult.Success
            currentCoroutineContext().ensureActive()
            if (removeFirst && removed == InstallResult.Success) observer.removed(i)
            when {
                removed is InstallResult.Failure -> AppResult.Failed(removed.message, removed.methodUnavailable)
                removed == InstallResult.NeedsUnknownSources -> AppResult.NeedsPermission
                // Turned down, the app stays as it was; cancelled too late to keep it, it is gone.
                removed == InstallResult.Cancelled || work.id in stopping -> AppResult.Cancelled
                else -> build(contents, installer, owner, work.id, onSession = { observer.installing(i, it) }) { observer.building(i, it) }
            }
        }
    } catch (e: BuildCancelledException) {
        throw CancellationException(e.message)
    } catch (e: BuildException) {
        AppResult.Failed(e.message ?: "The build failed")
    } catch (e: IconException) {
        AppResult.Failed(e.message ?: "The icon could not be drawn")
    } catch (e: IOException) {
        AppResult.Failed(e.message ?: "Reading or writing failed")
    } catch (e: GeneralSecurityException) {
        AppResult.Failed("Signing failed: ${e.message}")
    } catch (e: SigningKeyException) {
        AppResult.Failed(e.message ?: "The signing key is unusable")
    }

    /**
     * Uninstalls [packageName]; one that is gone already counts as uninstalled, as Android would refuse to do it again.
     * The install's permission comes first, also where Android itself would ask for it with the install: one that isn't given
     * would leave the app uninstalled.
     */
    private suspend fun remove(packageName: String, installer: Installer, work: String): InstallResult = when {
        !withContext(Dispatchers.IO) { isInstalled(packageName) } -> InstallResult.Success
        installer.needsUnknownSources() -> InstallResult.NeedsUnknownSources
        else -> installer.uninstall(packageName, work)
    }

    /**
     * Whether the installed [packageName] has the key that signs its next build, so that it can be updated and keeps its data: the key can
     * have been imported since the app was found to have another (R11.7).
     */
    private suspend fun hasOurKey(packageName: String): Boolean = withContext(Dispatchers.IO) {
        val ours = keys.current()?.certificate?.encoded ?: return@withContext false
        try {
            val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            context.packageManager.getPackageInfo(packageName, flags).signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray().contentEquals(ours)
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** Builds and installs one app, reporting each stage (R8.6); the built APK is deleted either way. */
    private suspend fun build(
        contents: AppContents,
        installer: Installer,
        owner: BuilderIdentity?,
        work: String,
        onSession: suspend (Int) -> Unit,
        onStage: (BuildStage) -> Unit,
    ): AppResult {
        val stages = StagePacer(onStage)
        val output = File(context.cacheDir, "builds/${contents.profile.appId}-${contents.buildNumber}.apk")
        try {
            stages.next(BuildStage.RENDERING_ICON)
            val icons = contents.icons()

            stages.next(BuildStage.BUILDING)
            val active = currentCoroutineContext()
            val built = withContext(Dispatchers.IO) {
                output.parentFile?.mkdirs()
                val identity = owner?.let { mapOf(BuilderIdentity.ASSET to BuilderIdentity.encode(it)) }.orEmpty()
                WebAppBuilder.build(
                    template = template.file(),
                    output = output,
                    spec = WebAppSpec(contents.profile, contents.buildNumber, icons, extras = contents.entries + identity),
                    key = keys.getOrCreate(),
                    onStage = { stage ->
                        when (stage) {
                            WebAppBuilder.Stage.PATCHING -> Unit
                            // Reported from the builder's own (IO) thread, so these wait by blocking it.
                            WebAppBuilder.Stage.SIGNING -> stages.nextBlocking(BuildStage.SIGNING)
                            WebAppBuilder.Stage.VERIFYING -> stages.nextBlocking(BuildStage.VERIFYING)
                        }
                    },
                    isCancelled = { !active.isActive },
                )
            }

            stages.next(BuildStage.INSTALLING)
            return ended(installer.install(built.apk, work, onSession), AppResult.Installed(template.version, built.signerFingerprint))
        } finally {
            output.delete()
        }
    }

    /** What an install that ended with [result] means for its app, which is [installed] if it succeeded. */
    private fun ended(result: InstallResult, installed: AppResult.Installed): AppResult = when (result) {
        InstallResult.Success -> installed
        InstallResult.NeedsUnknownSources -> AppResult.NeedsPermission
        InstallResult.Cancelled -> AppResult.Cancelled
        is InstallResult.Failure -> AppResult.Failed(result.message, result.methodUnavailable, result.otherKey)
    }

    /**
     * Waits for the install in [sessionId] that an earlier process or window of Shrimpl left Android working on
     * ([SessionInstaller.giveUp]), as part of the work [workId]: the app is [installed] then. Null when nobody heard how it ended.
     */
    suspend fun goOn(workId: String, sessionId: Int, installed: AppResult.Installed): AppResult? = try {
        session.goOn(sessionId, workId)?.let { ended(it, installed) }
    } finally {
        stopping -= workId
    }

    /** The install or uninstall of the work [workId] that Android asks the user about, if any (R6.5). */
    private fun question(workId: String): Question? = session.questions.value.firstOrNull { it.work == workId }

    /** Whether Android asks the user about the work [workId] now. */
    fun asking(workId: String): Flow<Boolean> = session.questions.map { questions -> questions.any { it.work == workId } }.distinctUntilChanged()

    /** Whether the user has agreed to the install of the work [workId], and Android works on it now. */
    fun agreed(workId: String): Flow<Boolean> = session.agreed.map { workId in it }.distinctUntilChanged()

    /** Brings back Android's question about the work [workId]. */
    fun showQuestion(workId: String) {
        question(workId)?.let(session::show)
    }

    /**
     * Cancels the install of the work [workId] that Android has, or the uninstall that it asks the user about:
     * Android's answer still counts, and the work ends after it. False when there is none: cancelling [run]'s coroutine
     * ends it.
     */
    fun cancel(workId: String): Boolean {
        val question = question(workId)
        if (question == null && !session.isUnderway(workId)) return false
        stopping += workId
        if (question != null) session.cancel(question) else session.cancelUnderway(workId)
        return true
    }
}

/**
 * Shows each build stage for at least [MIN_STAGE_MS] before the next (R3.4, [MinDuration]). Stages come
 * from the build's coroutine ([next]) and from the builder's own thread ([nextBlocking]), one at a time.
 */
private class StagePacer(private val onStage: (BuildStage) -> Unit) {
    private val pacer = MinDuration(MIN_STAGE_MS, SystemClock::elapsedRealtime)

    suspend fun next(stage: BuildStage) {
        delay(pacer.remaining())
        show(stage)
    }

    fun nextBlocking(stage: BuildStage) {
        Thread.sleep(pacer.remaining())
        show(stage)
    }

    private fun show(stage: BuildStage) {
        pacer.shown()
        onStage(stage)
    }

    private companion object {
        const val MIN_STAGE_MS = 500L
    }
}
