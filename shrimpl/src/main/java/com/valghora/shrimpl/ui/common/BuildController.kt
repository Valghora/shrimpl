package com.valghora.shrimpl.ui.common

import android.util.Log
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildOutcome
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.build.WebAppFactory
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.testing.TestTag
import com.valghora.shrimpl.install.InstallResult
import com.valghora.shrimpl.install.Installer
import com.valghora.shrimpl.testing.TestMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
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
        val stage: WebAppFactory.Stage,
        val name: String,
        val kind: BuildKind,
        val batch: Batch? = null,
        val uninstalling: Boolean? = null,
        val waitingForUser: Boolean = false,
        val cancelling: Boolean = false,
    ) : BuildState {
        /** The system's own screen is in charge: installing, or uninstalling for Fix. */
        val withSystem: Boolean get() = stage == WebAppFactory.Stage.INSTALLING || uninstalling == true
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
     * One app wasn't built: [message] is why, or null when Fix was cancelled once it had uninstalled the app.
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

        /** [otherKey] is [BuildState.Failed.otherKey], and [methodUnavailable] its [BuildState.Failed.offerSystemInstaller]. */
        data class Failed(val why: String, val otherKey: Boolean = false, val methodUnavailable: Boolean = false) : Result
    }

    /** Whether building it again can work: not while it is done, nor when only Fix would help (R3.4). */
    val canTryAgain: Boolean get() = result != Result.Done && (result as? Result.Failed)?.otherKey != true
}

/**
 * One build of a run, the state of its [app], and [uninstallFirst] for Fix (R11.7): the installed copy still has to
 * go. [installed]: how it ends alone, once it is installed.
 */
