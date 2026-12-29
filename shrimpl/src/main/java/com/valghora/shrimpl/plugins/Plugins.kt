package com.valghora.shrimpl.plugins

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import com.valghora.shrimpl.backend.Away
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.plugin.Ability
import com.valghora.shrimpl.plugin.PluginApi
import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.PluginManifest
import com.valghora.shrimpl.plugin.shownName
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The plugin [packageName] isn't the one that the user was asked about any more. */
class PluginChanged(packageName: String) : IOException("$packageName has changed")

/**
 * A plugin on the device ([manifest]) and whether Shrimpl uses it. [silent]: it didn't answer when it was last asked. [stopped]: the user took
 * back what they had allowed, so nothing calls attention to it. [more]: the abilities the user
 * hasn't allowed it. [installedFrom]: the app that installed it, by its name, as far as Android tells.
 */
data class InstalledPlugin(
    val manifest: PluginManifest,
    val state: PluginState,
    val silent: Boolean = false,
    val stopped: Boolean = false,
    val more: Set<String> = emptySet(),
    val installedFrom: String? = null,
) {
    val packageName: String get() = manifest.packageName
}

/**
 * The plugins on the device (docs/SHRIMPL_SPEC.md R17.7). None is called before the user has allowed it; the allowed ones become [backends].
 * What Android says of a plugin counts each time it changes: when one is installed, updated or uninstalled.
 */
