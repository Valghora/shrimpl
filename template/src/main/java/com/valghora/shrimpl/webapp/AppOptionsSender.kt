package com.valghora.shrimpl.webapp

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.valghora.shrimpl.core.AdBlocking
import com.valghora.shrimpl.core.DarkMode
import com.valghora.shrimpl.core.UaMode
import com.valghora.shrimpl.core.adblock.FilterList
import com.valghora.shrimpl.core.adblock.HiddenElements
import com.valghora.shrimpl.core.profile.HeaderMode
import com.valghora.shrimpl.core.profile.MenuLayout
import com.valghora.shrimpl.core.records.AppOptionsSync
import com.valghora.shrimpl.core.records.BuilderIdentity
import com.valghora.shrimpl.core.records.LiveChanges
import com.valghora.shrimpl.core.records.LiveSettings
import com.valghora.shrimpl.runtime.SettingsLink
import com.valghora.shrimpl.runtime.SiteSession
import java.util.concurrent.Executors

/**
 * The app's link to the Shrimpl that built it: tells it what the App options panel changed
 * (docs/TEMPLATE_SPEC.md T5.8), so the app's edit page in Shrimpl shows it (docs/SHRIMPL_SPEC.md R11.9),
 * asks it for the live settings saved there (T5.9, R11.10), and opens its settings of this app (R11.11).
 * It talks only to the provider of [builder], the Shrimpl named in the APK, checked by package and signing
 * certificate, since any app can declare the same action; Shrimpl in turn checks the caller against its
 * own records. Without Shrimpl the choice still holds in the app until its next build; so it does in an APK that names no
 * builder, which talks to none.
 */
class AppOptionsSender(private val session: SiteSession, private val builder: BuilderIdentity?, private val lists: CopiedLists) : SettingsLink {
    private val context = session.appContext
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Sends what the user changed in the app. Off the main thread, never failing. */
    override fun send(changes: LiveChanges) {
        val extras = Bundle().apply {
            changes.userAgentMode?.let { putBoolean(AppOptionsSync.KEY_DESKTOP_SITE, it == UaMode.DESKTOP) }
            changes.darkMode?.let { putString(AppOptionsSync.KEY_DARK_MODE, it.name) }
            changes.pullToRefresh?.let { putBoolean(AppOptionsSync.KEY_PULL_TO_REFRESH, it) }
            changes.adBlocking?.let { putString(AppOptionsSync.KEY_AD_BLOCKING, it.name) }
            changes.hiddenElements?.let { putString(AppOptionsSync.KEY_HIDDEN_ELEMENTS, HiddenElements.encode(it)) }
            changes.menu?.let { putString(AppOptionsSync.KEY_MENU, it.encode()) }
        }
        io.execute {
            val saved = builderAuthorities().any { call(it, AppOptionsSync.METHOD, extras)?.getBoolean(AppOptionsSync.KEY_SAVED) == true }
            if (!saved) Log.i(session.profile.appId, "No Shrimpl saved the App options change; it holds in this build")
        }
    }

    /**
     * Asks Shrimpl for this app's settings page (docs/SHRIMPL_SPEC.md R11.11), after any change sent before,
     * and hands it to [onScreen] on the main thread; null when Shrimpl has none for this app.
     */
    override fun editScreen(onScreen: (PendingIntent?) -> Unit) = io.execute {
        val screen = builderAuthorities().firstNotNullOfOrNull { call(it, AppOptionsSync.METHOD_EDIT, null)?.getParcelable(AppOptionsSync.KEY_SCREEN, PendingIntent::class.java) }
        main.post { onScreen(screen) }
    }

    /** Whether the Shrimpl that built this app is installed, handed to [onAnswer] on the main thread. */
    override fun findShrimpl(onAnswer: (Boolean) -> Unit) = io.execute {
        val installed = builderAuthorities().isNotEmpty()
        main.post { onAnswer(installed) }
    }

    /** The provider's answer to [method], or null when it has none, refused or is gone. */
    private fun call(authority: String, method: String, extras: Bundle?): Bundle? = try {
        context.contentResolver.call(authority, method, null, extras)
    } catch (e: SecurityException) {
        Log.w(session.profile.appId, "Shrimpl at $authority refused $method: ${e.message}")
        null
    } catch (e: IllegalArgumentException) {
        Log.w(session.profile.appId, "Shrimpl at $authority is gone: ${e.message}")
        null
    }

