package com.valghora.shrimpl.plugins

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.valghora.shrimpl.core.records.BackendRef
import com.valghora.shrimpl.plugin.Ability
import com.valghora.shrimpl.plugin.MakerInfo
import com.valghora.shrimpl.plugin.PluginManifest
import com.valghora.shrimpl.plugin.SiteSetting
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What the user has allowed (docs/SHRIMPL_SPEC.md R17.7): the plugin [packageName] with the certificate it had then, for the [abilities] it
 * asked for then. [maker] is what it last said about making apps, so that Shrimpl's pages needn't wait for it. [provenSigner] is the
 * certificate that an app it made had on the device, where that is the one it named. [siteNames] by app ID. One that is
 * [stopped] was taken back, and is only remembered so that nothing asks the user for it again. One that was uninstalled after that ([left]), or that
 * apps from a backup need ([Plugins.needed]), is remembered for its name, which its apps show.
 */
@Serializable
data class AllowedPlugin(
    val packageName: String,
    val certificate: String,
    val name: String,
    /**
     * [PluginManifest.updatedAt] when it last answered what it can do: a later one is an update, or the app installed again without what it knew.
     * Null until its first answer since the user allowed it, so that it is asked again if Shrimpl's process ends before that.
     */
    val askedAt: Long?,
    val abilities: Set<String>,
    val maker: Maker? = null,
    val provenSigner: String? = null,
    val siteNames: Map<String, String> = emptyMap(),
    val stopped: Boolean = false,
    val left: Boolean = false,
) {
    val ref get() = BackendRef(BackendRef.PLUGIN, packageName, packageName, certificate)

    /** [MakerInfo], to be kept. While the key can't be read, [signer] is the last one it had. */
    @Serializable
    data class Maker(
        val settings: Set<String>,
        val version: Int,
        val signer: String?,
        val keyCopied: Boolean,
        val keyUnreadable: Boolean,
        val localNetwork: Boolean,
        val asks: Boolean,
    ) {
        constructor(info: MakerInfo) :
            this(info.settings.mapTo(mutableSetOf(), SiteSetting::key), info.version, info.signer, info.keyCopied, info.keyUnreadable, info.localNetwork, info.asks)
    }
}

/** Whether Shrimpl uses a plugin that is installed, and what the user can do about it (docs/SHRIMPL_SPEC.md R17.7). */
enum class PluginState {
    /** The user hasn't allowed it. */
    NEW,
    ALLOWED,

    /** It was allowed, and now wants to do more; until the user allows that too, it does nothing. */
    ASKS_FOR_MORE,

    /** What is installed now isn't what the user allowed: another app has its name. */
    OTHER_KEY,

    /** It needs something that this Shrimpl doesn't know. */
    TOO_NEW,

    /** This Shrimpl does the same itself (R17.11). */
    INCLUDED,
    ;

    /** Whether Shrimpl calls it. */
    val isUsed: Boolean get() = this == ALLOWED

    /** Whether it waits for the user's answer. */
    val asks: Boolean get() = this == NEW || this == ASKS_FOR_MORE || this == OTHER_KEY

    companion object {
        /** That of the installed [plugin], given what the user [allowed] of its name; [isSigned] as Android checks an update, with a key that was replaced properly. */
        fun of(plugin: PluginManifest, allowed: AllowedPlugin?, isSigned: (certificate: String) -> Boolean): PluginState = when {
            allowed != null && !isSigned(allowed.certificate) -> OTHER_KEY
            plugin.isTooNew -> TOO_NEW
            allowed == null -> NEW
            plugin.known().all { it in allowed.abilities } -> ALLOWED
            else -> ASKS_FOR_MORE
        }
    }
}

/** The abilities the plugin has that this Shrimpl knows. */
internal fun PluginManifest.known(): Set<String> = Ability.entries.filter(::has).mapTo(mutableSetOf()) { it.key }

