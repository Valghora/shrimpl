package com.valghora.shrimpl

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.work.Configuration
import com.valghora.shrimpl.backend.Backends
import com.valghora.shrimpl.backend.DirectApps
import com.valghora.shrimpl.backend.InstallMethods
import com.valghora.shrimpl.backend.SigningKeyCheck
import com.valghora.shrimpl.backend.SiteWindowBackend
import com.valghora.shrimpl.build.WorkLog
import com.valghora.shrimpl.core.apk.WebAppApk
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.core.records.WebAppRecord
import com.valghora.shrimpl.core.update.UpdateFrequency
import com.valghora.shrimpl.data.AppScreens
import com.valghora.shrimpl.data.AppSettings
import com.valghora.shrimpl.data.LauncherIcons
import com.valghora.shrimpl.data.FilterListSchedule
import com.valghora.shrimpl.data.FilterListStore
import com.valghora.shrimpl.data.InstalledApp
import com.valghora.shrimpl.data.InstalledApps
import com.valghora.shrimpl.core.records.DiscardedChanges
import com.valghora.shrimpl.data.WebAppRecovery
import com.valghora.shrimpl.data.WebAppStore
import com.valghora.shrimpl.data.ChangelogNotes
import com.valghora.shrimpl.discovery.SiteDiscovery
import com.valghora.shrimpl.plugins.IncludedPlugin
import com.valghora.shrimpl.plugins.Plugins
import com.valghora.shrimpl.sites.SiteWindows
import com.valghora.shrimpl.sites.SitesProcess
import com.valghora.shrimpl.sites.WindowsWatch
import com.valghora.shrimpl.store.Store
import com.valghora.shrimpl.update.SelfUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Shrimpl's long-lived objects, created once with the application. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Which build of [packageName] is installed, or null; off the main thread. */
    fun installedBuild(packageName: String) = InstalledApps.build(appContext, packageName)

    /** Whether [packageName] is installed now; a binder call, so not on the main thread. */
    fun isInstalled(packageName: String) = InstalledApps.isInstalled(appContext, packageName)

    /**
     * The app IDs that no new app may take (R11.2) besides those in the list: of the web apps that are installed all the
     * same, and of new apps whose builds the user hasn't closed.
     */
    suspend fun otherIds(): Set<String> =
        withContext(Dispatchers.IO) { InstalledApps.webApps(appContext).mapNotNullTo(mutableSetOf(), WebAppApk::appIdOf) } + work.newIds()

    /** The installed app [packageName], reusing [previous] while it is unchanged; off the main thread. */
    fun installedApp(packageName: String, previous: InstalledApp? = null) = InstalledApps.find(appContext, packageName, previous)

    /**
     * Whether another Shrimpl built [app], the installed one of [record], so that it is that one's until it is migrated (R11.14). Not where
     * this Shrimpl can't build it.
     */
    fun isOtherShrimpls(record: WebAppRecord, app: InstalledApp?) = app?.otherShrimpl != null && backends.of(record) in backends.all

    /** The same, asking Android: off the main thread. */
    fun isOtherShrimpls(record: WebAppRecord) = InstalledApps.isOtherShrimpls(appContext, record.packageName) && backends.of(record) in backends.all

    val settings = AppSettings(context)
    val launcherIcons = LauncherIcons(context)
    val store = WebAppStore(context)
    private val parts = Store.parts(context, settings, hasApps = { store.records.value.any { it.backend == BackendRef.APK_BUILDER } }, onNewKey = ::keyWasReplaced)
    val installMethods: InstallMethods = parts.installMethods
    private val siteWindows = SiteWindows(context)
    val windowsWatch = WindowsWatch(context, store, siteWindows, scope)
    val siteWindowBackend = SiteWindowBackend(context, siteWindows, Store.sitePermissions, scope)
    val backends = Backends(listOfNotNull(parts.builder, siteWindowBackend), { it.getString(R.string.app_unknown) }, parts.replaced) { why ->
        why?.invoke(appContext.resources) ?: appContext.getString(R.string.backend_missing)
    }
    val plugins = Plugins(appContext, backends, scope, onNewKey = ::keyWasReplaced, inUse = { store.records.value.mapNotNullTo(mutableSetOf()) { it.backend.plugin } })

    /** The plugins that are part of this Shrimpl (R17.9). */
    val includedPlugins: List<IncludedPlugin> = parts.included

    /** The name of the plugin [ref], also of one that is part of Shrimpl, or null for what isn't a plugin or isn't known any more. */
    fun pluginName(ref: BackendRef): String? {
        val name = ref.packageName ?: return includedPlugins.firstOrNull { it.id == ref.id }?.name?.invoke(appContext.resources)
        return plugins.installed.value.firstOrNull { it.packageName == name }?.manifest?.name ?: backends.away[name]?.name
    }
    val directApps = DirectApps(store, backends, scope, WebAppStore(context, "becoming"), ::isInstalled)
    val work = WorkLog(appContext, store, backends, scope, onNewApp = { if (backends.of(it).key?.isCopied == false) settings.askForBackup() })
    val discovery = SiteDiscovery(context, Store.brands, Store.searchesLocalNetwork)
    val recovery = WebAppRecovery(context, store, settings, work::newIds, backends)

    /**
     * The fingerprint of the key that the backend [of] signs with; null when it has none yet or can't read it (R5.1). Slow
     * the first time: call off the main thread.
     */
    fun keyFingerprint(of: BackendRef): String? {
        // A web app can start Shrimpl's process with its question.
        if (!backends.has(of)) runBlocking { plugins.ready() }
        return (backends.of(of).key?.check() as? SigningKeyCheck.Read)?.fingerprint
    }

    private val _keyReplaced = MutableStateFlow(0)

    /** Changes when a backend's key was replaced (R5.2), as every app is signed with the current key or another by that. */
    val keyReplaced: StateFlow<Int> = _keyReplaced.asStateFlow()

    fun keyWasReplaced() = _keyReplaced.update { it + 1 }

    /** Shrimpl's own updates (R14); null in a store's build that updates Shrimpl (R12.8), and where F-Droid does (R14.10). */
    val updates: SelfUpdates? = parts.updates
    val filterLists = FilterListStore(context)
    val appScreens = AppScreens()

    /** Changes to bring back with Undo (R2.3), until the edit page of their app has taken them. */
    val broughtBack = MutableStateFlow<DiscardedChanges?>(null)
    val changelogNotes = ChangelogNotes(context, settings, BuildConfig.VERSION_CODE)

    /**
     * Whether this device is a PC or has a screen at least 600 dp across: the template's rule for the
     * desktop layout (T6.12), which picks a new app's Site layout (R3.3).
     */
    val largeOrPc: Boolean
        get() = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_PC) ||
            appContext.resources.configuration.smallestScreenWidthDp >= 600

    /**
     * Lists the apps whose install outlived Shrimpl's last process, or its wait for Android's answer (R11.13): now, and
     * whenever Android has installed a web app. It tells a process in the background once that is used again. An app that was uninstalled to
     * become a web app in a window becomes one in the same way (R2.3).
     */
    fun recoverWork() {
        val installed = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (WebAppApk.appIdOf(intent.data?.schemeSpecificPart.orEmpty()) == null) return
                scope.launch { if (intent.action == Intent.ACTION_PACKAGE_ADDED) work.recover() else directApps.finishReplacing() }
            }
        }
        val added = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        appContext.registerReceiver(installed, added, Context.RECEIVER_NOT_EXPORTED)
        scope.launch {
            // The work, and the app that is to be replaced, can be a plugin's.
            plugins.ready()
            launch { work.recover() }
            directApps.finishReplacing()
            // A plugin that comes, or a key that is imported, can be the one that some apps in the list wait for.
            merge(backends.changes, keyReplaced).collect { recovery.adopt() }
        }
    }

    /**
     * Keeps the list downloads in step with the records (R15.2). A list some app starts using is fetched
     * at once; the daily job runs while any app blocks ads, and stops when none does.
     */
    fun watchFilterLists() {
        scope.launch {
            store.records.map(FilterListStore::needed).distinctUntilChanged().collect { needed ->
                val missing = needed.any { filterLists.file(it) == null }
                FilterListSchedule.apply(appContext, needed, missing)
            }
        }
    }

    /** Schedules, or cancels, the background update check from the settings (R14.2), in a build with its own updates (R12.8, R14.10). */
    fun scheduleUpdateChecks() {
        updates?.schedule(settings.updateFrequency.value)
    }

    /**
     * Has update checks count pre-releases, or not (R14.8). What the last check found may not hold any more, so it is
     * forgotten, and looked up again at once where Shrimpl checks by itself.
     */
    fun setPreReleases(enabled: Boolean) {
        if (enabled == settings.preReleases.value) return
        settings.setPreReleases(enabled)
        updates?.forget()
        if (settings.updateFrequency.value != UpdateFrequency.DISABLED) updates?.checkAgain()
    }
}

/**
 * Shrimpl's application; it creates the [AppContainer] every screen uses. It also configures
 * WorkManager, which then starts on first use (for the update check, R14.2) instead of at launch.
 */
class ShrimplApp : Application(), Configuration.Provider {
    override val workManagerConfiguration: Configuration get() = Configuration.Builder().build()

    /**
     * Created on first use, not in [onCreate]: Android starts [com.valghora.shrimpl.data.AppOptionsProvider]
     * before [onCreate], and a web app's call can reach it on a binder thread in between.
     */
    val container: AppContainer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { AppContainer(this) }

    /** The site windows (R16.3), in the process that shows them and nowhere else. */
    val sites: SitesProcess by lazy { SitesProcess(this) }

    override fun onCreate() {
        super.onCreate()
        // Android creates the application in each of the app's processes; Shrimpl's own work is the main one's alone (R4.7).
        if (getProcessName() == packageName + SitesProcess.NAME) sites.start()
        if (getProcessName() != packageName) return
        container.recoverWork()
        container.windowsWatch.start(this)
        container.plugins.start(this)
        container.scheduleUpdateChecks()
        container.watchFilterLists()
    }
}

/** The container from any context in this app. */
val Context.container: AppContainer get() = (applicationContext as ShrimplApp).container
