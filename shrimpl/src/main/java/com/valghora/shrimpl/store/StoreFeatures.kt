package com.valghora.shrimpl.store

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import com.valghora.shrimpl.backend.BuildingBackend
import com.valghora.shrimpl.backend.InstallMethods
import com.valghora.shrimpl.core.discovery.SimpleIcons
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.plugins.IncludedPlugin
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

    /**
     * Whether web apps in Shrimpl's own window can use the camera, microphone and location (R16.5). Not where Shrimpl also
     * installs apps, which have permissions of their own.
     */
    val sitePermissions: Boolean

    /** What the build sheet says about Shrimpl's own installs, or null in a build that installs nothing itself. */
    val installHelp: InstallHelp?

    /**
     * Makes the parts of the container that only some builds have, once. [hasApps]: whether the included APK builder has made apps, and
     * [onNewKey] is called when they are signed with another key from now on.
     */
    fun parts(context: Context, settings: AppSettings, hasApps: () -> Boolean, onNewKey: () -> Unit): StoreParts

    /** What to do before moving to another Shrimpl, which the backup page says first (R11.12); null in a build whose apps need no key to move. */
    @get:StringRes
    val beforeMoving: Int?

    /** Settings' Installation section (R6.2), whose [messages] the page shows. */
    @Composable
    fun InstallSettings(messages: MessageState)

    /** The items of Settings' About section (R14.3); selecting the version is [onChangelog] (R14.7). */
    @Composable
    fun AboutItems(onChangelog: () -> Unit)
}

/**
 * What a build of Shrimpl that installs apps itself says and does when Android doesn't let it yet (R6.3), and when the
 * chosen install method stopped working (R6.2).
 */
interface InstallHelp {
    @get:StringRes
    val permissionTitle: Int

    @get:StringRes
    val permissionDetail: Int

    @get:StringRes
    val methodStopped: Int

    /** [methodStopped] for the apps of a list. */
    @get:StringRes
    val methodStoppedForList: Int

    /** The button that goes on with the system installer. */
    @get:StringRes
    val systemInstaller: Int

    /** Whether Android lets Shrimpl install apps. */
    fun isAllowed(context: Context): Boolean

    /** Opens the page of Android's settings that allows it. */
    fun openSettings(context: Context)
}

/** What [StoreFeatures.parts] makes: the APK builder ([builder], R4.6) as a plugin that is [included] (R17.9), its [installMethods], and Shrimpl's own [updates] (R14). */
class StoreParts(
    val builder: BuildingBackend? = null,
    val included: List<IncludedPlugin> = emptyList(),
    val installMethods: InstallMethods = InstallMethods.None,
    val updates: SelfUpdates? = null,
)