private data class BatchItem(val order: BuildOrder, val uninstallFirst: Boolean, val app: BatchApp, val installed: BuildState.Done? = null)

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
    val state: StateFlow<BuildState?> = combine(_state, container.installers.session.confirmation) { state, confirmation ->
        if (state is BuildState.Running && state.withSystem && confirmation != null) {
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

    /**
     * What this run installs with instead of the method chosen in Settings: the system installer, once the user
     * picked it for the run (R6.2), which holds for its Try again and after "Install unknown apps" too.
     */
    private var override: Installer? = null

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

    /**
     * Builds and installs one app with [installer], or the method
     * chosen in Settings; does nothing while a build runs.
     */
    fun start(order: BuildOrder, installer: Installer? = null) = startRun(listOf(order), uninstallFirst = false, installer)

    /**
     * Update all (R2.4): builds [orders] one after another. A failure doesn't stop the rest; the
     * sheet ends with what became of each. Only "Install unknown apps" pauses the run,
     * which [retry] then resumes. [installer] is as in [start].
     */
    fun startAll(orders: List<BuildOrder>, installer: Installer? = null) = startRun(orders, uninstallFirst = false, installer)

    /**
     * Fix and Fix all (R11.7): for each app signed with another key, uninstalls the installed copy,
     * then builds it again from its record with the current key. Cancelling an uninstall stops the
     * run; one app alone ends like a single build. [installer] is as in [start].
     */
    fun startFix(orders: List<BuildOrder>, installer: Installer? = null) = startRun(orders, uninstallFirst = true, installer)

    /**
     * One build, Update all and Fix all alike: one app is a batch of one, which ends like a single build.
     * [installer] replaces the method chosen in Settings.
     */
    private fun startRun(orders: List<BuildOrder>, uninstallFirst: Boolean, installer: Installer?) = afterConfirming(orders) {
        if (job?.isActive == true || orders.isEmpty()) return@afterConfirming
        items = orders.map { BatchItem(it, uninstallFirst, BatchApp(it.name, it.listed?.packageName.orEmpty())) }
        alone = orders.size == 1
        fixing = uninstallFirst
        override = installer
        run()
    }

    private fun batch() = Batch(items.map { it.app }, fixing)

    private fun update(index: Int, change: (BatchItem) -> BatchItem) {
        items = items.mapIndexed { i, item -> if (i == index) change(item) else item }
    }

    private fun result(index: Int, result: BatchApp.Result) = update(index) { it.copy(app = it.app.copy(result = result)) }

    /** The list of an Update all or Fix all says only that the app failed, so [why] goes to the log. */
    private fun failed(index: Int, failure: BatchApp.Result.Failed) {
        Log.w(TAG, "Can't build ${items[index].app.name}: ${failure.why}")
        result(index, failure)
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
            )
            else -> null
        }
    }

    /** Builds the [items] that wait, in order, with [override] or the method chosen in Settings. */
    private fun run() {
        val stopped = job
        stopping = false
        // A list goes on at once: the run before it can take a moment to stop, and its end would still show, with buttons
        // that do nothing.
        if (!alone) {
            val next = items.indexOfFirst { it.app.result == BatchApp.Result.Waiting }
            result(next, BatchApp.Result.Building)
            val fix = items[next].uninstallFirst
            _state.value = BuildState.Running(
                WebAppFactory.Stage.RENDERING_ICON, items[next].app.name, if (fix) BuildKind.REINSTALL else BuildKind.UPDATE, batch(), uninstalling = true.takeIf { fix },
            )
        }
        job = scope.launch {
            // One that was cancelled can still be writing the file this one writes, also when this one is cancelled too.
            withContext(NonCancellable) { stopped?.join() }
            ensureActive()
            val installer = override ?: container.installers.preferred()
            while (true) {
                val i = items.indexOfFirst { it.app.result == BatchApp.Result.Waiting || it.app.result == BatchApp.Result.Building }
                if (i < 0) break
                val item = items[i]
                val record = item.order.listed?.let { container.store.get(it.appId) }
                if (item.order.listed != null && record == null) {
                    // It left Shrimpl's list since the run started, so there is nothing to build.
                    items = items.filterIndexed { at, _ -> at != i }
                    continue
                }
                val request = item.order.from(record)
                update(i) { it.copy(app = it.app.copy(name = request.profile.name, result = BatchApp.Result.Building)) }
                val batch = if (alone) null else batch()
                val kind = if (item.uninstallFirst) BuildKind.REINSTALL else kindOf(request)
                // Stages are reported from the builder's thread too. Invariant: once this run is cancelled it shows
                // nothing more, or a late stage would replace what cancel() shows.
                fun show(stage: WebAppFactory.Stage, uninstalling: Boolean? = if (item.uninstallFirst) false else null) =
                    _state.update { if (isActive) BuildState.Running(stage, request.profile.name, kind, batch, uninstalling) else it }
                val tags = simulated(request)
                if (item.uninstallFirst && tags == null && !installed(request)) {
                    // Uninstalled in the meantime, here or by the user: Android would refuse to do it again.
                    update(i) { it.copy(app = it.app.copy(uninstalled = true)) }
                } else if (item.uninstallFirst && tags == null) {
                    // Asked for only once the build is done, a permission that isn't given would leave the app uninstalled.
                    if (installer.needsUnknownSources()) return@launch pauseForPermission(i)
                    show(WebAppFactory.Stage.RENDERING_ICON, uninstalling = true)
                    val result = installer.uninstall(requireNotNull(request.existing) { "Fix needs an existing app" }.packageName)
                    ensureActive()
                    when (result) {
                        InstallResult.Success -> update(i) { it.copy(app = it.app.copy(uninstalled = true)) }
                        // Turning the uninstall down stops the run; this app stays as it was.
                        InstallResult.NeedsUnknownSources, InstallResult.Cancelled -> {
                            result(i, BatchApp.Result.Cancelled)
                            break
                        }
                        is InstallResult.Failure -> {
                            failed(i, BatchApp.Result.Failed(result.message, methodUnavailable = result.methodUnavailable))
                            if (stopping) break
                            continue
                        }
                    }
                    if (stopping) {
                        // Cancelled too late to keep the app.
                        update(i) { it.copy(uninstallFirst = false) }
                        result(i, BatchApp.Result.Cancelled)
                        break
                    }
                }
                // From here on, trying again only builds.
                update(i) { it.copy(uninstallFirst = false) }
                val outcome = if (tags != null) {
                    simulate(requireNotNull(request.existing), tags, item.uninstallFirst, ::show)
                } else {
                    show(WebAppFactory.Stage.RENDERING_ICON)
                    container.factory.build(request, installer) { show(it) }
                }
                // A cancelled build can still end by itself, when cancel() has already said how.
                ensureActive()
                when (outcome) {
                    is BuildOutcome.Installed -> {
                        update(i) {
                            it.copy(app = it.app.copy(result = BatchApp.Result.Done, uninstalled = false), installed = BuildState.Done(outcome.record, kind, fixing))
                        }
                        onInstalled(outcome.record)
                    }
                    BuildOutcome.NeedsUnknownSources -> return@launch pauseForPermission(i)
                    // Cancelling one install stops the run; the rest keep their buttons.
                    BuildOutcome.Cancelled -> {
                        result(i, BatchApp.Result.Cancelled)
                        break
                    }
                    is BuildOutcome.Failed -> failed(i, BatchApp.Result.Failed(outcome.message, outcome.otherKey, outcome.installMethodUnavailable))
                }
                if (stopping) break
            }
            end(ended())
        }
    }

    /** The run stops at item [i] until the user allows "Install unknown apps" (R6.3), and [retry] goes on from there. */
    private fun pauseForPermission(i: Int) {
        result(i, BatchApp.Result.Waiting)
        _state.value = BuildState.NeedsUnknownSources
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
     * Walks the sheet for [record] through the stages (R13.2), [uninstallFirst] adding Uninstalling, at
     * the usual pace without touching the app or its record, then ends as the [tags] say: "Install unknown apps",
     * waiting for confirmation (until Cancel), turned down, failed, or installed.
     */
    private suspend fun simulate(
        record: WebAppRecord,
        tags: Set<TestTag>,
        uninstallFirst: Boolean,
        show: (WebAppFactory.Stage, uninstalling: Boolean?) -> Unit,
    ): BuildOutcome {
        if (uninstallFirst) {
            show(WebAppFactory.Stage.RENDERING_ICON, true)
            delay(SIMULATED_STEP_MS)
        }
        WebAppFactory.Stage.entries.forEach { stage ->
            show(stage, if (uninstallFirst) false else null)
            delay(SIMULATED_STEP_MS)
        }
        return when {
            TestTag.UNKNOWN_SOURCES in tags -> BuildOutcome.NeedsUnknownSources
            TestTag.WAIT in tags -> {
                (_state.value as? BuildState.Running)?.let { _state.value = it.copy(waitingForUser = true) }
                awaitCancellation()
            }
            TestTag.CANCEL in tags -> BuildOutcome.Cancelled
            TestTag.FAIL in tags -> BuildOutcome.Failed("Simulated failure: this app is tagged fail")
            else -> BuildOutcome.Installed(record)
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
        if (withSystemInstaller) override = container.installers.session
        if (items.any { it.app.result == BatchApp.Result.Waiting }) run()
    }

    override fun fixFailed() {
        if (job?.isActive == true) return
        val item = items.singleOrNull()?.takeIf { it.order.listed != null } ?: return
        startFix(listOf(item.order), override)
    }

    override fun showInstaller() = container.installers.session.showConfirmation()

    override fun cancel() {
        val session = container.installers.session
        if (job?.isActive == true) {
            // Android is asked already, and its answer ends the run.
            if (stopping) return
            if (session.confirmation.value != null) {
                stopping = true
                _state.update { (it as? BuildState.Running)?.copy(cancelling = true) ?: it }
                session.cancelConfirmation()
                return
            }
        }
        job?.cancel()
        items.indices.filter { items[it].app.result == BatchApp.Result.Building }.forEach { result(it, BatchApp.Result.Cancelled) }
        end(ended())
    }

    override fun dismiss() {
        if (job?.isActive != true) end(null)
    }

    /** Shows [state], and with none forgets the run: there is nothing to try again. */
    private fun end(state: BuildState?) {
        if (state == null) items = emptyList()
        _state.value = state
    }
}

private const val TAG = "BuildController"

/** How long each simulated stage shows (R13), as real stages do at least. */
private const val SIMULATED_STEP_MS = 500L
