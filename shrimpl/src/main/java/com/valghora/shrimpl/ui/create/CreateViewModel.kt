package com.valghora.shrimpl.ui.create

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.valghora.shrimpl.AppContainer
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.DirectBackend
import com.valghora.shrimpl.build.BuildOrder
import com.valghora.shrimpl.build.BuildRequest
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.discovery.Discovered
import com.valghora.shrimpl.discovery.SearchFailure
import com.valghora.shrimpl.discovery.SiteDiscovery
import com.valghora.shrimpl.ui.common.AppMessage
import com.valghora.shrimpl.ui.common.BackupReminder
import com.valghora.shrimpl.ui.common.BuildController
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.ui.common.Notice
import com.valghora.shrimpl.core.MinDuration
import com.valghora.shrimpl.core.records.SiteColors
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.core.discovery.Discovery
import com.valghora.shrimpl.core.discovery.DiscoveryException
import com.valghora.shrimpl.core.profile.AppIds
import com.valghora.shrimpl.core.profile.Profile
import com.valghora.shrimpl.core.profile.ProfileForm
import com.valghora.shrimpl.core.records.IconRecord
import com.valghora.shrimpl.ui.common.Tone
import com.valghora.shrimpl.ui.common.canHaveApp
import com.valghora.shrimpl.ui.form.atHome
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The configuration page (docs/SHRIMPL_SPEC.md R3): URL, discovery, review, create. */
class CreateViewModel(private val container: AppContainer) : ViewModel() {
    sealed interface Step {
        data object EnterUrl : Step

        /** Searching, at [stage] (R3.2). */
        data class Discovering(val stage: SiteDiscovery.Stage) : Step

        /** The search stopped at [stage] with [message]. The site can't be used [outOfReach], so there is no going on without a search. */
        data class Failed(val stage: SiteDiscovery.Stage, val message: String, val outOfReach: Boolean = false) : Step

        /** Continue after a failed search: only the brand icon is looked up. */
        data object Continuing : Step

        data object Review : Step
    }

    private val _step = MutableStateFlow<Step>(Step.EnterUrl)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()

    /** The address isn't a web address (caught before searching, shown under the field). */
    private val _urlInvalid = MutableStateFlow(false)
    val urlInvalid: StateFlow<Boolean> = _urlInvalid.asStateFlow()

    /** Set once the page is in review. */
    private val _draft = MutableStateFlow<WebAppDraft?>(null)
    val draft: StateFlow<WebAppDraft?> = _draft.asStateFlow()

    /** The site is on the local network, which rules out a window of Shrimpl's (R16.7). */
    val atHome: StateFlow<Boolean> = container.discovery.atHome(_draft, viewModelScope)

    /** A new app opens the first way there is (R3.3). */
    private val firstBackend = container.backends.all.first().ref

    private val _created = MutableStateFlow<WebAppRecord?>(null)

    /** The app made in a window of Shrimpl's (R3.4), after which the page closes. */
    val created: StateFlow<WebAppRecord?> = _created.asStateFlow()

    /** Field key -> where discovery got a low- or medium-confidence value (R3.3). */
    var hints: Map<String, String> = emptyMap()
        private set
    var notes: List<Notice> = emptyList()
        private set

    /** The settings were made without a search that finished, so nothing on the page has been checked against the website. */
    var unsearched = false
        private set

    /** What went wrong, shown over the page (R1.7). */
    val messages = MessageState()

    val backupReminder = BackupReminder(container.settings)

    val build = BuildController(container, viewModelScope).apply { onInstalled = { backupReminder.created() } }

    /** The app IDs besides the list's that are taken (R11.2); read as the search ends, and again as the app is created. */
    private var otherIds = emptySet<String>()

    private suspend fun readOtherIds() {
        otherIds = container.otherIds()
    }

    private fun takenIds() = container.store.takenIds() + otherIds

    private fun newId(name: String) = AppIds.unique(name, takenIds())

    private var discovery: Job? = null

    /** A search waits for the user's answer to Android's local network permission (R9.4), which the page then asks for. */
    private val _askForLocalNetwork = MutableStateFlow(false)
    val askForLocalNetwork: StateFlow<Boolean> = _askForLocalNetwork.asStateFlow()

    private var localNetworkAnswer: CompletableDeferred<Boolean>? = null

    /** Updates the address as typed; a failed search starts over, since its error no longer applies. */
    fun setUrl(value: String) {
        _url.value = value
        _urlInvalid.value = false
        if (_step.value is Step.Failed) _step.value = Step.EnterUrl
    }

    /**
     * Searches the address (R3.2), showing each step for at least half
     * a second; flags an address that isn't one instead of searching.
     */
    fun search() {
        if (SiteDiscovery.normalizeUrl(_url.value) == null) {
            _urlInvalid.value = true
            return
        }
        discovery?.cancel()
        // Each search step stays on screen for at least MIN_STEP_MS (R3.2), so none flashes past.
        val pacer = MinDuration(MIN_STEP_MS, SystemClock::elapsedRealtime)
        discovery = viewModelScope.launch {
            var stage = SiteDiscovery.Stage.FETCHING_PAGE
            try {
                val found = container.discovery.discover(_url.value, ::localNetworkAllowed) {
                    stage = it
                    delay(pacer.remaining())
                    pacer.shown()
                    _step.value = Step.Discovering(it)
                }
                readOtherIds()
                delay(pacer.remaining())
                apply(found)
            } catch (e: SearchFailure) {
                delay(pacer.remaining())
                _step.value = Step.Failed(e.stage, e.message.orEmpty(), e.outOfReach)
            } catch (e: DiscoveryException) {
                delay(pacer.remaining())
                _step.value = Step.Failed(stage, e.message.orEmpty())
            }
        }
    }

