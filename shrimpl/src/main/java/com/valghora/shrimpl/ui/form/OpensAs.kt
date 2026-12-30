package com.valghora.shrimpl.ui.form

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.valghora.shrimpl.R
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.core.AppOption
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppDraft
import com.valghora.shrimpl.discovery.SiteDiscovery
import com.valghora.shrimpl.ui.common.OptionCard
import com.valghora.shrimpl.ui.common.OptionCards
import com.valghora.shrimpl.ui.common.SectionTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn

/**
 * How an app opens (docs/SHRIMPL_SPEC.md R3.3): with which backend. [atHome]: its address is on the local network, which not
 * each of them can open (R16.7). [own]: what the saved app opens with, which it can keep although nothing new can have it (R17.10).
 */
internal class OpensAs(private val backends: Backends, private val chosen: BackendRef, private val atHome: Boolean, own: BackendRef = chosen) {
    /** What the user can pick from, those that install an app first. It is something only when there is more than one. */
    private val offered = (backends.all + listOfNotNull(backends.of(own).takeIf { it.away != null })).filter { it.card != null }.sortedByDescending { it.installsApps }
    private val backend = backends.of(chosen)

    /** Whether [option] has a place on the page: the app can have it, or could if it opened another way. */
    fun shows(option: AppOption): Boolean = when (option) {
        // It depends on Stay connected.
        AppOption.PAUSE_SCREEN_OFF -> shows(AppOption.STAY_CONNECTED)
        else -> supports(option) || other(option) != null
    }

    fun supports(option: AppOption) = backend.supports(option)

    private fun other(option: AppOption): Backend? = offered.firstOrNull { it.supports(option) }

    /** What to pick to use [option], or null when the app can have it (R1.6). */
    @Composable
    fun needs(option: AppOption): String? =
        if (supports(option)) null else other(option)?.card?.let { stringResource(R.string.setting_needs, it.name(LocalResources.current)) }

    /** What is wrong with the address for the way chosen, or null. */
    @Composable
    fun addressError(): String? = if (atHome && !backend.opensLocalNetwork) stringResource(R.string.address_local_network) else null

    /** A card for each way there is, under their title, or nothing when there is one alone. */
    @Composable
    fun Cards(onSelect: (BackendRef) -> Unit) {
        if (offered.size < 2) return
        val resources = LocalResources.current
        SectionTitle(stringResource(R.string.section_variant), R.drawable.ic_section_variant)
        OptionCards {
            offered.forEach { backend ->
                val card = backend.card ?: return@forEach
                val selected = backend.ref == chosen
                val canOpen = !atHome || backend.opensLocalNetwork
                OptionCard(
                    card.name(resources), if (canOpen) card.detail(resources) else stringResource(R.string.open_as_web_local), card.icon, selected,
                    onSelect = { onSelect(backend.ref) }, enabled = canOpen || selected,
                )
            }
        }
    }
}

/** Whether the address of [draft] is on the local network (R16.7), looked up again whenever it changes. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun SiteDiscovery.atHome(draft: Flow<WebAppDraft?>, scope: CoroutineScope): StateFlow<Boolean> =
    draft.map { it?.form?.startUrl }.distinctUntilChanged().mapLatest { it != null && isAtHome(it) }.stateIn(scope, SharingStarted.Eagerly, false)
