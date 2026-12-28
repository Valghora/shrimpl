package com.valghora.shrimpl.plugins

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.util.Log
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.BackendCard
import com.valghora.shrimpl.backend.BackendKey
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.backend.AppContents
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.RemoveResult
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.icons.IconException
import com.valghora.shrimpl.core.profile.SiteSettingsJson
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.Site
import com.valghora.shrimpl.plugin.SiteAction
import com.valghora.shrimpl.plugin.SiteApp
import com.valghora.shrimpl.plugin.SiteIcon
import com.valghora.shrimpl.plugin.SiteResult
import com.valghora.shrimpl.plugin.SiteSettings
import com.valghora.shrimpl.plugin.SiteStep
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The plugin [ref], which the user has allowed and which makes an app for each site, as a backend (docs/SHRIMPL_SPEC.md R17.8). Shrimpl gives it one app at a time, asks
 * how it goes, and opens what Android asks the user. Whether an app is installed is what the device says, not the plugin.
 */
internal class PluginBuilder(
    context: Context,
    override val ref: BackendRef,
    /** What is known of the plugin now. Its builder stays the same one, as work under way belongs to it. */
    private val now: () -> AllowedPlugin,
    private val link: PluginLink,
    private val siteName: (appId: String) -> String,
    /** Keeps what the plugin says about itself. */
    private val heard: (AllowedPlugin.Opener) -> Unit,
    /** Returns once a window of Shrimpl's shows: Android may freeze the plugin otherwise, and ends a frozen app that gets a call. */
    private val shown: suspend () -> Unit,
    private val scope: CoroutineScope,
) : BuildingBackend {
    private val context = context.applicationContext
    private val packageName = ref.id
    private val name get() = now().name
    private val opener get() = requireNotNull(now().opener)

    /** What is known of the work under way, by its id. */
    private val underway = MutableStateFlow(emptyMap<String, Underway>())

    /** The work the user has cancelled while Android was asked: it stops there, whatever came of it. */
    private val stopping: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** The plugin's [job], what it has Android ask ([question]), and whether the user has agreed to the install. */
    private data class Underway(val job: String, val question: PendingIntent? = null, val agreed: Boolean = false, val installing: Boolean = false)

    override val card = BackendCard({ it.getString(R.string.open_as_native) }, { it.getString(R.string.open_as_plugin_detail, name) }, R.drawable.ic_section_install)
    override val asksEachTime: Boolean get() = opener.asks
    override val templateVersion: Int get() = opener.version
    override val opensLocalNetwork: Boolean get() = opener.localNetwork
    override val key = object : BackendKey {
        override fun fingerprint(): String? = opener.signer?.let(::fingerprint)
    }

    override fun supports(option: AppOption): Boolean = opener.settings.containsAll(SiteSettingsJson.names(option))

    override fun asking(workId: String): Flow<Boolean> = underway.map { it[workId]?.question != null }.distinctUntilChanged()

    override fun agreed(workId: String): Flow<Boolean> = underway.map { it[workId]?.agreed == true }.distinctUntilChanged()

    override fun showQuestion(workId: String) {
        underway.value[workId]?.question?.let(::show)
    }

    /** Throws an IOException when the plugin doesn't say, which ends the build with that. */
    override fun signerForBuild(): String = runBlocking {
        val said = try {
            AllowedPlugin.Opener(link.call { it.prepare() })
        } catch (e: PluginException) {
            throw IOException(why(e), e)
        }
        heard(said)
        said.signer?.let(::fingerprint) ?: throw IOException(context.getString(R.string.plugin_failed, name))
    }

    override suspend fun run(work: BackendWork, observer: WorkObserver) = try {
        link.use {
            for (i in work.apps.indices) {
                val contents = observer.next(i) ?: continue
                val result = one(work, i, contents, observer)
                observer.ended(i, result)
                if (result == AppResult.Cancelled || result == AppResult.NeedsPermission || work.id in stopping) break
            }
        }
    } finally {
        stopping -= work.id
        underway.update { it - work.id }
    }

    private suspend fun one(work: BackendWork, i: Int, contents: AppContents, observer: WorkObserver): AppResult {
        val (packageName, removeFirst) = work.apps[i].let { it.packageName to it.removeFirst }
        observer.building(i, BuildStage.RENDERING_ICON)
        val site = try {
            site(contents, packageName, if (removeFirst) SiteAction.REPLACE else SiteAction.MAKE)
        } catch (e: IconException) {
            return AppResult.Failed(e.message ?: "The icon could not be drawn")
        } catch (e: IOException) {
            return AppResult.Failed(e.message ?: "Reading or writing failed")
        }
        var removing = removeFirst
        val result = follow(work.id, jobOf(contents.profile.appId, contents.buildNumber), site) { step ->
            if (removing && step != SiteStep.WORKING && step != SiteStep.REMOVING && !isInstalled(packageName)) {
                removing = false
                observer.removed(i)
            }
            observer.building(i, stage(step))
        }
        val ended = result(packageName, contents.buildNumber, result)
        if (removing && ended !is AppResult.Installed && !isInstalled(packageName)) observer.removed(i)
        return ended
    }

    private suspend fun site(contents: AppContents, packageName: String, action: SiteAction): Site {
        val profile = contents.profile
        val icons = contents.icons()
        val entries = contents.entries + listOfNotNull(InstalledApps.identity(context)?.let { BuilderIdentity.ASSET to BuilderIdentity.encode(it) })
        return Site(
            siteName(profile.appId), action, profile.name, profile.startUrl, SiteSettings.of(SiteSettingsJson.encode(profile)), SiteApp(packageName, contents.buildNumber),
            SiteIcon(icons.background, icons.foreground, icons.monochrome, icons.notification), entries.mapKeys { it.key.removePrefix(WebAppApk.DIRECTORY) },
        )
    }

    /** Has the plugin do [site] as its [job], and returns how that ended; null when nobody knows. */
    private suspend fun follow(workId: String, job: String, site: Site, onStep: suspend (SiteStep) -> Unit): SiteResult? = try {
        underway.update { it + (workId to Underway(job)) }
        // What is left of an earlier try with the same number has ended, or it couldn't be tried again.
        link.call { it.acknowledge(job) }
        link.call { it.start(job, listOf(site)) }
        await(workId, job, onStep) ?: SiteResult.Cancelled.takeIf { workId in stopping }
    } catch (e: CancellationException) {
        withContext(NonCancellable) { stop(job) }
        throw e
    } catch (e: PluginException) {
        Log.w(TAG, "${packageName}: ${e.message}")
        // Gone or silent, it can have installed the app all the same.
        if (workId in stopping) SiteResult.Cancelled else SiteResult.Failed(why(e))
    }

    /** Asks how the [job] goes until it has ended. */
    private suspend fun await(workId: String, job: String, onStep: suspend (SiteStep) -> Unit): SiteResult? {
        var before = Underway(job)
        while (true) {
            shown()
            val progress = link.call { it.progress(job) }
            val site = progress.sites.singleOrNull() ?: return null
            val result = site.result
            if (result != null) {
                underway.update { it - workId }
                link.call { it.acknowledge(job) }
                return result
            }
            val question = progress.questions[site.id]?.takeIf(::isItsOwn)
            val installing = site.step == SiteStep.INSTALLING
            val next = Underway(job, question, agreed = installing && question == null && (before.question != null || before.agreed), installing = installing)
            underway.update { it + (workId to next) }
            onStep(site.step)
            if (question != null && question != before.question) show(question)
            before = next
            // Each step shows for a moment at least (R3.4).
            delay(ASK_AGAIN)
        }
    }

    /** Ends the [job], and waits a little for its end, so that the next try begins with nothing of it left. */
    private suspend fun stop(job: String) = try {
        link.call { it.cancel(job) }
        withTimeoutOrNull(STOP) { while (!link.call { it.progress(job) }.over) delay(ASK_AGAIN) }
        link.call { it.acknowledge(job) }
    } catch (e: PluginException) {
        Log.w(TAG, "${packageName}: ${e.message}")
    }

    /** What became of the app [packageName], of which [number] was built: the device has the last word. */
    private suspend fun result(packageName: String, number: Int, said: SiteResult?): AppResult {
        val there = withContext(Dispatchers.IO) { InstalledApps.build(context, packageName) }
        if (there?.versionCode == number.toLong()) return AppResult.Installed((said as? SiteResult.Done)?.madeWith ?: opener.version, there.signer)
        return when (said) {
            SiteResult.Cancelled -> AppResult.Cancelled
            SiteResult.NeedsPermission -> AppResult.NeedsPermission
            is SiteResult.Failed -> AppResult.Failed(said.why, otherKey = said.otherKey)
            is SiteResult.Done, SiteResult.Interrupted, null -> AppResult.Failed(context.getString(R.string.plugin_failed, name))
        }
    }

    override fun cancel(workId: String): Boolean {
        val its = underway.value[workId]?.takeIf { it.installing || it.question != null } ?: return false
        stopping += workId
        scope.launch {
            try {
                link.call { it.cancel(its.job) }
            } catch (e: PluginException) {
                Log.w(TAG, "${packageName}: ${e.message}")
            }
        }
        return true
    }

    /** Ends all of its work: the user doesn't allow the plugin any more, or it can't be used now. */
    suspend fun end() {
        val all = underway.value
        stopping += all.keys
        all.values.forEach { stop(it.job) }
    }

    override suspend fun remove(packageName: String): RemoveResult {
        val appId = WebAppApk.appIdOf(packageName).orEmpty()
        val work = UUID.randomUUID().toString()
        val site = Site(siteName(appId), SiteAction.REMOVE, name = "", address = "", SiteSettings.of("{}"), SiteApp(packageName, version = 0), icon = null, files = emptyMap())
        val result = try {
            link.use { follow(work, work, site) {} }
        } finally {
            underway.update { it - work }
        }
        return when {
            !isInstalled(packageName) -> RemoveResult.Removed
            result is SiteResult.Failed -> RemoveResult.Failed(result.why)
            else -> RemoveResult.Kept
        }
    }

    /** The plugin wrote down its work under the app's ID and number, so Shrimpl finds it again in a later process. */
    override suspend fun giveUp(app: SavedApp): Boolean {
        val job = jobOf(app.appId, app.build?.buildNumber ?: return false)
        return try {
            link.use {
                if (job !in call { it.unfinished() }) return@use false
                val progress = call { it.progress(job) }
                val goesOn = !progress.over && progress.questions.isEmpty() && progress.sites.singleOrNull()?.step == SiteStep.INSTALLING
                if (!goesOn) stop(job)
                goesOn
            }
        } catch (e: PluginException) {
            Log.w(TAG, "${packageName}: ${e.message}")
            false
        }
    }

    override suspend fun goOn(workId: String, app: SavedApp): AppResult? {
        val number = app.build?.buildNumber ?: return null
        return try {
            link.use { await(workId, jobOf(app.appId, number)) {} }?.let { result(app.packageName, number, it) }
        } catch (e: PluginException) {
            Log.w(TAG, "${packageName}: ${e.message}")
            null
        } finally {
            stopping -= workId
            underway.update { it - workId }
        }
    }

    private suspend fun isInstalled(packageName: String) = withContext(Dispatchers.IO) { InstalledApps.isInstalled(context, packageName) }

    /** R17.4: a question is an activity of the plugin's own, or Shrimpl would open whatever the plugin names in its place. */
    private fun isItsOwn(question: PendingIntent) = question.isActivity && question.creatorPackage == packageName

    private fun show(question: PendingIntent) = try {
        val visible = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
        question.send(context, 0, null, null, null, null, visible.toBundle())
    } catch (e: PendingIntent.CanceledException) {
        Log.w(TAG, "${packageName} took its question back: ${e.message}")
    }

    /** What to tell the user of [e]; the log has the rest. */
    private fun why(e: PluginException) =
        context.getString(if (e.error == PluginError.NO_ANSWER) R.string.plugin_no_answer else if (e.error == PluginError.GONE) R.string.plugin_gone else R.string.plugin_failed, name)

    private companion object {
        const val TAG = "PluginBuilder"
        val ASK_AGAIN = 500.milliseconds
        val STOP = 5.seconds

        fun jobOf(appId: String, number: Int) = "$appId-$number"

        /** A step of the plugin's as the build sheet has it. */
        fun stage(step: SiteStep) = when (step) {
            SiteStep.WORKING, SiteStep.REMOVING -> BuildStage.RENDERING_ICON
            SiteStep.BUILDING -> BuildStage.BUILDING
            SiteStep.SIGNING -> BuildStage.SIGNING
            SiteStep.CHECKING -> BuildStage.VERIFYING
            SiteStep.INSTALLING -> BuildStage.INSTALLING
        }

        /** A certificate's digest as records have it. */
        fun fingerprint(certificate: String) = certificate.chunked(2).joinToString(":") { it.uppercase() }
    }
}
