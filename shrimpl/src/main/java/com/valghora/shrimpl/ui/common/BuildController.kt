package com.valghora.shrimpl.ui.common

import android.util.Log
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.backend.AppContents
import com.valghora.shrimpl.core.backend.AppResult
import com.valghora.shrimpl.core.backend.BackendWork
import com.valghora.shrimpl.core.backend.BuildStage
import com.valghora.shrimpl.core.backend.SavedApp
import com.valghora.shrimpl.core.backend.SavedBuild
import com.valghora.shrimpl.core.backend.SavedWork
import com.valghora.shrimpl.core.backend.WorkObserver
import com.valghora.shrimpl.core.profile.resolvedIconForeground
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.testing.TestTag
import com.valghora.shrimpl.icons.IconRenderer
import com.valghora.shrimpl.testing.TestMode
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the build sheet shows (docs/SHRIMPL_SPEC.md R3.4). */
sealed interface BuildState {
    /** The rebuild page's first step (R11.11): it asks whether to rebuild [name]. */
    data class Confirming(val name: String) : BuildState

    /**
     * Building [name], as a new app, an update or a reinstall ([kind]). [batch]: the Update all or
     * Fix all it is part of; null for a single build. [uninstalling]: for Fix (R11.7), whether
     * the old copy is still being uninstalled (true) or already is (false); null without that step.
     * [waitingForUser]: installing or uninstalling, and the system is waiting for the user to
     * confirm (R6.5). [cancelling]: the user no longer waits, and Android hasn't said yet what came of it.
     */
    data class Running(
        val stage: BuildStage,
        val name: String,
        val kind: BuildKind,
        val batch: Batch? = null,
        val uninstalling: Boolean? = null,
        val waitingForUser: Boolean = false,
        val cancelling: Boolean = false,
    ) : BuildState {
        /** The system's own screen is in charge: installing, or uninstalling for Fix. */
        val withSystem: Boolean get() = stage == BuildStage.INSTALLING || uninstalling == true
    }

    /** One app is installed: made, updated or installed again ([kind]), or [fixed] (R11.7). */
    data class Done(val record: WebAppRecord, val kind: BuildKind, val fixed: Boolean = false) : BuildState

    /** Update all or Fix all ended, or was stopped: what became of each app. */
    data class BatchDone(val batch: Batch) : BuildState {
        /** As in [Failed]. */
        val offerSystemInstaller: Boolean get() = batch.apps.any { (it.result as? BatchApp.Result.Failed)?.methodUnavailable == true }
    }

    /** The system installer needs "Install unknown apps" for Shrimpl (R6.3). */
    data object NeedsUnknownSources : BuildState

    /**
     * One app wasn't built: [message] is why, or null when Fix was cancelled once it had uninstalled the app, or
     * when Shrimpl's process ended during the build ([interrupted], R11.13).
     * [offerSystemInstaller]: Shevery or root stopped working; the system installer can do this one (R6.2).
     * [otherKey]: the installed copy is signed with another key, which trying again can't get past
     * (R3.4); [canFix]: Shrimpl has the app's record, so Fix (R11.7) can uninstall and rebuild it.
     * [uninstalled]: Fix has uninstalled the app, or found it gone, and it isn't back.
     */
    data class Failed(
        val message: String?,
        val offerSystemInstaller: Boolean = false,
        val otherKey: Boolean = false,
        val canFix: Boolean = false,
        val uninstalled: Boolean = false,
        /** The app's name. */
        val name: String? = null,
        val interrupted: Boolean = false,
    ) : BuildState
}

/** What a build does: makes a new app, updates an installed one, or installs a known one again. */
enum class BuildKind { CREATE, UPDATE, REINSTALL }

/** The [apps] of an Update all, or of a Fix all ([fixing]), in the order they are built (docs/SHRIMPL_SPEC.md R2.4). */
data class Batch(val apps: List<BatchApp>, val fixing: Boolean = false) {
    /** How many are updated or fixed so far. */
    val done: Int get() = apps.count { it.result == BatchApp.Result.Done }
}

