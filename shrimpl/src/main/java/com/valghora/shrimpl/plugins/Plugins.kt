package com.valghora.shrimpl.plugins

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.plugin.PluginApi
import com.valghora.shrimpl.plugin.PluginClient
import com.valghora.shrimpl.plugin.PluginError
import com.valghora.shrimpl.plugin.PluginException
import com.valghora.shrimpl.plugin.PluginManifest
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A plugin on the device ([manifest]) and whether Shrimpl uses it. */
data class InstalledPlugin(val manifest: PluginManifest, val state: PluginState)

/**
 * The plugins on the device (docs/SHRIMPL_SPEC.md R17.7). None is called before the user has allowed it; the allowed ones become [backends].
 * What Android says of a plugin counts each time it changes: when one is installed, updated or uninstalled.
 */
class Plugins(
    context: Context,
    private val backends: Backends,
    private val scope: CoroutineScope,
    /** Called when a plugin signs with another key than before, as every app is signed with the current key or another by that. */
    private val onNewKey: () -> Unit,
    private val connect: suspend (Context, ComponentName) -> PluginClient = { from, service -> PluginClient.connect(from, service) },
    private val find: (Context) -> List<PluginManifest> = ::pluginsOn,
    /** Whether the plugin's app has this certificate, also as one that it replaced properly. */
    private val hasCertificate: (Context, PluginManifest, String) -> Boolean = ::hasCertificateOn,
) {
    private val context = context.applicationContext
    private val allowed by lazy { AllowedPlugins(this.context) }
    private val lock = Mutex()
    private val links = mutableMapOf<String, PluginLink>()

    /** Those that make apps, as given to [backends]. */
    private var builders = emptyList<PluginBuilder>()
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
                scope.launch { refresh() }
            }
        }
        val packages = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        context.registerReceiver(changed, packages, Context.RECEIVER_NOT_EXPORTED)
        scope.launch { refresh() }
    }

    /** Returns once [backends] has the plugins that can be used: after the first look at the device, which this takes if nothing has yet. */
    suspend fun ready() {
        if (!looked) withContext(Dispatchers.IO) { lock.withLock { if (!looked) look() } }
    }

    /** Looks at what is installed, and at what each allowed plugin says about itself once it was updated. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        lock.withLock { look() }
        installed.value.filter { it.state.isUsed && allowed.of(it.manifest.packageName)?.versionName != it.manifest.versionName }.forEach { ask(it.manifest) }
    }

    /** The user allows [plugin] what it asks for. Throws [PluginException] when it doesn't answer, or an IOException, and allows nothing then. */
    suspend fun allow(plugin: PluginManifest) = withContext(Dispatchers.IO) {
        // What the user saw has to be what is there: it can have been replaced while the question was open.
        val now = find(context).firstOrNull { it.packageName == plugin.packageName }
        if (now == null || now.certificates != plugin.certificates || now.abilities != plugin.abilities) throw IOException("${plugin.packageName} has changed")
        lock.withLock {
            val before = allowed.of(plugin.packageName)
            val certificate = plugin.certificates.first()
            val sites = before?.takeIf { it.certificate == certificate }?.siteNames.orEmpty()
            allowed.save(AllowedPlugin(plugin.packageName, certificate, plugin.name, plugin.versionName, plugin.known(), before?.opener, sites))
        }
        try {
            says(plugin)
        } catch (e: PluginException) {
            lock.withLock { allowed.remove(plugin.packageName) }
            throw e
        } finally {
            lock.withLock { look() }
        }
    }

    /** The user takes back that [packageName] may work for Shrimpl: its work ends, and the names of its sites with it. */
    suspend fun disallow(packageName: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            builders.firstOrNull { it.ref.id == packageName }?.end()
            allowed.remove(packageName)
            look()
        }
    }

    /** Asks an allowed [plugin] what it can do now; without an answer the last one counts. */
    private suspend fun ask(plugin: PluginManifest) = try {
        says(plugin)
        lock.withLock { look() }
    } catch (e: PluginException) {
        Log.w(TAG, "${plugin.packageName}: ${e.message}")
    }

    private suspend fun says(plugin: PluginManifest) {
        val info = link(plugin.packageName).call { it.about() }
        allowed.update(plugin.packageName) { it.copy(name = plugin.name, versionName = plugin.versionName) }
        heard(plugin.packageName, AllowedPlugin.Opener(info))
    }

    private fun heard(packageName: String, opener: AllowedPlugin.Opener) {
        val before = allowed.of(packageName)?.opener
        if (before == opener) return
        allowed.update(packageName) { it.copy(opener = opener) }
        if (before != null && before.signer != opener.signer) onNewKey()
    }

    private fun look() {
        val found = find(context).map { plugin ->
            InstalledPlugin(plugin, PluginState.of(plugin, allowed.of(plugin.packageName)) { hasCertificate(context, plugin, it) })
        }
        _installed.value = found
        val next = found.filter { it.state.isUsed }.mapNotNull { allowed.of(it.manifest.packageName) }.filter { it.opener?.makesApps == true }
            .map { its -> builders.firstOrNull { it.ref == its.ref } ?: builder(its) }
        if (next != builders) backends.plugins = next
        builders = next
        looked = true
    }

    private fun builder(its: AllowedPlugin): PluginBuilder {
        val packageName = its.packageName
        var last = its
        return PluginBuilder(
            context, its.ref, { allowed.of(packageName)?.takeIf { it.ref == its.ref && it.opener != null }?.also { last = it } ?: last }, link(packageName),
            { allowed.siteName(packageName, it) }, { heard(packageName, it) }, shown = { screens.first { it > 0 } }, scope,
        )
    }

    @Synchronized
    private fun link(packageName: String) = links.getOrPut(packageName) {
        PluginLink {
            // Looked at anew each time: between two calls the plugin can have been replaced by another app of its name.
            val plugin = find(context).firstOrNull { it.packageName == packageName }
            val its = allowed.of(packageName)
            if (plugin == null || its == null || !hasCertificate(context, plugin, its.certificate)) throw PluginException(PluginError.GONE)
            connect(context, plugin.service)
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
