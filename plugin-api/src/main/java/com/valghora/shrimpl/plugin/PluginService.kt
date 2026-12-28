package com.valghora.shrimpl.plugin

import android.app.Service
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONArray

/**
 * The service Shrimpl talks to, for a plugin app to extend, and all there is between the two (docs/SHRIMPL_SPEC.md R17.1). An author says what the plugin can do with
 * [siteOpener] and [settings], and lists it in the XML that [PluginApi.META_DATA] names ([PluginManifest]). Who calls, sizes,
 * versions, and keeping what became of the work until Shrimpl has heard of it are taken care of here.
 */
abstract class PluginService : Service() {
    /** For a plugin with [Ability.OPEN_SITES]. The same object each time. */
    open val siteOpener: SiteOpener? get() = null

    /** What the plugin's page in Shrimpl has; null for none. */
    open val settings: PluginSettings? get() = null

    /** The Shrimpls that can use this plugin. A plugin that can be debugged also answers debug builds of Shrimpl, whoever signed them. */
    open val callers: List<Caller> get() = Caller.SHRIMPL

    private val binder = object : IShrimplPlugin.Stub() {
        // Every answer goes back as a Bundle: an exception would reach Shrimpl as one of a few of Android's own, without its reason.
        override fun call(method: String?, args: Bundle?): Bundle = try {
            // Read before anything clears it, and never from what the caller says of itself.
            val caller = Callers(packageName, packageManager, callers, applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0).check(Binder.getCallingUid())
            val identity = Binder.clearCallingIdentity()
            try {
                answer(method.orEmpty(), Message.of(args), caller).bundle()
            } finally {
                Binder.restoreCallingIdentity(identity)
            }
        } catch (e: PluginException) {
            Message.failure(e.logged())
        } catch (e: CancellationException) {
            Message.failure(PluginException(PluginError.FAILED, e.message, e).logged())
        } catch (e: Exception) {
            Message.failure(PluginException(PluginError.FAILED, "${e.javaClass.simpleName}: ${e.message}", e).logged())
        }
    }

    final override fun onBind(intent: Intent?): IBinder = binder

    private fun answer(method: String, message: Message, caller: String): Message = when (method) {
        ABOUT -> Message(runBlocking { opener().info() }.json())
        PREPARE -> Message(runBlocking { opener().prepare() }.json())
        START -> message.file.use { file ->
            val (id, sites) = readWork(ParcelFileDescriptor.AutoCloseInputStream(file ?: throw PluginException(PluginError.BAD_REQUEST, "No work was sent.")))
            jobs().start(id, sites, caller, opener())
            Message()
        }
        PROGRESS -> jobs().progress(caller, message.json.getString("id"))
        CANCEL -> Message().also { jobs().cancel(caller, message.json.getString("id")) }
        UNFINISHED -> Message(json("ids" to JSONArray(jobs().unfinished(caller))))
        ACKNOWLEDGE -> Message().also { jobs().acknowledge(caller, message.json.getString("id")) }
        OPEN -> Message(intents = listOfNotNull(runBlocking { opener().open(message.json.getString("id")) }).associateBy { OPEN })
        SETTINGS -> settingsMessage(runBlocking { settings?.list().orEmpty() })
        SET -> change { it.set(message.json.getString("key"), message.json.getString("value")) }
        PRESS -> change { it.press(message.json.getString("key")) }
        SAVE -> file(message) { settings, key, file -> ParcelFileDescriptor.AutoCloseOutputStream(file).use { settings.save(key, it, message.password) } }
        READ -> file(message) { settings, key, file -> ParcelFileDescriptor.AutoCloseInputStream(file).use { settings.open(key, it, message.password) } }
        else -> throw PluginException(PluginError.UNKNOWN_CALL, method)
    }

    private fun opener() = siteOpener ?: throw PluginException(PluginError.UNKNOWN_CALL, "This plugin opens no sites.")

    private fun jobs() = Jobs.of(this)

    private fun change(work: suspend (PluginSettings) -> SettingResult): Message {
        val settings = settings ?: throw PluginException(PluginError.UNKNOWN_CALL, "This plugin has no settings.")
        return Message(runBlocking { work(settings) }.json())
    }

    private fun file(message: Message, work: suspend (PluginSettings, String, ParcelFileDescriptor) -> SettingResult): Message = try {
        val file = message.file ?: throw PluginException(PluginError.BAD_REQUEST, "No file was sent.")
        change { work(it, message.json.getString("key"), file) }
    } finally {
        message.password?.fill(' ')
    }

    /** For a test in the plugin's own process: its connection, for [PluginClient]. */
    fun connection(): IBinder = binder
}

/** A Shrimpl that may use a plugin: its package and the SHA-256 of its certificate, in lower-case hexadecimal digits. */
data class Caller(val packageName: String, val certificate: String) {
    companion object {
        /** The published ones; the certificate is the one docs/fdroid/README.md names. */
        val SHRIMPL = listOf(Caller("com.valghora.shrimpl", "56737529a5fbc77239cbe9ae2e4d35055af9224a57b09e266dec331d402873dd"))

        internal val DEBUG = listOf("com.valghora.shrimpl.debug", "com.valghora.shrimpl.play.debug")
    }
}

/** Checks who calls a plugin (docs/SHRIMPL_SPEC.md R17.5): any other app could otherwise use it, to make and install apps under Shrimpl's name. */
internal class Callers(
    /** The plugin's own package. */
    private val own: String,
    private val packages: PackageManager,
    private val known: List<Caller>,
    /** The plugin is a build its author tries out, with a Shrimpl that has the key of whoever built it. */
    private val debug: Boolean,
    /** As Android checks an update, so a key that was replaced properly still counts. */
    private val isSigned: (packageName: String, certificate: ByteArray) -> Boolean = { name, it -> packages.hasSigningCertificate(name, it, PackageManager.CERT_INPUT_SHA256) },
) {
    /** The package of [uid], which is one of the [known] Shrimpls, or the plugin itself, as in its tests; throws for any other. */
    fun check(uid: Int): String {
        if (uid == Process.myUid()) return own
        val names = packages.getPackagesForUid(uid).orEmpty()
        // A shared user ID could hold a package that isn't Shrimpl's beside one that is.
        val name = names.singleOrNull()
        if (name == null || !(debug && name in Caller.DEBUG) && known.none { it.packageName == name && isSigned(name, it.certificate.hexToByteArray()) }) {
            throw PluginException(PluginError.CALLER, names.joinToString())
        }
        return name
    }
}