/** An app of a [Batch] and what has come of it so far. [uninstalled]: Fix has uninstalled it, or found it gone, and it isn't back (R11.7). */
data class BatchApp(val name: String, val packageName: String, val result: Result = Result.Waiting, val uninstalled: Boolean = false) {
    sealed interface Result {
        /** Its turn hasn't come; once the batch has ended, it never did. */
        data object Waiting : Result

        /** It is the one [BuildState.Running] is about. */
        data object Building : Result

        data object Done : Result

        /** The user turned its install or uninstall down, or cancelled its build, which stopped the batch. */
        data object Cancelled : Result

        /**
         * [otherKey] is [BuildState.Failed.otherKey], and [methodUnavailable] its [BuildState.Failed.offerSystemInstaller].
         * [why] is null when Shrimpl's process ended during the build (R11.13).
         */
        data class Failed(val why: String?, val otherKey: Boolean = false, val methodUnavailable: Boolean = false) : Result
    }

    /** Whether building it again can work: not while it is done, nor when only Fix would help (R3.4). */
    val canTryAgain: Boolean get() = result != Result.Done && (result as? Result.Failed)?.otherKey != true
}

/**
 * One build of a run, by its [id] in it, the state of its [app], and [uninstallFirst] for Fix (R11.7): the installed copy still has to
 * go. [installed]: how it ends alone, once it is installed.
 */
private data class BatchItem(val id: Int, val order: BuildOrder, val uninstallFirst: Boolean, val app: BatchApp, val installed: BuildState.Done? = null)

/** What the buttons of the build sheet ([BuildSheet]) do. */
interface BuildActions {
    /**
     * Stops a build before it is handed to the installer, or, while the system installer waits for
     * the user, cancels that install (R6.5). One app alone ends with nothing to show, unless Fix has
     * uninstalled it, Update all and Fix all with what became of each app.
     */
    fun cancel()

    /** Brings back the system installer's confirmation screen the user left unfinished (R6.5). */
    fun showInstaller()

    /**
     * Try again: builds what can still be built, the app that failed or those of an Update all or Fix all that aren't
     * done, [withSystemInstaller] or as before. After "Install unknown apps" it goes on where the run stopped.
     */
    fun retry(withSystemInstaller: Boolean = false)

    /** Fix (R11.7) for the app whose update Android refused as signed with another key (R3.4). */
    fun fixFailed()

    /** Closes the build sheet once nothing is running; a running build keeps it. */
    fun dismiss()
}