    /**
     * Asks the Shrimpl that built this app for its live settings (T5.9) and hands them to [onAnswer]
     * on the main thread; without an answer nothing happens. One thread for both directions, so a
     * change sent when the panel closed is saved before the settings are read back.
     */
    override fun fetch(onAnswer: (SettingsLink.Answer) -> Unit) {
        io.execute {
            val answer = builderAuthorities().firstNotNullOfOrNull { authority ->
                call(authority, AppOptionsSync.METHOD_SETTINGS, null)?.let { bundle ->
                    val versions = listVersions(bundle)
                    liveSettings(bundle)?.let { settings -> SettingsLink.Answer(settings, copyLists = { lists.copyNewer(it, authority, versions) }) }
                }
            }
            if (answer != null) main.post { onAnswer(answer) }
        }
    }

    /**
     * The authorities of the App options providers that belong to [builder] and are still signed with
     * its certificate; none when the app names no builder.
     */
    fun builderAuthorities(builder: BuilderIdentity? = this.builder): List<String> {
        if (builder == null) return emptyList()
        val digest = builder.digest() ?: return emptyList()
        val pm = context.packageManager
        val providers = pm.queryIntentContentProviders(Intent(AppOptionsSync.ACTION), PackageManager.ResolveInfoFlags.of(0))
            .mapNotNull { it.providerInfo }
        return trustedAuthorities(providers.map { it.packageName to it.authority }, builder) {
            pm.hasSigningCertificate(it, digest, PackageManager.CERT_INPUT_SHA256)
        }
    }

    /** The settings in Shrimpl's answer, or null when it isn't complete. */
    private fun liveSettings(answer: Bundle): LiveSettings? {
        if (!answer.containsKey(AppOptionsSync.KEY_PAUSE_POWER_SAVE)) return null
        val mode = UaMode.entries.firstOrNull { it.name == answer.getString(AppOptionsSync.KEY_USER_AGENT_MODE) } ?: return null
        return LiveSettings(
            userAgentMode = mode,
            // A Shrimpl from before Stay connected doesn't send it: the app keeps its own.
            pauseWhenScreenOff = answer.getBoolean(AppOptionsSync.KEY_PAUSE_SCREEN_OFF, session.profile.pauseWhenScreenOff),
            pauseOnPowerSave = answer.getBoolean(AppOptionsSync.KEY_PAUSE_POWER_SAVE),
            adBlocking = AdBlocking.entries.firstOrNull { it.name == answer.getString(AppOptionsSync.KEY_AD_BLOCKING) } ?: AdBlocking.OFF,
            // A Shrimpl from before dark mode doesn't send it: the app follows the device.
            darkMode = DarkMode.entries.firstOrNull { it.name == answer.getString(AppOptionsSync.KEY_DARK_MODE) } ?: DarkMode.LIGHT,
            // An older Shrimpl doesn't send it either: no app banners hidden.
            hideAppBanners = answer.getBoolean(AppOptionsSync.KEY_APP_BANNERS, false),
            // An older Shrimpl doesn't keep the hidden elements: the app's own stay.
            hiddenElements = answer.getString(AppOptionsSync.KEY_HIDDEN_ELEMENTS)?.let(HiddenElements::decode) ?: session.profile.hiddenElements,
            // Left out while the edit page has no choice (or by an older Shrimpl): the app follows the device.
            pullToRefresh = if (answer.containsKey(AppOptionsSync.KEY_PULL_TO_REFRESH)) answer.getBoolean(AppOptionsSync.KEY_PULL_TO_REFRESH) else null,
            headerMode = HeaderMode.entries.firstOrNull { it.name == answer.getString(AppOptionsSync.KEY_HEADER_MODE) } ?: session.profile.headerMode,
            headerColor = answer.getString(AppOptionsSync.KEY_HEADER_COLOR) ?: session.profile.headerColor,
            // An older Shrimpl doesn't have it: the app's own stays.
            menu = answer.getString(AppOptionsSync.KEY_MENU)?.let(MenuLayout::decode) ?: session.profile.menu,
        )
    }

    /** The version of each list the answer names; a list Shrimpl has no copy of yet is 0. */
    private fun listVersions(answer: Bundle): Map<FilterList, Long> =
        FilterList.entries.associateWith { answer.getLong(AppOptionsSync.KEY_LIST_VERSION + it.id, 0L) }

    /** Stops the sender's thread once the activity is gone. */
    override fun shutdown() = io.shutdown()
}

/**
 * The authorities among [providers] (package name to authority) that [builder] serves: in its package,
 * and [signedByBuilder] for that package. A provider without an authority is skipped.
 */
internal fun trustedAuthorities(
    providers: List<Pair<String, String?>>,
    builder: BuilderIdentity,
    signedByBuilder: (String) -> Boolean,
): List<String> {
    val candidates = providers.filter { (pkg, authority) -> pkg == builder.packageName && authority != null }
    if (candidates.isEmpty() || !signedByBuilder(builder.packageName)) return emptyList()
    return candidates.mapNotNull { it.second }
}
