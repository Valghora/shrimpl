package com.valghora.shrimpl.plugin

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** How a piece of work goes: each site, what Android asks for which site now, and whether all of it is [over]. */
class WorkProgress(val sites: List<SiteProgress>, val questions: Map<String, PendingIntent>, val over: Boolean)

/**
 * Shrimpl's side of the connection to a plugin (docs/SHRIMPL_SPEC.md R17.4). Everything it returns came from another app: its texts are cut to size,
 * and it throws only [PluginException]. The plugin's process is kept from being frozen while this is open, so it is closed once
 * nothing runs. Tests of a plugin make one from [PluginService.connection].
 */
class PluginClient private constructor(private val plugin: IShrimplPlugin, private val limit: Duration, private val onClose: () -> Unit) : Closeable {
    constructor(connection: IBinder, limit: Duration = CALL_LIMIT) : this(IShrimplPlugin.Stub.asInterface(connection), limit, {})

    override fun close() = onClose()

    suspend fun about(): OpenerInfo = call(ABOUT).let { reading { openerInfo(it.json) } }

    /** [about], once the plugin has all it needs for work, such as its key. */
    suspend fun prepare(): OpenerInfo = call(PREPARE, within = START_LIMIT).let { reading { openerInfo(it.json) } }

    /** Hands [sites] to the plugin as the work [id]; asking twice with the same id starts it once. */
    suspend fun start(id: String, sites: List<Site>) {
        if (sites.size > PluginApi.MAX_SITES) throw PluginException(PluginError.TOO_LARGE)
        // In a file: a list of apps with their icons is larger than one call can carry. It has no name any more once it is open.
        val work = withContext(Dispatchers.IO) {
            val file = File.createTempFile("plugin-work", null)
            try {
                file.outputStream().use { writeWork(id, sites, it) }
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } catch (e: IOException) {
                throw PluginException(PluginError.FAILED, e.message, e).logged()
            } finally {
                file.delete()
            }
        }
        work.use { call(START, Message(file = it), START_LIMIT) }
    }

    suspend fun progress(id: String): WorkProgress = call(PROGRESS, id(id)).let { answer ->
        reading { WorkProgress(answer.json.getJSONArray("sites").objects().map(::siteProgress), answer.intents, answer.json.optBoolean("over")) }
    }

    suspend fun cancel(id: String) {
        call(CANCEL, id(id))
    }

    /** The work it does or has a result of that nobody [acknowledge]d. */
    suspend fun unfinished(): List<String> = call(UNFINISHED).let { it.json.optJSONArray("ids")?.texts().orEmpty() }

    suspend fun acknowledge(id: String) {
        call(ACKNOWLEDGE, id(id))
    }

    /** What opens the site [id] in the plugin, or null when it isn't there. */
    suspend fun open(id: String): PendingIntent? = call(OPEN, id(id)).intents[OPEN]

    suspend fun settings(): List<PluginSetting> = settings(call(SETTINGS))

    /** Changes the setting [key]. */
    suspend fun set(key: String, value: String): SettingResult = settingResult(call(SET, Message(json("key" to key, "value" to value)), FILE_LIMIT))

    suspend fun press(key: String): SettingResult = settingResult(call(PRESS, Message(json("key" to key)), FILE_LIMIT))

    /** Has the plugin write the file of [key] to [file], which stays open. */
    suspend fun save(key: String, file: ParcelFileDescriptor, password: CharArray?): SettingResult =
        settingResult(call(SAVE, Message(json("key" to key), file, password), FILE_LIMIT))

    /** Has the plugin read the file of [key] from [file], which stays open. */
    suspend fun read(key: String, file: ParcelFileDescriptor, password: CharArray?): SettingResult =
        settingResult(call(READ, Message(json("key" to key), file, password), FILE_LIMIT))

    private fun id(id: String) = Message(json("id" to id))

    /** One call. It can't be interrupted, so when the plugin doesn't answer within [within], it is left waiting on a thread of its own. */
    private suspend fun call(method: String, message: Message = Message(JSONObject()), within: Duration = limit): Message {
        val answer = calls.async {
            try {
                Message.of(plugin.call(method, message.bundle()))
            } catch (e: DeadObjectException) {
                throw PluginException(PluginError.GONE, cause = e)
            } catch (e: RemoteException) {
                throw PluginException(PluginError.FAILED, e.message, e)
            } catch (e: RuntimeException) {
                // Android passes on some of what the other side throws, such as an IllegalStateException.
                throw PluginException(PluginError.FAILED, e.message, e)
            }
        }
        return try {
            withTimeout(within) { answer.await() }
        } catch (e: TimeoutCancellationException) {
            throw PluginException(PluginError.NO_ANSWER, "$method took longer than $within.", e).logged()
        } catch (e: PluginException) {
            throw e.logged()
        }
    }

    companion object {
        private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val CALL_LIMIT = 10.seconds
        private val START_LIMIT = 1.minutes
        private val FILE_LIMIT = 1.minutes
        private val BIND_LIMIT = 10_000.milliseconds

        /**
         * Connects to the plugin [service]. [onLost] is called when its process ends, also in the middle of a call; whoever still needs it
         * connects again. Close it when done.
         */
        suspend fun connect(context: Context, service: ComponentName, onLost: () -> Unit = {}): PluginClient {
            val connected = CompletableDeferred<IBinder>()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    connected.complete(binder)
                }

                override fun onServiceDisconnected(name: ComponentName) = onLost()

                override fun onBindingDied(name: ComponentName) = onLost()

                override fun onNullBinding(name: ComponentName) {
                    connected.completeExceptionally(PluginException(PluginError.FAILED, "The service has no connection."))
                }
            }
            val app = context.applicationContext
            // Android gives a bound service the importance of its caller, but not more: a plugin can't use Shrimpl to stay in front.
            val bound = try {
                app.bindService(Intent(PluginApi.ACTION).setComponent(service), connection, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                app.unbindService(connection)
                throw PluginException(PluginError.GONE, e.message, e).logged()
            }
            try {
                if (!bound) throw PluginException(PluginError.GONE)
                val binder = withTimeout(BIND_LIMIT) { connected.await() }
                return PluginClient(IShrimplPlugin.Stub.asInterface(binder), CALL_LIMIT) { app.unbindService(connection) }
            } catch (e: TimeoutCancellationException) {
                app.unbindService(connection)
                throw PluginException(PluginError.NO_ANSWER, "It didn't start.", e).logged()
            } catch (e: PluginException) {
                app.unbindService(connection)
                throw e.logged()
            }
        }
    }
}
