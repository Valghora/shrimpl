package com.valghora.shrimpl.ui.common

import com.valghora.shrimpl.AppContainer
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
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the build sheet shows (docs/SHRIMPL_SPEC.md R3.4). */
sealed interface BuildState {
    /** The rebuild page's first step (R11.11): it asks whether to rebuild [name]. */
    data class Confirming(val name: String) : BuildState

    /**
     * Building [name], as a new app, an update or a reinstall ([kind]). [batch]: which app of an
     * Update all or Fix all it is; null for a single build. [uninstalling]: for Fix (R11.7), whether
     * the old copy is still being uninstalled (true) or already is (false); null without that step.
     * [waitingForUser]: installing or uninstalling, and the system is waiting for the user to
     * confirm (R6.5).
     */
    data class Running(
        val stage: WebAppFactory.Stage,
        val name: String,
        val kind: BuildKind,
        val batch: BatchProgress? = null,
        val uninstalling: Boolean? = null,
        val waitingForUser: Boolean = false,
    ) : BuildState {
        /** The system's own screen is in charge: installing, or uninstalling for Fix. */
        val withSystem: Boolean get() = stage == WebAppFactory.Stage.INSTALLING || uninstalling == true
    }

    data class Done(val record: WebAppRecord) : BuildState

    /** Update all or Fix all ([fixed]) finished: the apps that were updated or fixed, and the ones that failed with why. */
    data class BatchDone(val updated: List<String>, val failed: List<Pair<String, String>>, val fixed: Boolean = false) : BuildState

    /** The system installer needs "Install unknown apps" for Shrimpl (R6.3). */
    data object NeedsUnknownSources : BuildState

    /**
     * [offerSystemInstaller]: Shevery or root stopped working; the system installer can do this one (R6.2).
     * [otherKey]: the installed copy is signed with another key, which trying again can't get past
     * (R3.4); [canFix]: Shrimpl has the app's record, so Fix (R11.7) can uninstall and rebuild it.
     */
    data class Failed(
        val message: String,
        val offerSystemInstaller: Boolean,
        val otherKey: Boolean = false,
        val canFix: Boolean = false,
        /** The app's name. */
        val name: String? = null,
    ) : BuildState
}

/** What a build does: makes a new app, updates an installed one, or installs a known one again. */
enum class BuildKind { CREATE, UPDATE, REINSTALL }

/** The app being built during Update all or Fix all: [index] (from 1) of [total]. */
data class BatchProgress(val index: Int, val total: Int)

/** One build of a batch; [uninstallFirst] for Fix (R11.7): the installed copy is uninstalled first. */
private data class BatchItem(val request: BuildRequest, val uninstallFirst: Boolean)