    private suspend fun localNetworkAllowed(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        localNetworkAnswer = answer
        _askForLocalNetwork.value = true
        try {
            return answer.await()
        } finally {
            _askForLocalNetwork.value = false
        }
    }

    /** Android's question is on its way, so a page that is made again doesn't ask a second time. */
    fun localNetworkAsked() {
        _askForLocalNetwork.value = false
    }

    fun localNetworkAnswered(allowed: Boolean) {
        localNetworkAnswer?.complete(allowed)
    }

    /** Stops the search and goes back to the address. */
    fun cancelSearch() {
        discovery?.cancel()
        _step.value = Step.EnterUrl
    }

    /** Goes back to the address from a failed search, keeping what was typed. */
    fun backToUrl() {
        _step.value = Step.EnterUrl
    }

    /** Discovery failed (R3.2), so start from defaults for the address, with the simple-icons brand if one matches. */
    fun continueWithoutDiscovery() {
        val url = SiteDiscovery.normalizeUrl(_url.value) ?: return
        val host = requireNotNull(java.net.URI(url).host).lowercase().removePrefix("www.")
        val name = host.substringBefore('.').replaceFirstChar(Char::uppercaseChar)
        discovery?.cancel()
        _step.value = Step.Continuing
        discovery = viewModelScope.launch {
            val brand = container.discovery.simpleIcon(name)
            readOtherIds()
            val profile = Profile(
                name = brand?.title ?: name,
                appId = newId(brand?.title ?: name),
                startUrl = url,
                internalDomains = listOf(host),
                iconBackground = brand?.color ?: Discovery.DEFAULT_BRAND,
            )
            hints = emptyMap()
            notes = emptyList()
            unsearched = true
            val brandIcon = brand?.let { IconRecord.glyph(it.svg, "simple-icons '${it.slug}'") }
            _draft.value = WebAppDraft.create(
                ProfileForm.from(profile.forNewApp(), container.largeOrPc), brandIcon, website = null,
                SiteColors(iconBackground = brand?.color), firstBackend,
            )
            _step.value = Step.Review
        }
    }

    private fun apply(discovered: Discovered) {
        val found = discovered.draft
        val profile = found.toProfile().copy(appId = newId(found.name.value))
        hints = found.hints()
        notes = found.notes.map(Notice::of)
        unsearched = false
        // R10.1: the brand glyph (when found) and the site's own icon (else a letter) are both offered.
        _draft.value = WebAppDraft.create(
            ProfileForm.from(profile.forNewApp(), container.largeOrPc), discovered.brandIcon, discovered.websiteIcon,
            SiteColors(iconBackground = found.iconBackground.value, header = found.themeColor), firstBackend,
        )
        _step.value = Step.Review
    }

    /**
     * Takes the form's changes; the app ID follows the name, kept
     * unique, until the app is created (R3.3, R11.2).
     */
    fun update(draft: WebAppDraft) {
        val current = _draft.value ?: return
        val form = draft.form
        // The app id follows the name until the web app is created (R3.3).
        val appId = if (form.name != current.form.name) newId(form.name) else form.appId
        _draft.value = draft.copy(form = form.copy(appId = appId))
    }

    private var creating: Job? = null

    /** Builds and installs, or adds the app's window; false if the form has errors (they are shown next to the fields). */
    fun create(): Boolean {
        val draft = _draft.value ?: return false
        val profile = draft.form.result().profile ?: return false
        val backend = container.backends.of(draft.backend)
        if (!backend.opensLocalNetwork && atHome.value) return false
        if (creating?.isActive == true || _created.value != null) return true
        messages.clearError()
        creating = viewModelScope.launch {
            if (!container.canHaveApp(draft.backend, messages, profile.startUrl)) return@launch
            // Another window can have made an app of this name since the form opened.
            readOtherIds()
            val appId = if (profile.appId in takenIds()) newId(profile.name) else profile.appId
            if (backend !is DirectBackend) {
                val request = BuildRequest(profile.copy(appId = appId), draft.icons, draft.newImages, existing = null, siteColors = draft.siteColors)
                build.start(BuildOrder.create(request, draft.backend))
                return@launch
            }
            try {
                _created.value = container.directApps.create(backend, profile.copy(appId = appId), draft.icons, draft.newImages, draft.siteColors)
            } catch (_: IOException) {
                // Full storage, say. What was entered stays.
                messages.show(AppMessage(Tone.ERROR) { it.getString(R.string.web_app_not_saved, profile.name) })
            }
        }
        return true
    }

    private companion object {
        const val MIN_STEP_MS = 500L
    }
}
