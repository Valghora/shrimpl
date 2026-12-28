package com.valghora.shrimpl.store

import android.content.Context
import androidx.compose.runtime.Composable
import com.valghora.shrimpl.backend.Backend
import com.valghora.shrimpl.backend.InstallMethods
import com.valghora.shrimpl.core.discovery.SimpleIcons
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.ui.common.MessageState
import com.valghora.shrimpl.update.SelfUpdates

/**
 * What a store's build adds to Shrimpl (docs/SHRIMPL_SPEC.md R12.8). Each flavor's source set has an
 * object `com.valghora.shrimpl.store.Store` implementing it: the standard build (GitHub, Obtainium,
 * F-Droid) adds the APK builder, its own updates, Brand icons and the search of sites at home; the Google Play build
 * has none of them. A class or text of these belongs to the standard build's source set, so that the Play build
 * doesn't contain it.
 */
interface StoreFeatures {
    /** Where Brand icons come from (R10.1), or null where new apps get the website's icon. */
    val brands: SimpleIcons?

    /** Whether the search reaches sites on the local network (R9.4). */
    val searchesLocalNetwork: Boolean

    /** Makes the parts of the container that only some builds have, once. */
    fun parts(context: Context, settings: AppSettings): StoreParts

    /** Settings' Installation section (R6.2). */
    @Composable
    fun InstallSettings()

    /** Settings' Signing section (R5.2), whose [messages] the page shows. */
    @Composable
    fun SigningSettings(messages: MessageState)

    /** The items of Settings' About section (R14.3); selecting the version is [onChangelog] (R14.7). */
    @Composable
    fun AboutItems(onChangelog: () -> Unit)
}

/** What [StoreFeatures.parts] makes: the APK builder ([included], R4.6), its [installMethods], and Shrimpl's own [updates] (R14). */
class StoreParts(val included: Backend? = null, val installMethods: InstallMethods = InstallMethods.None, val updates: SelfUpdates? = null)