/** The plugins the user has allowed, in a file. Off the main thread. */
internal class AllowedPlugins(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "plugins.json"))
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(AllowedPlugin.serializer())
    private var plugins: List<AllowedPlugin>? = null

    @Synchronized
    private fun all(): List<AllowedPlugin> = plugins ?: read().also { plugins = it }

    /** What the user allowed of [packageName], or null. */
    fun of(packageName: String) = all().firstOrNull { it.packageName == packageName && !it.stopped && !it.left }

    /** All that Shrimpl remembers, those [AllowedPlugin.stopped] and [AllowedPlugin.left] too. */
    fun known(): List<AllowedPlugin> = all()

    /** Whether the user took back what they had allowed [packageName]. */
    fun isStopped(packageName: String) = all().any { it.packageName == packageName && it.stopped }

    /** Puts [plugin] in the place of the one with its name. Throws an IOException, with nothing changed. */
    @Synchronized
    fun save(plugin: AllowedPlugin) = write(having(plugin))

    private fun having(plugin: AllowedPlugin) = all().filter { it.packageName != plugin.packageName } + plugin

    /** Changes the plugin [packageName], if it is allowed, as [keep] does. */
    @Synchronized
    fun update(packageName: String, change: (AllowedPlugin) -> AllowedPlugin) {
        val now = of(packageName) ?: return
        val next = change(now)
        if (next != now) keep(having(next))
    }

    /** Puts [before] back as what is known of [packageName], or nothing, as [keep] does. */
    @Synchronized
    fun restore(packageName: String, before: AllowedPlugin?) = keep(before?.let(::having) ?: all().filter { it.packageName != packageName })

    /**
     * Takes back what the user allowed [packageName], with the names its sites had, so that what it kept says nothing any more (R17.3), and
     * remembers that. Throws an IOException, with nothing changed.
     */
    @Synchronized
    fun stop(packageName: String) {
        val plugin = of(packageName) ?: return
        save(plugin.copy(abilities = emptySet(), provenSigner = null, siteNames = emptyMap(), stopped = true))
    }

    /** The plugins that were stopped and aren't [there] any more can ask the user again once they are. */
    @Synchronized
    fun forgetStopped(there: Set<String>) {
        if (all().none { it.stopped && it.packageName !in there }) return
        keep(all().map { if (it.stopped && it.packageName !in there) it.copy(stopped = false, left = true) else it })
    }

    /** Forgets the plugins that aren't allowed any more, or never were, but for those that are [needed]. */
    @Synchronized
    fun forgetLeft(needed: Set<String>) {
        if (all().any { it.left && it.packageName !in needed }) keep(all().filter { !it.left || it.packageName in needed })
    }

    /** The name of the site [appId] for the plugin [packageName], a new one the first time. */
    @Synchronized
    fun siteName(packageName: String, appId: String): String {
        val plugin = of(packageName)
        return plugin?.siteNames?.get(appId) ?: UUID.randomUUID().toString().also { name ->
            if (plugin != null) keep(having(plugin.copy(siteNames = plugin.siteNames + (appId to name))))
        }
    }

    private fun read(): List<AllowedPlugin> = try {
        json.decodeFromString(serializer, file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        emptyList()
    } catch (e: SerializationException) {
        // The user allows them again, which is the safe side.
        Log.w(TAG, "Can't read the allowed plugins: ${e.message}")
        emptyList()
    } catch (e: IOException) {
        Log.w(TAG, "Can't read the allowed plugins: ${e.message}")
        emptyList()
    }

    /** What nobody waits for: with full storage it counts until Shrimpl's process ends, and the next one finds out again. */
    private fun keep(next: List<AllowedPlugin>) {
        try {
            write(next)
        } catch (e: IOException) {
            Log.w(TAG, "Can't write the allowed plugins: ${e.message}")
            plugins = next
        }
    }

    private fun write(next: List<AllowedPlugin>) {
        val out = file.startWrite()
        try {
            out.write(json.encodeToString(serializer, next).toByteArray())
            file.finishWrite(out)
        } catch (e: IOException) {
            file.failWrite(out)
            throw e
        }
        plugins = next
    }

    private companion object {
        const val TAG = "Plugins"
    }
}
