package com.valghora.shrimpl.ui.common

import android.util.Log
import androidx.core.graphics.toColorInt
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.build.SavedImages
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
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.EmbeddedRecord
import com.valghora.shrimpl.core.records.IconOptions
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.testing.TestTag
import com.valghora.shrimpl.icons.IconRenderer
import com.valghora.shrimpl.testing.TestMode
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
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
    /**
     * Building [name], as a new app, an update or a reinstall ([kind]). [batch]: the Update all or
     * Fix all it is part of; null for a single build. [uninstalling]: for Fix (R11.7), whether
     * the old copy is still being uninstalled (true) or already is (false); null without that step.
     * [waitingForUser]: installing or uninstalling, and the system is waiting for the user to
     * confirm (R6.5). [cancelling]: the user no longer waits, and Android hasn't said yet what came of it.
     * [agreed]: the user has agreed to the install and Android works on it, so no screen of Android's is open that could
     * cancel it instead.
     */
    data class Running(
        val stage: BuildStage,
        val name: String,
        val kind: BuildKind,
        val batch: Batch? = null,
        val uninstalling: Boolean? = null,
        val waitingForUser: Boolean = false,
        val cancelling: Boolean = false,
        val agreed: Boolean = false,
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
        /** It was a Migrate (R11.14) that uninstalled the app, not a Fix. */
        val migrating: Boolean = false,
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
 * One build of a run, by its [id] in it, the state of its [app], and [uninstallFirst] for Fix (R11.7) and a Migrate with another key (R11.14): the installed copy still has to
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

    /** The backend that works on the run now, and the work's id; null between two and for test tags. */
    private var working: Pair<BuildingBackend, String>? = null

    /** Whether Android asks the user about this run (R6.5), not about one in another window. */
    private val asking = MutableStateFlow(false)

    /** Whether the user has agreed to its install, which Android works on. */
    private val agreed = MutableStateFlow(false)

    val state: StateFlow<BuildState?> = combine(_state, asking, agreed) { state, asking, agreed ->
        if (state is BuildState.Running && state.withSystem && (asking || agreed)) {
            state.copy(waitingForUser = asking, agreed = agreed && !asking)
        } else {
            state
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private var job: Job? = null

    /**
     * The apps of the run on screen, one for a single build; kept once it has ended, for Try again. Volatile: what is
     * written down follows it from other threads ([inStep]).
     */
    @Volatile
    private var items = emptyList<BatchItem>()

    /** The run was started for one app, which ends like a single build; a list keeps its list whatever leaves it. */
    private var alone = false

    /** The run is Fix or Fix all, also once every app is uninstalled and trying again only builds. */
    private var fixing = false

    /** The user picked the system installer for this run (R6.2), which holds for its Try again and after "Install unknown apps" too. */
    private var systemInstaller = false

    /** What builds the run instead of each app's own backend; for tests. */
    private var override: BuildingBackend? = null

    /** The run on screen as it is written down (R11.13), also for its Try again. */
    private var runId = ""

    /** The runs that are written down until the user has closed their end: this one, and one that Fix takes over from. */
    private val written = mutableSetOf<String>()

    init {
        // The screen is gone and nobody has seen how the run ended, so the next one shows it.
        scope.coroutineContext[Job]?.invokeOnCompletion { written.forEach { container.work.release(it, job) } }
        scope.launch { container.work.found.collect { if (it.run in written) found(it.record) } }
    }

    /** Cancel came while the system installer was asked: the run stops at this app, whatever came of it. */
    @Volatile
    private var stopping = false

    /** Whether the run only waits for installs that Android goes on with ([goOn]): ending its job wouldn't stop them. */
    private var goingOn = false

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
            val unconfirmed = withContext(Dispatchers.IO) { recovered.filterNot { it.trusted(container.keyFingerprint(it.backend)) } }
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
    fun start(order: BuildOrder, backend: BuildingBackend? = null) = startRun(listOf(order), backend)

    /**
     * Update all (R2.4): builds [orders] one after another. A failure doesn't stop the rest; the
     * sheet ends with what became of each. Only "Install unknown apps" pauses the run,
     * which [retry] then resumes. [backend] is as in [start].
     */
    fun startAll(orders: List<BuildOrder>, backend: BuildingBackend? = null) = startRun(orders, backend)

    /**
     * Fix and Fix all (R11.7): for each app signed with another key, uninstalls the installed copy,
     * then builds it again from its record with the current key. Cancelling an uninstall stops the
     * run; one app alone ends like a single build. [backend] is as in [start].
     */
    fun startFix(orders: List<BuildOrder>, backend: BuildingBackend? = null) = startRun(orders, backend, fix = true)

    /**
     * Migrate (R11.14): builds the apps of [orders], which another Shrimpl built, as Update all does, those with their ID in [otherKey]
     * like Fix once the installed copy is gone. The user has agreed to each, so [unconfirmed] doesn't ask again. [backend] is as in [start].
     */
    fun startMigrate(orders: List<BuildOrder>, otherKey: Set<String>, backend: BuildingBackend? = null) {
        confirmed += orders.map { it.appId }
        startRun(orders, backend, uninstallFirst = otherKey)
    }

    /**
     * One build, Update all, Fix all and Migrate alike: one app is a batch of one, which ends like a single build. A [fix] uninstalls each
     * app first, another run those of [uninstallFirst].
     */
    private fun startRun(
        orders: List<BuildOrder>,
        backend: BuildingBackend?,
        fix: Boolean = false,
        uninstallFirst: Set<String> = emptySet(),
        bySystem: Boolean = false,
    ) = afterConfirming(orders) {
        if (job?.isActive == true || orders.isEmpty()) return@afterConfirming
        items = orders.mapIndexed { id, it -> BatchItem(id, it, fix || it.appId in uninstallFirst, BatchApp(it.name, WebAppApk.packageNameFor(it.appId))) }
        alone = orders.size == 1
        fixing = fix
        override = backend
        systemInstaller = bySystem
        runId = UUID.randomUUID().toString()
        run()
    }

    /**
     * Shows how [work], a run whose end the user hasn't closed (R11.13), ended, as if it had been this one: with what
     * became of each app, and Try again. An app Android still installs is waited for first. [images] are the apps' new
     * ones. An app that left the list is left out. False when there is nothing to show, or this controller has a run already.
     */
    fun restore(work: SavedWork, images: SavedImages): Boolean {
        if (job?.isActive == true || items.isNotEmpty()) return false
        items = work.apps.mapIndexedNotNull { id, app ->
            val listed = container.store.get(app.appId)
            val order = BuildOrder.resume(app, images[app.appId].orEmpty(), listed) ?: return@mapIndexedNotNull null
            val result = when (app.progress) {
                SavedApp.Progress.WAITING -> BatchApp.Result.Waiting
                SavedApp.Progress.BUILDING -> BatchApp.Result.Building
                SavedApp.Progress.DONE -> BatchApp.Result.Done
                SavedApp.Progress.CANCELLED -> BatchApp.Result.Cancelled
                SavedApp.Progress.FAILED -> BatchApp.Result.Failed(app.why, app.otherKey, app.methodUnavailable)
            }
            val kind = if (work.fixing) BuildKind.REINSTALL else BuildKind.UPDATE
            BatchItem(id, order, app.removeFirst, BatchApp(app.name, app.packageName, result, app.uninstalled), listed?.let { BuildState.Done(it, kind, work.fixing) })
        }
        alone = work.alone
        fixing = work.fixing
        override = null
        systemInstaller = false
        val goingOn = items.filter { it.app.result == BatchApp.Result.Building }
        val shown = ended()
        if (shown == null && goingOn.isEmpty()) {
            end(null)
            return false
        }
        runId = work.id
        written += work.id
        if (goingOn.isEmpty()) end(shown) else goOn(work, goingOn, images)
        return true
    }

    /**
     * Waits for the installs of [apps] of [work], which the user has agreed to and Android goes on with. Each ends as if
     * this run had begun it, and the run ends with them.
     */
    private fun goOn(work: SavedWork, apps: List<BatchItem>, images: SavedImages) {
        stopping = false
        goingOn = true
        fun show(item: BatchItem) {
            val uninstalling = if (fixing) false else null
            _state.value = BuildState.Running(
                BuildStage.INSTALLING, item.app.name, item.kind(), if (alone) null else batch(), uninstalling, cancelling = stopping,
            )
        }
        show(apps.first())
        job = scope.launch {
            val turn = Turn(work.id, currentCoroutineContext().job)
            for (item in apps) {
                show(item)
                val app = work.apps.first { it.appId == item.order.appId }
                val backend = backend(item)
                turn.goOn(backend, item, requireNotNull(app.build) { "an app that is installed was asked for" }, images[app.appId].orEmpty())
                working(work.id, backend) {
                    coroutineScope {
                        // From its first step on it can be cancelled, which may have been asked for before this, or of the app before it.
                        val result = async(start = CoroutineStart.UNDISPATCHED) { backend.goOn(work.id, app) }
                        if (stopping) backend.cancel(work.id)
                        turn.finish(item.id, result.await())
                    }
                }
                ensureActive()
            }
            end(ended())
        }
    }

    /** What kind of build the one of an earlier process was. One that installed a known app again counts as an update. */
    private fun BatchItem.kind() = if (fixing) BuildKind.REINSTALL else if (order.listed == null || order.listed.backend != order.backend) BuildKind.CREATE else BuildKind.UPDATE

    /** The app of [record], which failed or was cancelled, turned out to be installed: its end says so, also when it is on screen. */
    private fun found(record: WebAppRecord) {
        val item = items.find { it.order.appId == record.appId } ?: return
        if (item.app.result != BatchApp.Result.Cancelled && item.app.result !is BatchApp.Result.Failed) return
        update(item.id) {
            it.copy(app = it.app.copy(result = BatchApp.Result.Done, uninstalled = false), installed = BuildState.Done(record, item.kind(), fixing))
        }
        onInstalled(record)
        if (job?.isActive != true) end(ended())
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
                migrating = item.app.uninstalled && !fixing,
            )
            else -> null
        }
    }

    /** Builds the [items] that wait, in order. */
    private fun run() {
        val stopped = job
        val id = runId
        stopping = false
        goingOn = false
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
            items.forEach { container.directApps.forget(it.order.appId) }
            writeDown(id)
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
                val turn = Turn(id, currentCoroutineContext().job)
                val tags = simulated(request)
                if (tags != null) {
                    simulate(first, request, turn, tags)
                } else {
                    val together = left.takeWhile { backend(it) == backend && request(it)?.let(::simulated) == null }
                    build(id, backend, together, turn)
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

    private fun backend(item: BatchItem): BuildingBackend =
        override ?: container.backends.builder(item.order.backend)

    /** Writes the run down before anything of it is built (R11.13), or that it goes on after Try again. */
    private suspend fun writeDown(id: String) {
        if (id in written) return container.work.update(id) { it.inStep() }
        val images = mutableMapOf<String, Map<String, ByteArray>>()
        val apps = items.mapNotNull { item ->
            val request = request(item)
            // R13.2: one that only plays back has nothing to lose.
            if (request?.let(::simulated) != null) return@mapNotNull null
            val app = SavedApp(item.order.appId, item.app.name, item.app.packageName, listed = item.order.listed != null).with(item)
            // An app of a list is built as its record is once its turn comes.
            if (!alone || request == null) return@mapNotNull app
            images[app.appId] = request.newImages
            app.copy(build = savedBuild(request, backend(item), WebAppRecord.nextBuildNumber(request.existing, installed = null)))
        }
        if (apps.isEmpty()) return
        written += id
        try {
            container.work.begin(SavedWork(id, System.currentTimeMillis(), alone, fixing, apps), images)
        } catch (e: IOException) {
            // Without storage each build fails with its own message.
            Log.w(TAG, "Can't write the builds down: ${e.message}")
        }
    }

    private fun savedBuild(request: BuildRequest, backend: BuildingBackend, number: Int) =
        SavedBuild(backend.ref, request.profile, request.icons, request.siteColors, request.existing, number, backend.templateVersion)

    /** What is written down of the run, in step with its [items] as they are by the time this is called, so a late call writes nothing old. */
    private fun SavedWork.inStep(items: List<BatchItem> = this@BuildController.items) =
        copy(apps = apps.map { saved -> items.find { it.order.appId == saved.appId }?.let { item -> saved.with(item) } ?: saved })

    private fun SavedApp.with(item: BatchItem): SavedApp {
        val failed = item.app.result as? BatchApp.Result.Failed
        return copy(
            name = item.app.name,
            removeFirst = item.uninstallFirst,
            uninstalled = item.app.uninstalled,
            progress = when (item.app.result) {
                BatchApp.Result.Waiting -> SavedApp.Progress.WAITING
                // Cancelled already for the user, also while Android still has the last word (R6.5).
                BatchApp.Result.Building -> if (stopping) SavedApp.Progress.CANCELLED else SavedApp.Progress.BUILDING
                BatchApp.Result.Done -> SavedApp.Progress.DONE
                BatchApp.Result.Cancelled -> SavedApp.Progress.CANCELLED
                is BatchApp.Result.Failed -> SavedApp.Progress.FAILED
            },
            why = failed?.why,
            otherKey = failed?.otherKey == true,
            methodUnavailable = failed?.methodUnavailable == true,
            build = build.takeIf { item.app.result != BatchApp.Result.Done },
        )
    }

    /** Has [backend] build [apps] of the run [id]. */
    private suspend fun build(id: String, backend: BuildingBackend, apps: List<BatchItem>, turn: Turn) {
        turn.begin(backend, apps.map { it.id })
        working(id, backend) {
            backend.run(BackendWork(id, apps.map { BackendWork.App(it.app.packageName, it.uninstallFirst) }, systemInstaller), turn)
        }
    }

    /** Does [work], which is [backend]'s for the run [id]: the sheet's buttons and Android's questions are about it meanwhile. */
    private suspend fun working(id: String, backend: BuildingBackend, work: suspend () -> Unit) {
        working = backend to id
        coroutineScope {
            val questions = launch {
                launch { backend.asking(id).collect { asking.value = it } }
                backend.agreed(id).collect { agreed.value = it }
            }
            try {
                work()
            } finally {
                questions.cancel()
                asking.value = false
                agreed.value = false
                working = null
            }
        }
    }

    /**
     * What one piece of work of the run [runId], done by [job], says: it keeps the [items] and what shows in step with it.
     * Invariant: once the run is cancelled it shows nothing more, or a late stage would replace what cancel() shows.
     */
    private inner class Turn(private val runId: String, private val job: Job) : WorkObserver {
        /** The result that ended the work before its last app, if one did. */
        var end: AppResult? = null
            private set

        private lateinit var backend: BuildingBackend
        private lateinit var ids: List<Int>

        /** What is known of each app whose turn has come, by its item's id. */
        private val known = ConcurrentHashMap<Int, Known>()

        fun begin(backend: BuildingBackend, ids: List<Int>) {
            this.backend = backend
            this.ids = ids
        }

        fun show(id: Int, stage: BuildStage, uninstalling: Boolean? = known.getValue(id).fixing) = with(known.getValue(id)) {
            _state.update { if (job.isActive) BuildState.Running(stage, name, kind, batch, uninstalling) else it }
        }

        /** The turn of the app [id] has come, with [request]. */
        suspend fun begin(id: Int, request: BuildRequest) {
            update(id) { it.copy(app = it.app.copy(name = request.profile.name, result = BatchApp.Result.Building)) }
            val fix = item(id).uninstallFirst
            known[id] = Known(request.profile.name, if (fix) BuildKind.REINSTALL else kindOf(request, item(id).order.backend), if (alone) null else batch(), fix)
        }

        override suspend fun next(app: Int): AppContents? {
            val id = ids[app]
            val request = request(item(id)) ?: return null.also { leaveOut(id) }
            begin(id, request)
            return try {
                contents(id, request)
            } catch (e: IOException) {
                // Here, so that no backend has to: with full storage the app fails like one that couldn't be built.
                finish(id, AppResult.Failed(e.message ?: "Reading or writing failed"))
                null
            }
        }

        /** What to build for the app [id], once that is written down. */
        private suspend fun contents(id: Int, request: BuildRequest): AppContents {
            show(id, BuildStage.RENDERING_ICON, uninstalling = if (item(id).uninstallFirst) installed(request) else null)
            val profile = request.profile
            val images = request.newImages
            fun image(file: String) = images[file] ?: container.store.image(profile.appId, file)
            return withContext(Dispatchers.IO) {
                val order = item(id).order
                val number = WebAppRecord.nextBuildNumber(request.existing, container.installedBuild(WebAppApk.packageNameFor(profile.appId))?.versionCode)
                val saved = SavedApp(order.appId, profile.name, WebAppApk.packageNameFor(order.appId), listed = order.listed != null)
                    .with(item(id)).copy(build = savedBuild(request, backend, number))
                container.work.building(runId, saved, images)
                val build = requireNotNull(saved.build).copy(signerFingerprint = backend.signerForBuild())
                container.work.signed(runId, saved.copy(build = build))
                known.computeIfPresent(id) { _, it -> it.copy(build = build, images = images) }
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

        /** The app of [item] is being installed already: [build], with the new [images]. */
        fun goOn(backend: BuildingBackend, item: BatchItem, build: SavedBuild, images: Map<String, ByteArray>) {
            begin(backend, listOf(item.id))
            known[item.id] = Known(item.app.name, item.kind(), if (alone) null else batch(), fixing, build, images)
        }

        override fun removed(app: Int) {
            // From here on, trying again only builds.
            update(ids[app]) { it.copy(uninstallFirst = false, app = it.app.copy(uninstalled = true)) }
            container.work.updateLater(runId, job = null) { it.inStep() }
        }

        override fun building(app: Int, stage: BuildStage) = show(ids[app], stage)

        override suspend fun installing(app: Int, session: Int) {
            val build = known.computeIfPresent(ids[app]) { _, it -> it.copy(build = it.build?.copy(session = session)) }?.build
            val appId = item(ids[app]).order.appId
            container.work.update(runId) { work -> work.copy(apps = work.apps.map { if (it.appId == appId) it.copy(build = build) else it }) }
        }

        override suspend fun ended(app: Int, result: AppResult) = finish(ids[app], result)

        /** The work on the app [id] ended; [result] is null when nobody was there to hear how. */
        suspend fun finish(id: Int, result: AppResult?) {
            if (result is AppResult.Installed) {
                val (build, images) = known.getValue(id).let { requireNotNull(it.build) { "an app that is installed was asked for" } to it.images }
                try {
                    done(id, container.work.install(build.copy(templateVersion = result.templateVersion, signerFingerprint = result.signerFingerprint), images))
                } catch (e: IOException) {
                    // Its build stays written down, and the next look finds it installed.
                    failed(id, BatchApp.Result.Failed(e.message ?: "Reading or writing failed"))
                }
            } else {
                take(id, result)
            }
            // Still being built: Android can end Shrimpl while the user is in its settings.
            if (result != AppResult.NeedsPermission) container.work.update(runId) { it.inStep() }
        }

        /** Takes what came of the app [id], which isn't installed. */
        fun take(id: Int, result: AppResult?) = when (result) {
            null -> failed(id, BatchApp.Result.Failed(why = null))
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
            val kind = known.getValue(id).kind
            update(id) { it.copy(app = it.app.copy(result = BatchApp.Result.Done, uninstalled = false), installed = BuildState.Done(record, kind, fixing)) }
            onInstalled(record)
        }
    }

    /**
     * What a [Turn] knows of one app: what shows while it is built, and once it is asked for, its [build] with the new
     * [images]. [fix]: its installed copy has to go first.
     */
    private data class Known(
        val name: String,
        val kind: BuildKind,
        val batch: Batch?,
        private val fix: Boolean,
        val build: SavedBuild? = null,
        val images: Map<String, ByteArray> = emptyMap(),
    ) {
        /** [BuildState.Running.uninstalling] once the uninstall is over. */
        val fixing: Boolean? get() = if (fix) false else null
    }

    /** The user has closed the end of the run [id]: only an install that can still finish is kept of it. */
    private fun forget(id: String) {
        written -= id
        container.work.finish(id, job)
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
            turn.show(item.id, BuildStage.RENDERING_ICON, uninstalling = true)
            delay(SIMULATED_STEP_MS)
        }
        update(item.id) { it.copy(uninstallFirst = false) }
        BuildStage.entries.forEach { stage ->
            turn.show(item.id, stage)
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

    private suspend fun kindOf(request: BuildRequest, by: BackendRef): BuildKind = when {
        // R2.3: one that was another backend's becomes this one's.
        request.existing == null || request.existing.backend != by -> BuildKind.CREATE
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
        startRun(listOf(item.order), override, fix = true, bySystem = systemInstaller)
    }

    override fun showInstaller() {
        working?.let { (backend, id) -> backend.showQuestion(id) }
    }

    override fun cancel() {
        if (job?.isActive == true) {
            // Android is asked already, and its answer ends the run.
            if (stopping) return
            // Before the question goes, or "Installing" would show for a moment. Without a question the end below replaces it.
            _state.update { (it as? BuildState.Running)?.copy(cancelling = true) ?: it }
            if (working?.let { (backend, id) -> backend.cancel(id) } == true || goingOn) {
                stopping = true
                // Written down at once: a process that ends before Android's answer doesn't make a failure of it.
                container.work.updateLater(runId, job = null) { it.inStep() }
                return
            }
        }
        job?.cancel()
        items.filter { it.app.result == BatchApp.Result.Building }.forEach { result(it.id, BatchApp.Result.Cancelled) }
        // Written down before the job has ended, too: one that installs through Shizuku or Root ends only with that install.
        val cancelled = items
        container.work.updateLater(runId, job = null) { it.inStep(cancelled) }
        end(ended())
    }

    override fun dismiss() {
        if (job?.isActive != true) end(null)
    }

    /** Shows [state], and with none forgets the run: there is nothing to try again. */
    private fun end(state: BuildState?) {
        if (state == null) {
            written.toList().forEach { forget(it) }
            items = emptyList()
        } else {
            container.work.updateLater(runId, job) { it.inStep() }
        }
        _state.value = state
    }
}

private const val TAG = "BuildController"

/** How long each simulated stage shows (R13), as real stages do at least. */
private const val SIMULATED_STEP_MS = 500L