class Plugins(
    context: Context,
    private val backends: Backends,
    private val scope: CoroutineScope,
    /** Called when a plugin signs with another key than before, or something else is known of its key: every app is signed with the current key or another by that. */
    private val onNewKey: () -> Unit,
    /** The packages of the plugins that the apps in the list belong to. */
    private val inUse: () -> Set<String>,
    private val connect: suspend (Context, ComponentName) -> PluginClient = { from, service -> PluginClient.connect(from, service) },
    private val find: (Context) -> List<PluginManifest> = ::pluginsOn,
    /** Whether the plugin's app has this certificate, also as one that it replaced properly. */
    private val hasCertificate: (Context, PluginManifest, String) -> Boolean = ::hasCertificateOn,
) {
    private val context = context.applicationContext
    private val allowed by lazy { AllowedPlugins(this.context) }
    private val lock = Mutex()
    private val links = mutableMapOf<String, PluginLink>()

    /** The allowed ones that didn't answer when they were last asked. */
    private val silent = mutableSetOf<String>()

    /** Those that make apps, as given to [backends]. */
    private var builders = emptyList<PluginBuilder>()
    private var away = emptyMap<String, Away>()
    @Volatile
    private var looked = false

    private val _installed = MutableStateFlow(emptyList<InstalledPlugin>())
    val installed: StateFlow<List<InstalledPlugin>> = _installed.asStateFlow()

    /** How many of Shrimpl's screens show. */
    private val screens = MutableStateFlow(0)

    /** Looks for plugins now and whenever an app on the device changes. */
    fun start(app: Application) {
        app.registerActivityLifecycleCallbacks(Screens())
        val changed = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                // Without its data it is as new: its signing key is gone, for one.
                if (intent.action == Intent.ACTION_PACKAGE_DATA_CLEARED) {
                    scope.launch { check(intent.data?.schemeSpecificPart ?: return@launch) }
                } else {
                    scope.launch { refresh() }
                }
            }
        }
        val packages = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addAction(Intent.ACTION_PACKAGE_DATA_CLEARED)
            addDataScheme("package")
        }
        context.registerReceiver(changed, packages, Context.RECEIVER_NOT_EXPORTED)
        scope.launch { refresh() }
    }

    /** Returns once [backends] has the plugins that can be used: after the first look at the device, which this takes if nothing has yet. */
    suspend fun ready() {
        if (!looked) withContext(Dispatchers.IO) { lock.withLock { if (!looked) look() } }
    }

    /** Looks at what is installed, and at what each allowed plugin says about itself once it was updated or installed again. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock { look() }
        installed.value.filter { it.state.isUsed && allowed.of(it.packageName)?.askedAt != it.manifest.updatedAt }.forEach { ask(it.manifest) }
    }

    /** Asks the allowed plugins, or only [packageName], how they are, so that [installed] tells which of them don't answer. */
    suspend fun check(packageName: String? = null) = withContext(Dispatchers.IO) {
        installed.value.filter { it.state.isUsed && (packageName == null || it.packageName == packageName) }.map { launch { ask(it.manifest) } }.joinAll()
    }

    /** The settings of the plugin [packageName], for its page. */
    fun settings(packageName: String): PluginRows = PluginAppRows(context, link(packageName)) { check(packageName) }

    /**
     * The user allows [plugin] what it asks for. Throws [PluginException] when it doesn't answer, [PluginChanged], or an IOException when that can't
     * be written down, and allows nothing then. Leaving the page doesn't stop it.
     */
    suspend fun allow(plugin: PluginManifest) = withContext(Dispatchers.IO + NonCancellable) {
        // What the user saw has to be what is there: it can have been replaced while the question was open.
        val now = find(context).firstOrNull { it.packageName == plugin.packageName }
        if (now == null || now.certificates != plugin.certificates || now.abilities != plugin.abilities) throw PluginChanged(plugin.packageName)
        var before: AllowedPlugin? = null
        lock.withLock {
            before = allowed.known().firstOrNull { it.packageName == plugin.packageName }
            val certificate = plugin.certificates.first()
            val sites = before?.takeIf { it.certificate == certificate }?.siteNames.orEmpty()
            allowed.save(AllowedPlugin(plugin.packageName, certificate, plugin.name, askedAt = null, plugin.known(), before?.maker, before?.takeIf { it.certificate == certificate }?.provenSigner, sites))
        }
        try {
            says(plugin)
            lock.withLock { silent -= plugin.packageName }
        } catch (e: PluginException) {
            lock.withLock { allowed.restore(plugin.packageName, before) }
            throw e
        } finally {
            lock.withLock { look() }
        }
    }

    /** The user takes back that [packageName] may work for Shrimpl: its work ends, and the names of its sites with it. Throws an IOException, with nothing changed. */
    suspend fun disallow(packageName: String) = withContext(Dispatchers.IO + NonCancellable) {
        lock.withLock {
            allowed.stop(packageName)
            builders.firstOrNull { it.ref.id == packageName }?.end()
            look()
        }
    }

    /**
     * An app that a restore added needs the plugin [ref], which this device may never have had: remembers it by [name], so that its apps say what
     * they wait for (R11.12). It is forgotten once no app needs it, as Shrimpl starts.
     */
    suspend fun needed(ref: BackendRef, name: String) = withContext(Dispatchers.IO) {
        val packageName = ref.plugin ?: return@withContext
        lock.withLock {
            if (allowed.known().any { it.packageName == packageName }) return@withLock
            allowed.restore(packageName, AllowedPlugin(packageName, ref.certificate.orEmpty(), name, askedAt = null, abilities = emptySet(), left = true))
            look()
        }
    }

    /** Asks an allowed [plugin] what it can do now; without an answer the last one counts. */
    private suspend fun ask(plugin: PluginManifest) {
        val answers = try {
            says(plugin)
            true
        } catch (e: PluginException) {
            Log.w(TAG, "${plugin.packageName}: ${e.message}")
            false
        }
        lock.withLock {
            if (answers) silent -= plugin.packageName else silent += plugin.packageName
            look()
        }
    }

    private suspend fun says(plugin: PluginManifest) {
        val maker = link(plugin.packageName).call { it.about() }.maker
        if (plugin.has(Ability.MAKE_APPS) && maker == null) throw PluginException(PluginError.FAILED, "It names ${Ability.MAKE_APPS.key} and says nothing about that.")
        allowed.update(plugin.packageName) { it.copy(name = plugin.name, askedAt = plugin.updatedAt) }
        maker?.let { heard(plugin.packageName, AllowedPlugin.Maker(it)) }
    }

    private fun heard(packageName: String, said: AllowedPlugin.Maker) {
        val before = allowed.of(packageName)?.maker
        val maker = if (said.keyUnreadable) said.copy(signer = before?.signer) else said
        if (before == maker) return
        allowed.update(packageName) { it.copy(maker = maker) }
        if (before != null && (before.signer != maker.signer || before.keyUnreadable != maker.keyUnreadable)) onNewKey()
    }

    /** An app of [packageName]'s has the certificate [signer] that it named, so its word on other apps with it counts too. */
    private fun proved(packageName: String, signer: String) {
        if (allowed.of(packageName)?.provenSigner == signer) return
        allowed.update(packageName) { it.copy(provenSigner = signer) }
        onNewKey()
    }

    /** Finds out what is on the device and can be used. The work of a plugin that can't be any more ends, with the apps that still wait. */
    private suspend fun look() {
        val found = find(context).map { plugin ->
            val its = allowed.of(plugin.packageName)
            val included = plugin.packageName in backends.replaced
            val state = if (included) PluginState.INCLUDED else PluginState.of(plugin, its) { hasCertificate(context, plugin, it) }
            InstalledPlugin(
                plugin, state, silent = state.isUsed && plugin.packageName in silent, stopped = allowed.isStopped(plugin.packageName),
                more = if (state == PluginState.OTHER_KEY) plugin.known() else plugin.known() - its?.abilities.orEmpty(), installedFrom = installerOf(plugin.packageName),
            )
        }
        // Only as Shrimpl starts: a restore remembers a plugin before it lists the plugin's apps.
        if (!looked) allowed.forgetLeft(inUse())
        allowed.forgetStopped(found.mapTo(mutableSetOf()) { it.packageName })
        _installed.value = found
        val next = found.filter { it.state.isUsed }.mapNotNull { allowed.of(it.packageName) }.filter { it.maker != null && Ability.MAKE_APPS.key in it.abilities }
            .map { its -> builders.firstOrNull { it.ref == its.ref } ?: builder(its) }
        val away = away(found)
        val dropped = builders - next.toSet()
        if (next != builders || away != this.away) backends.plug(next, away)
        builders = next
        this.away = away
        looked = true
        dropped.forEach { it.end(away[it.ref.id]?.sentence) }
    }

    /** The plugins that the user has allowed at some time and that can't be used now, by package name (R17.10). */
    private fun away(found: List<InstalledPlugin>): Map<String, Away> = allowed.known().mapNotNull { its ->
        val here = found.firstOrNull { it.packageName == its.packageName }
        val why = when {
            here == null -> Away.Why.GONE
            here.state.isUsed || here.state == PluginState.INCLUDED -> return@mapNotNull null
            here.state == PluginState.TOO_NEW -> Away.Why.TOO_NEW
            here.stopped -> Away.Why.STOPPED
            else -> Away.Why.NOT_ALLOWED
        }
        its.packageName to Away(its.packageName, here?.manifest?.name ?: its.name, why, keyCopied = its.maker?.keyCopied == true)
    }.toMap()

    /**
     * The name of the app that installed [packageName], or its package name where this Shrimpl can't see that app. Any app can call itself what it
     * likes, so one that didn't come with the device has its package behind its name.
     */
    private fun installerOf(packageName: String): String? = try {
        val source = context.packageManager.getInstallSourceInfo(packageName)
        val installer = source.installingPackageName ?: source.initiatingPackageName
        try {
            installer?.let { its ->
                val app = context.packageManager.getApplicationInfo(its, 0)
                val name = shownName(context.packageManager.getApplicationLabel(app).toString(), its)
                if (name == its || app.flags and ApplicationInfo.FLAG_SYSTEM != 0) name else "$name ($its)"
            }
        } catch (_: PackageManager.NameNotFoundException) {
            installer
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    private fun builder(its: AllowedPlugin): PluginBuilder {
        val packageName = its.packageName
        var last = its
        return PluginBuilder(
            context, its.ref, { allowed.of(packageName)?.takeIf { it.ref == its.ref && it.maker != null }?.also { last = it } ?: last }, link(packageName),
            { allowed.siteName(packageName, it) }, { heard(packageName, it) }, { proved(packageName, it) }, shown = { screens.first { it > 0 } }, scope,
        )
    }

    @Synchronized
    private fun link(packageName: String) = links.getOrPut(packageName) {
        PluginLink {
            val client = connect(context, thatIsAllowed(packageName).service)
            // Once more, as it can have been replaced since. From here on that would end the connection.
            try {
                thatIsAllowed(packageName)
            } catch (e: PluginException) {
                client.close()
                throw e
            }
            client
        }
    }

    /** The plugin [packageName] as it is installed now; throws unless the user has allowed this one, not another app of its name, and all that it asks for. */
    private fun thatIsAllowed(packageName: String): PluginManifest {
        val plugin = find(context).firstOrNull { it.packageName == packageName } ?: throw PluginException(PluginError.GONE)
        return when (PluginState.of(plugin, allowed.of(packageName)) { hasCertificate(context, plugin, it) }) {
            PluginState.ALLOWED -> plugin
            PluginState.TOO_NEW -> throw PluginException(PluginError.TOO_NEW)
            else -> throw PluginException(PluginError.NOT_ALLOWED)
        }
    }

    private inner class Screens : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) = screens.update { it + 1 }

        override fun onActivityStopped(activity: Activity) = screens.update { it - 1 }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private companion object {
        const val TAG = "Plugins"

        fun hasCertificateOn(context: Context, plugin: PluginManifest, certificate: String) =
            certificate in plugin.certificates || context.packageManager.hasSigningCertificate(plugin.packageName, certificate.hexToByteArray(), PackageManager.CERT_INPUT_SHA256)

        fun pluginsOn(context: Context): List<PluginManifest> =
            context.packageManager.queryIntentServices(Intent(PluginApi.ACTION), PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
                .mapNotNull { PluginManifest.read(context, it.serviceInfo) }.distinctBy { it.packageName }.sortedBy { it.name.lowercase() }
    }
}