/** Runs builds for a screen's ViewModel and exposes their progress. */
class BuildController(private val container: AppContainer, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<BuildState?>(null)
    val state: StateFlow<BuildState?> = combine(_state, container.installers.session.confirmation) { state, confirmation ->
        if (state is BuildState.Running && state.withSystem && confirmation != null) {
            state.copy(waitingForUser = true)
        } else {
            state
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private var job: Job? = null

    /** Update all's or Fix all's builds not done yet, with what is done so far, to resume after a permission prompt. */
    private var pendingBatch: List<BatchItem>? = null

    /** A single app's build that failed, for Try again and Use system installer; past its uninstall, if it had one. */
    private var failedItem: BatchItem? = null
    private var batchUpdated = emptyList<String>()
    private var batchFailed = emptyList<Pair<String, String>>()
    private var batchTotal = 0

    /** The batch is Fix all, kept across a resume (whose first item is no longer uninstalled first). */
    private var batchFixing = false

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
     * [run]s at once (R11.6), or, when [requests] rebuild a recovered app Shrimpl can't tell a Shrimpl
     * made ([WebAppRecord.trusted]), once the user confirms: any app can take a web app's package name,
     * and building it would sign that app's settings with Shrimpl's key.
     */
    private fun afterConfirming(requests: List<BuildRequest>, run: () -> Unit) {
        if (job?.isActive == true || held != null) return
        val recovered = requests.mapNotNull { it.existing }.filter { it.unverified && it.appId !in confirmed }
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
    fun start(request: BuildRequest, installer: Installer? = null) = startBatch(listOf(BatchItem(request, uninstallFirst = false)), installer)

    /**
     * Update all (R2.4): builds [requests] one after another. A failure doesn't stop the rest; the
     * sheet ends with what was updated and what failed. Only "Install unknown apps" pauses the run,
     * which [retry] then resumes. [installer] is as in [start].
     */
    fun startAll(requests: List<BuildRequest>, installer: Installer? = null) = startBatch(requests.map { BatchItem(it, uninstallFirst = false) }, installer)

    /**
     * Fix and Fix all (R11.7): for each app signed with another key, uninstalls the installed copy,
     * then builds it again from its record with the current key. Cancelling an uninstall stops the
     * run; one app alone ends like a single build.
     */
    fun startFix(requests: List<BuildRequest>) = startBatch(requests.map { BatchItem(it, uninstallFirst = true) })

    /**
     * One build, Update all and Fix all alike: one app is a batch of one, which ends like a single build.
     * [installer] replaces the method chosen in Settings.
     */
    private fun startBatch(items: List<BatchItem>, installer: Installer? = null) =
        afterConfirming(items.map { it.request }) { startBatchNow(items, installer) }

    private fun startBatchNow(items: List<BatchItem>, installer: Installer?) {
        if (job?.isActive == true || items.isEmpty()) return
        batchUpdated = emptyList()
        batchFailed = emptyList()
        batchTotal = items.size
        batchFixing = items.any { it.uninstallFirst }
        runBatch(items, installer)
    }

    private fun runBatch(items: List<BatchItem>, override: Installer? = null) {
        pendingBatch = items
        failedItem = null
        job = scope.launch {
            val installer = override ?: container.installers.preferred()
            val single = batchTotal == 1
            var lastInstalled: WebAppRecord? = null
            var offerSystemInstaller = false
            var otherKey = false
            for ((i, item) in items.withIndex()) {
                val request = item.request
                val progress = if (single) null else BatchProgress(batchTotal - items.size + i + 1, batchTotal)
                val kind = if (item.uninstallFirst) BuildKind.REINSTALL else kindOf(request)
                val uninstallStep = if (item.uninstallFirst) false else null
                fun running(stage: WebAppFactory.Stage, uninstalling: Boolean? = uninstallStep) =
                    BuildState.Running(stage, request.profile.name, kind, batch = progress, uninstalling = uninstalling)
                val tags = simulated(request)
                if (item.uninstallFirst && tags == null) {
                    _state.value = running(WebAppFactory.Stage.RENDERING_ICON, uninstalling = true)
                    when (val result = installer.uninstall(requireNotNull(request.existing) { "Fix needs an existing app" }.packageName)) {
                        InstallResult.Success -> Unit
                        // Turning the uninstall down stops the run; this app stays as it was.
                        InstallResult.NeedsUnknownSources, InstallResult.Cancelled -> break
                        is InstallResult.Failure -> {
                            batchFailed = batchFailed + (request.profile.name to result.message)
                            if (single) failedItem = item
                            continue
                        }
                    }
                }
                val outcome = if (tags != null) {
                    simulate(requireNotNull(request.existing), tags, item.uninstallFirst) { stage, uninstalling -> _state.value = running(stage, uninstalling) }
                } else {
                    _state.value = running(WebAppFactory.Stage.RENDERING_ICON)
                    container.factory.build(request, installer) { _state.value = running(it) }
                }
                when (outcome) {
                    is BuildOutcome.Installed -> {
                        batchUpdated = batchUpdated + request.profile.name
                        lastInstalled = outcome.record
                        onInstalled(outcome.record)
                    }
                    BuildOutcome.NeedsUnknownSources -> {
                        // Resumed by retry(); this app is already uninstalled, so it isn't uninstalled again.
                        pendingBatch = listOf(item.copy(uninstallFirst = false)) + items.drop(i + 1)
                        _state.value = BuildState.NeedsUnknownSources
                        return@launch
                    }
                    // Cancelling one install stops the run; the rest keep their buttons.
                    BuildOutcome.Cancelled -> break
                    is BuildOutcome.Failed -> {
                        batchFailed = batchFailed + (request.profile.name to outcome.message)
                        offerSystemInstaller = outcome.installMethodUnavailable
                        otherKey = outcome.otherKey
                        // Its uninstall, if any, is done: trying again only builds.
                        if (single) failedItem = item.copy(uninstallFirst = false)
                    }
                }
            }
            pendingBatch = null
            _state.value = when {
                !single -> BuildState.BatchDone(batchUpdated, batchFailed, fixed = batchFixing)
                lastInstalled != null -> BuildState.Done(lastInstalled)
                batchFailed.isNotEmpty() -> BuildState.Failed(
                    batchFailed.first().second,
                    offerSystemInstaller,
                    otherKey = otherKey,
                    canFix = otherKey && failedItem?.request?.existing != null,
                    name = batchFailed.first().first,
                )
                else -> null
            }
        }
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
        show: (WebAppFactory.Stage, Boolean?) -> Unit,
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

    /** Asks the package manager off the main thread (anr-audit-and-fix skill). */
    private suspend fun kindOf(request: BuildRequest): BuildKind = when {
        request.existing == null -> BuildKind.CREATE
        withContext(Dispatchers.IO) { container.isInstalled(request.existing.packageName) } -> BuildKind.UPDATE
        else -> BuildKind.REINSTALL
    }

    /** Builds the app that failed again (or resumes Update all or Fix all), optionally with the system installer. */
    fun retry(withSystemInstaller: Boolean = false) {
        if (job?.isActive == true) return
        val installer = if (withSystemInstaller) container.installers.session else null
        pendingBatch?.let { return runBatch(it, installer) }
        failedItem?.let { runBatch(listOf(it), installer) }
    }

    /** Fix (R11.7) for the app whose update Android refused as signed with another key (R3.4). */
    fun fixFailed() {
        if (job?.isActive == true) return
        val item = failedItem?.takeIf { it.request.existing != null } ?: return
        startFix(listOf(item.request))
    }

    /** Brings back the system installer's confirmation screen the user left unfinished (R6.5). */
    fun showInstaller() = container.installers.session.showConfirmation()

    /**
     * Stops a build before it is handed to the installer, or, while the system installer waits for
     * the user, cancels that install (R6.5); the build then ends as cancelled.
     */
    fun cancel() {
        val session = container.installers.session
        if (session.confirmation.value != null && job?.isActive == true) {
            session.cancelConfirmation()
            return
        }
        job?.cancel()
        pendingBatch = null
        failedItem = null
        _state.value = null
    }

    /** Closes the build sheet once nothing is running; a running build keeps it. */
    fun dismiss() {
        if (job?.isActive != true) {
            pendingBatch = null
            _state.value = null
        }
    }
}

/** How long each simulated stage shows (R13), as real stages do at least. */
private const val SIMULATED_STEP_MS = 500L