/** Runs builds for a screen's ViewModel and exposes their progress. */
class BuildController(private val container: AppContainer, private val scope: CoroutineScope) : BuildActions {
    private val _state = MutableStateFlow<BuildState?>(null)
    val state: StateFlow<BuildState?> = combine(_state, container.backends.included.asking) { state, asking ->
        if (state is BuildState.Running && state.withSystem && asking) {
            state.copy(waitingForUser = true)
        } else {
            state
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private var job: Job? = null

    /** The apps of the run on screen, one for a single build; kept once it has ended, for Try again. */
    private var items = emptyList<BatchItem>()

    /** The run was started for one app, which ends like a single build; a list keeps its list whatever leaves it. */
    private var alone = false

    /** The run is Fix or Fix all, also once every app is uninstalled and trying again only builds. */
    private var fixing = false

    /** The user picked the system installer for this run (R6.2), which holds for its Try again and after "Install unknown apps" too. */
    private var systemInstaller = false

    /** What builds the run instead of each app's own backend; for tests. */
    private var override: Backend? = null

    /** The backend that works on the run now, and the work's id; null between two and for test tags. */
    private var working: Pair<Backend, String>? = null

    /** The ids under which this run is written down (R11.13), until its end has been shown. */
    private val written = mutableSetOf<String>()

    init {
        // The screen is gone, so nobody waits for the run's end.
        scope.coroutineContext[Job]?.invokeOnCompletion { forget() }
    }

    /** Cancel came while the system installer was asked: the run stops at this app, whatever came of it. */
    private var stopping = false

    /** Called with the record after each successful install. */
    var onInstalled: (WebAppRecord) -> Unit = {}

    private val _unconfirmed = MutableStateFlow<List<String>>(emptyList())

    /**
     * The names of recovered apps Shrimpl can't tell a Shrimpl made (R11.6), which a build waits on the
     * user to confirm ([confirmRecovered], [cancelRecovered]); empty when it waits on nothing.
     */
    val unconfirmed: StateFlow<List<String>> = _unconfirmed.asStateFlow()

    /** The build waiting on [unconfirmed]. */
    private var held: (() -> Unit)? = null

    /** The apps confirmed while this screen is open, so a retry doesn't ask again. */
    private val confirmed = mutableSetOf<String>()

    /**
     * [run]s at once (R11.6), or, when [orders] rebuild a recovered app Shrimpl can't tell a Shrimpl
     * made ([WebAppRecord.trusted]), once the user confirms: any app can take a web app's package name,
     * and building it would sign that app's settings with Shrimpl's key.
     */
    private fun afterConfirming(orders: List<BuildOrder>, run: () -> Unit) {
        if (job?.isActive == true || held != null) return
        val recovered = orders.mapNotNull { it.listed }.filter { it.unverified && it.appId !in confirmed }
        if (recovered.isEmpty()) return run()
        scope.launch {
            val key = withContext(Dispatchers.IO) { container.currentKeyFingerprint() }
            val unconfirmed = recovered.filterNot { it.trusted(key) }
            if (unconfirmed.isEmpty()) return@launch run()
            held = {
                confirmed += unconfirmed.map { it.appId }
                run()
            }
            _unconfirmed.value = unconfirmed.map { it.profile.name }
        }
    }

    /** The user confirmed the [unconfirmed] apps: the build goes ahead. */
    fun confirmRecovered() {
        val run = held ?: return
        held = null
        _unconfirmed.value = emptyList()
        run()
    }

    /** The user turned the [unconfirmed] apps down: nothing is built. */
    fun cancelRecovered() {
        held = null
        _unconfirmed.value = emptyList()
    }

    /** Builds and installs one app; does nothing while a build runs. [backend] replaces the app's own, for tests. */
    fun start(order: BuildOrder, backend: Backend? = null) = startRun(listOf(order), uninstallFirst = false, backend)

    /**
     * Update all (R2.4): builds [orders] one after another. A failure doesn't stop the rest; the
     * sheet ends with what became of each. Only "Install unknown apps" pauses the run,
     * which [retry] then resumes. [backend] is as in [start].
     */
    fun startAll(orders: List<BuildOrder>, backend: Backend? = null) = startRun(orders, uninstallFirst = false, backend)

    /**
     * Fix and Fix all (R11.7): for each app signed with another key, uninstalls the installed copy,
     * then builds it again from its record with the current key. Cancelling an uninstall stops the
     * run; one app alone ends like a single build. [backend] is as in [start].
     */
    fun startFix(orders: List<BuildOrder>, backend: Backend? = null) = startRun(orders, uninstallFirst = true, backend)

    /** One build, Update all and Fix all alike: one app is a batch of one, which ends like a single build. */
    private fun startRun(orders: List<BuildOrder>, uninstallFirst: Boolean, backend: Backend?, bySystem: Boolean = false) = afterConfirming(orders) {
        if (job?.isActive == true || orders.isEmpty()) return@afterConfirming
        items = orders.mapIndexed { id, it -> BatchItem(id, it, uninstallFirst, BatchApp(it.name, WebAppApk.packageNameFor(it.appId))) }
        alone = orders.size == 1
        fixing = uninstallFirst
        override = backend
        systemInstaller = bySystem
        run()
    }

    /**
     * Shows how [work], a run that Shrimpl's end interrupted (R11.13), ended, as if it had been this one: with what
     * became of each app, and Try again. [images] are each app's new images, by app ID. An app that left the list is
     * left out. False when there is nothing to show, or this controller has a run already.
     */
    fun restore(work: SavedWork, images: Map<String, Map<String, ByteArray>>): Boolean {
        if (job?.isActive == true || items.isNotEmpty()) return false
        written += work.id
        items = work.apps.mapIndexedNotNull { id, app ->
            val listed = container.store.get(app.appId)
            val order = BuildOrder.resume(app, images[app.appId].orEmpty(), listed) ?: return@mapIndexedNotNull null
            val result = when (app.progress) {
                SavedApp.Progress.WAITING, SavedApp.Progress.BUILDING -> BatchApp.Result.Waiting
                SavedApp.Progress.DONE -> BatchApp.Result.Done
                SavedApp.Progress.CANCELLED -> BatchApp.Result.Cancelled
                SavedApp.Progress.FAILED -> BatchApp.Result.Failed(app.why, app.otherKey)
            }
            val kind = if (work.fixing) BuildKind.REINSTALL else BuildKind.UPDATE
            BatchItem(id, order, app.removeFirst, BatchApp(app.name, app.packageName, result, app.uninstalled), listed?.let { BuildState.Done(it, kind, work.fixing) })
        }
        alone = work.alone
        fixing = work.fixing
        override = null
        systemInstaller = false
        val shown = ended()
        end(shown)
        return shown != null
    }

    private fun batch() = Batch(items.map { it.app }, fixing)

    private fun item(id: Int) = items.first { it.id == id }

    private fun update(id: Int, change: (BatchItem) -> BatchItem) {
        items = items.map { if (it.id == id) change(it) else it }
    }

    private fun result(id: Int, result: BatchApp.Result) = update(id) { it.copy(app = it.app.copy(result = result)) }

    /** The list of an Update all or Fix all says only that the app failed, so why goes to the log. */
    private fun failed(id: Int, failure: BatchApp.Result.Failed) {
        Log.w(TAG, "Can't build ${item(id).app.name}: ${failure.why}")
        result(id, failure)
    }

    /**
     * How the run ends or was cancelled, going by its [items]: a list with what became of each app, one app with how
     * its build went. Null when there is nothing to say: no app was touched, or the only one was cancelled.
     */
    private fun ended(): BuildState? {
        if (!alone) return if (items.any { it.app.result != BatchApp.Result.Waiting || it.app.uninstalled }) BuildState.BatchDone(batch()) else null
        val item = items.singleOrNull() ?: return null
        val failed = item.app.result as? BatchApp.Result.Failed
        return when {
            item.app.result == BatchApp.Result.Done -> item.installed
            failed != null || item.app.uninstalled -> BuildState.Failed(
                failed?.why,
                offerSystemInstaller = failed?.methodUnavailable == true,
                otherKey = failed?.otherKey == true,
                canFix = failed?.otherKey == true && item.order.listed != null,
                uninstalled = item.app.uninstalled,
                name = item.app.name,
                interrupted = failed != null && failed.why == null,
            )
            else -> null
        }
    }

    /** Builds the [items] that wait, in order. */
    private fun run() {
        val stopped = job
        stopping = false
        forget(stopped)
        // A list goes on at once: the run before it can take a moment to stop, and its end would still show, with buttons
        // that do nothing.
        if (!alone) {
            val next = items.first { it.app.result == BatchApp.Result.Waiting }
            result(next.id, BatchApp.Result.Building)
            val fix = next.uninstallFirst
            _state.value = BuildState.Running(
                BuildStage.RENDERING_ICON, next.app.name, if (fix) BuildKind.REINSTALL else BuildKind.UPDATE, batch(), uninstalling = true.takeIf { fix },
            )
        }
        job = scope.launch {
            // One that was cancelled can still be writing the file this one writes, also when this one is cancelled too.
            withContext(NonCancellable) { stopped?.join() }
            ensureActive()
            while (!stopping) {
                val left = items.filter { it.app.result == BatchApp.Result.Waiting || it.app.result == BatchApp.Result.Building }
                val first = left.firstOrNull() ?: break
                val request = request(first)
                if (request == null) {
                    leaveOut(first.id)
                    continue
                }
                // One piece of work for each backend, as far as the apps that follow each other are the same one's.
                val backend = backend(first)
                val turn = Turn(currentCoroutineContext().job)
                val tags = simulated(request)
                if (tags != null) {
                    simulate(first, request, turn, tags)
                } else {
                    val together = left.takeWhile { backend(it) == backend && request(it)?.let(::simulated) == null }
                    build(backend, together, turn)
                }
                ensureActive()
                when (turn.end) {
                    null -> Unit
                    // The run stops here until the user allows "Install unknown apps" (R6.3), and retry() goes on from there.
                    AppResult.NeedsPermission -> {
                        _state.value = BuildState.NeedsUnknownSources
                        return@launch
                    }
                    // Turning one install or uninstall down stops the run; the rest keep their buttons.
                    else -> break
                }
            }
            end(ended())
        }
    }

    /** What to build for [item], as its app's record is now; null when that left Shrimpl's list since the run started. */
    private fun request(item: BatchItem): BuildRequest? {
        val listed = item.order.listed ?: return item.order.from(null)
        return container.store.get(listed.appId)?.let(item.order::from)
    }

    /** There is nothing to build for the app [id]. */
    private fun leaveOut(id: Int) {
        items = items.filter { it.id != id }
    }

    private fun backend(item: BatchItem): Backend =
        override ?: item.order.listed?.let(container.backends::of) ?: container.backends.included

    /** Has [backend] build [apps], which are written down first (R11.13). */
    private suspend fun build(backend: Backend, apps: List<BatchItem>, turn: Turn) {
        val id = UUID.randomUUID().toString()
        val saved = apps.map {
            SavedApp(it.order.appId, it.app.name, it.app.packageName, listed = it.order.listed != null, it.order.withWaiting, it.uninstallFirst, it.app.uninstalled)
        }
        written += id
        try {
            container.work.begin(SavedWork(id, System.currentTimeMillis(), alone, fixing, saved))
        } catch (e: IOException) {
            // Without storage each build fails with its own message.
            Log.w(TAG, "Can't write the builds down: ${e.message}")
        }
        turn.begin(backend, id, apps.map { it.id })
        working = backend to id
        try {
            backend.run(BackendWork(id, apps.map { BackendWork.App(it.app.packageName, it.uninstallFirst) }, systemInstaller), turn)
        } finally {
            working = null
        }
    }

    /**
     * What one piece of work of the run, done by [job], says: it keeps the [items] and what shows in step with it.
     * Invariant: once the run is cancelled it shows nothing more, or a late stage would replace what cancel() shows.
     */
    private inner class Turn(private val job: Job) : WorkObserver {
        /** The result that ended the work before its last app, if one did. */
        var end: AppResult? = null
            private set

        private lateinit var backend: Backend
        private lateinit var workId: String
        private lateinit var ids: List<Int>

        // What is known of the app whose turn it is.
        private var name = ""
        private var kind = BuildKind.UPDATE
        private var batch: Batch? = null
        private var fix = false
        private lateinit var build: SavedBuild
        private var images = emptyMap<String, ByteArray>()

        fun begin(backend: Backend, workId: String, ids: List<Int>) {
            this.backend = backend
            this.workId = workId
            this.ids = ids
        }

        fun show(stage: BuildStage, uninstalling: Boolean? = if (fix) false else null) =
            _state.update { if (job.isActive) BuildState.Running(stage, name, kind, batch, uninstalling) else it }

        /** The turn of the app [id] has come, with [request]. */
        suspend fun begin(id: Int, request: BuildRequest) {
            update(id) { it.copy(app = it.app.copy(name = request.profile.name, result = BatchApp.Result.Building)) }
            name = request.profile.name
            fix = item(id).uninstallFirst
            batch = if (alone) null else batch()
            kind = if (fix) BuildKind.REINSTALL else kindOf(request)
        }

        override suspend fun next(app: Int): AppContents? {
            val id = ids[app]
            val request = request(item(id)) ?: return null.also { leaveOut(id) }
            begin(id, request)
            show(BuildStage.RENDERING_ICON, uninstalling = if (fix) installed(request) else null)
            val profile = request.profile
            images = request.newImages
            fun image(file: String) = images[file] ?: container.store.image(profile.appId, file)
            return withContext(Dispatchers.IO) {
                val number = WebAppRecord.nextBuildNumber(request.existing, container.installedBuild(WebAppApk.packageNameFor(profile.appId))?.versionCode)
                build = SavedBuild(backend.ref, profile, request.icons, request.siteColors, request.existing, number, backend.templateVersion)
                container.work.building(workId, profile.appId, build, images)
                build = build.copy(signerFingerprint = backend.signerForBuild())
                container.work.signed(workId, profile.appId, build)
                AppContents(
                    profile,
                    number,
                    // R11.6: the icon options travel with the app, so a reinstalled Shrimpl can list it again.
                    entries = EmbeddedRecord.entries(request.icons, ::image),
                    icons = {
                        withContext(Dispatchers.Default) {
                            IconRenderer.render(
                                request.icons.icon.toSource(::image), profile.iconBackground.toColorInt(), profile.resolvedIconForeground.toColorInt(),
                                IconOptions.letterFor(profile.name),
                            )
                        }
                    },
                )
            }
        }

        // From here on, trying again only builds.
        override fun removed(app: Int) = update(ids[app]) { it.copy(uninstallFirst = false, app = it.app.copy(uninstalled = true)) }

        override fun building(app: Int, stage: BuildStage) = show(stage)

        override suspend fun ended(app: Int, result: AppResult) {
            val id = ids[app]
            val order = item(id).order
            if (result is AppResult.Installed) {
                val record = try {
                    container.work.install(build.copy(templateVersion = result.templateVersion, signerFingerprint = result.signerFingerprint), images)
                } catch (e: IOException) {
                    // It stays written down as being built, and the next start finds it installed.
                    return failed(id, BatchApp.Result.Failed(e.message ?: "Reading or writing failed"))
                }
                done(id, record)
            } else {
                take(id, result)
            }
            val (gone, first) = item(id).let { it.app.uninstalled to it.uninstallFirst }
            container.work.ended(workId, order.appId) { saved ->
                val now = saved.copy(build = null, removeFirst = first, uninstalled = gone)
                when (result) {
                    is AppResult.Installed -> now.copy(progress = SavedApp.Progress.DONE)
                    AppResult.Cancelled -> now.copy(progress = SavedApp.Progress.CANCELLED)
                    is AppResult.Failed -> now.copy(progress = SavedApp.Progress.FAILED, why = result.message, otherKey = result.otherKey)
                    // Still being built: Android can end Shrimpl while the user is in its settings.
                    AppResult.NeedsPermission -> saved
                }
            }
        }

        /** Takes what came of the app [id], which isn't installed. */
        fun take(id: Int, result: AppResult) = when (result) {
            is AppResult.Failed -> failed(id, BatchApp.Result.Failed(result.message, result.otherKey, result.methodUnavailable))
            AppResult.NeedsPermission -> {
                end = result
                result(id, BatchApp.Result.Waiting)
            }
            else -> {
                end = result
                result(id, BatchApp.Result.Cancelled)
            }
        }

        fun done(id: Int, record: WebAppRecord) {
            update(id) { it.copy(app = it.app.copy(result = BatchApp.Result.Done, uninstalled = false), installed = BuildState.Done(record, kind, fixing)) }
            onInstalled(record)
        }
    }

    /** The run's end was shown, or it goes on as another: what is written of it is kept no longer, once [job] has ended. */
    private fun forget(job: Job? = this.job) {
        written.forEach { container.work.finish(it, job) }
        written.clear()
    }

    /**
     * The test tags of a build that plays back instead of building (R13.2): an existing app whose name
     * has tags and keeps them. Creating an app, or saving one with its tags removed, builds for real.
     */
    private fun simulated(request: BuildRequest): Set<TestTag>? {
        val existing = request.existing ?: return null
        val tags = TestMode.tags(existing.profile.name)
        return tags.takeIf { it.isNotEmpty() && TestMode.tags(request.profile.name).isNotEmpty() }
    }

    /**
     * Walks the sheet for the app [id] through the stages (R13.2), a Fix with Uninstalling first, at
     * the usual pace without touching the app or its record, then ends as the [tags] say: "Install unknown apps",
     * waiting for confirmation (until Cancel), turned down, failed, or installed.
     */
    private suspend fun simulate(item: BatchItem, request: BuildRequest, turn: Turn, tags: Set<TestTag>) {
        turn.begin(item.id, request)
        if (item.uninstallFirst) {
            turn.show(BuildStage.RENDERING_ICON, uninstalling = true)
            delay(SIMULATED_STEP_MS)
        }
        update(item.id) { it.copy(uninstallFirst = false) }
        BuildStage.entries.forEach { stage ->
            turn.show(stage)
            delay(SIMULATED_STEP_MS)
        }
        when {
            TestTag.UNKNOWN_SOURCES in tags -> turn.take(item.id, AppResult.NeedsPermission)
            TestTag.WAIT in tags -> {
                (_state.value as? BuildState.Running)?.let { _state.value = it.copy(waitingForUser = true) }
                awaitCancellation()
            }
            TestTag.CANCEL in tags -> turn.take(item.id, AppResult.Cancelled)
            TestTag.FAIL in tags -> turn.take(item.id, AppResult.Failed("Simulated failure: this app is tagged fail"))
            else -> turn.done(item.id, requireNotNull(request.existing) { "test tags are for apps in the list" })
        }
    }

    /** Whether the app [request] builds is installed; asks the package manager off the main thread (anr-audit-and-fix skill). */
    private suspend fun installed(request: BuildRequest): Boolean =
        request.existing?.let { withContext(Dispatchers.IO) { container.isInstalled(it.packageName) } } == true

    private suspend fun kindOf(request: BuildRequest): BuildKind = when {
        request.existing == null -> BuildKind.CREATE
        installed(request) -> BuildKind.UPDATE
        else -> BuildKind.REINSTALL
    }

    override fun retry(withSystemInstaller: Boolean) {
        if (job?.isActive == true) return
        if (_state.value != BuildState.NeedsUnknownSources) {
            items = items.map { if (it.app.canTryAgain) it.copy(app = it.app.copy(result = BatchApp.Result.Waiting)) else it }
        }
        if (withSystemInstaller) systemInstaller = true
        if (items.any { it.app.result == BatchApp.Result.Waiting }) run()
    }

    override fun fixFailed() {
        if (job?.isActive == true) return
        val item = items.singleOrNull()?.takeIf { it.order.listed != null } ?: return
        startRun(listOf(item.order), uninstallFirst = true, override, systemInstaller)
    }

    override fun showInstaller() {
        working?.first?.showQuestion()
    }

    override fun cancel() {
        if (job?.isActive == true) {
            // Android is asked already, and its answer ends the run.
            if (stopping) return
            if (working?.let { (backend, id) -> backend.cancel(id) } == true) {
                stopping = true
                _state.update { (it as? BuildState.Running)?.copy(cancelling = true) ?: it }
                return
            }
        }
        job?.cancel()
        items.filter { it.app.result == BatchApp.Result.Building }.forEach { result(it.id, BatchApp.Result.Cancelled) }
        end(ended())
    }

    override fun dismiss() {
        if (job?.isActive != true) end(null)
    }

    /** Shows [state], and with none forgets the run: there is nothing to try again. */
    private fun end(state: BuildState?) {
        forget()
        if (state == null) items = emptyList()
        _state.value = state
    }
}

private const val TAG = "BuildController"

/** How long each simulated stage shows (R13), as real stages do at least. */
private const val SIMULATED_STEP_MS = 500L
